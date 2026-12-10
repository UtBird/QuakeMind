package com.quakemind.core.network.real

import android.content.Context
import com.quakemind.core.network.sunucu.ParmakIziGuveni
import com.quakemind.core.network.sunucu.SunucuDeposu
import com.quakemind.core.network.sunucu.SunucuProfili
import com.quakemind.core.network.sunucu.YerelAg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.InetAddress
import okhttp3.Dns
import javax.net.ssl.SSLContext
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class BackendException(
    val statusCode: Int,
    message: String,
    /** 503 + `X-QuakeMind-Internetsiz: 1`: sunucu internetsiz kipte, bu özellik dış servise bağlı (A-9). */
    val offlineFeature: Boolean = false,
) : IOException(message) {
    /** Sunucu geçici şifreli hesaba 403 + `SIFRE_DEGISMELI:` önekli mesaj döner (`backend/kimlik.py`). */
    val passwordChangeRequired: Boolean
        get() = statusCode == 403 && message.orEmpty().startsWith(PASSWORD_CHANGE_PREFIX)

    companion object {
        const val PASSWORD_CHANGE_PREFIX = "SIFRE_DEGISMELI:"
    }
}

/** Sunucunun Türkçe hata metni; makine için konmuş önek kullanıcıya gösterilmez. */
fun BackendException.userMessage(): String =
    message.orEmpty().removePrefix(BackendException.PASSWORD_CHANGE_PREFIX).trim()
        .let { if (offlineFeature) "Bu özellik internetsiz kullanılamıyor. $it".trim() else it }

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.array(): JsonArray = this as? JsonArray ?: JsonArray(emptyList())
internal fun JsonElement?.string(): String? =
    (this as? JsonPrimitive)?.content?.takeUnless { this == JsonNull }
internal fun JsonElement?.number(): Double? = string()?.toDoubleOrNull()
internal fun JsonElement?.int(): Int? = number()?.toInt()
internal fun JsonElement?.bool(): Boolean = string()?.toBooleanStrictOrNull() == true

/**
 * All mobile requests share one authenticated client. Access tokens are never placed
 * in URLs or HTTP logs. Refresh tokens come from the backend's httpOnly cookie.
 * Android Keystore encrypts both tokens before they are persisted.
 *
 * Sunucu başına (A-3, A-4): adres, oturum dosyası ve TLS güveni seçili sunucudan gelir.
 * Bir isteğin bütün adımları (yenileme dahil) istek başladığı andaki sunucuyla yapılır; arada
 * sunucu değişse de jeton başka sunucuya gitmez, yanıt başka sunucunun oturumuna yazılmaz.
 */
@Singleton
class BackendClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val http: OkHttpClient,
    private val servers: SunucuDeposu,
    private val localNetwork: YerelAg,
) {
    private val tokenCipher = SessionTokenCipher()
    private val json = Json { ignoreUnknownKeys = true }
    private val renewalLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _profiles = MutableStateFlow(savedProfileOf(servers.aktif.value))
    val profiles = _profiles.asStateFlow()

    init {
        // Sunucu değişince o sunucunun oturumu yüklenir (yoksa oturumsuz).
        scope.launch { servers.aktif.collect { _profiles.value = savedProfileOf(it) } }
    }

    private fun prefs(server: SunucuProfili) = context.getSharedPreferences(server.oturumDosyasi, Context.MODE_PRIVATE)

    val isSignedIn: Boolean
        get() = prefs(servers.aktif.value).let { it.contains("access_encrypted") || it.contains("access") }

    fun savedProfile(): JsonObject? = savedProfileOf(servers.aktif.value)

    private fun savedProfileOf(server: SunucuProfili): JsonObject? =
        prefs(server).getString("profile", null)?.let { runCatching { json.parseToJsonElement(it).obj() }.getOrNull() }

    fun clearSession(server: SunucuProfili = servers.aktif.value) {
        prefs(server).edit()
            .remove("access").remove("refresh")
            .remove("access_encrypted").remove("refresh_encrypted")
            .remove("profile").apply()
        if (server.id == servers.aktif.value.id) _profiles.value = null
    }

    // ---- HTTP istemcileri -------------------------------------------------------------

    private data class ClientKey(val serverId: String, val fingerprint: String?, val network: android.net.Network?, val inference: Boolean)
    private val clients = mutableMapOf<ClientKey, OkHttpClient>()

    /** Canlı sunucu: sistem CA'ları. Yerel sunucu: yalnız QR'deki CA, Wi-Fi ağına bağlı soket. */
    private fun clientFor(server: SunucuProfili, inference: Boolean): OkHttpClient = synchronized(clients) {
        val network = if (server.yerel) localNetwork.wifi.value else null
        val key = ClientKey(server.id, server.caParmakIzi, network, inference)
        clients.getOrPut(key) {
            val builder = http.newBuilder()
            if (inference) builder.readTimeout(150, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS)
            val fingerprint = server.caParmakIzi
            if (fingerprint != null) {
                val trust = ParmakIziGuveni(fingerprint)
                val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
                builder.sslSocketFactory(tls.socketFactory, trust).connectTimeout(5, TimeUnit.SECONDS)
                if (network != null) {
                    builder.socketFactory(network.socketFactory)
                    builder.dns(object : Dns {
                        override fun lookup(hostname: String): List<InetAddress> = network.getAllByName(hostname).toList()
                    })
                }
            }
            builder.build()
        }
    }

    /**
     * Yerel sunucunun adreslerini sırayla `GET /api/hazir` ile dener; ilk yanıt vereni seçer ve döner.
     * Hiçbiri yanıt vermezse null. TLS doğrulaması yoklamada da tamdır.
     */
    suspend fun probe(server: SunucuProfili): String? = withContext(Dispatchers.IO) {
        for (address in server.adresler) {
            val candidate = server.copy(seciliAdres = address)
            val client = clientFor(candidate, inference = false).newBuilder()
                .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS)
                .build()
            val ok = runCatching {
                client.newCall(Request.Builder().url(address.trimEnd('/') + "/api/hazir").get().build()).execute()
                    .use { it.isSuccessful }
            }.onFailure { android.util.Log.w("QuakeMindSunucu", "yoklama $address: ${it.javaClass.simpleName}: ${it.message}") }
                .getOrDefault(false)
            if (ok) {
                servers.adresSec(server.id, address)
                return@withContext address
            }
        }
        null
    }

    // ---- oturum -------------------------------------------------------------------------

    private fun sessionToken(server: SunucuProfili): String? = storedToken(server, "access")
    private fun cookie(server: SunucuProfili): String? = storedToken(server, "refresh")

    /**
     * Canlı akış isteği (G-13, `GET /api/live`). Sunucu kimliği yenileme çerezinden okur; çerez
     * başlıkta gider, jeton URL'ye yazılmaz (CLAUDE.md §5). Oturum yoksa null. Sunucu sessizken
     * 20 sn'de bir `nabiz` yollar; okuma zaman aşımı bunun üstünde tutulur.
     */
    fun liveCall(): okhttp3.Call? {
        val server = servers.aktif.value
        val refresh = cookie(server) ?: return null
        val client = clientFor(server, inference = false).newBuilder()
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url((server.tabanUrl + "api/live").toHttpUrl())
            .header("Accept", "text/event-stream")
            .header("Cookie", refresh)
            .build()
        return client.newCall(request)
    }

    private fun storedToken(server: SunucuProfili, field: String): String? = synchronized(renewalLock) {
        val prefs = prefs(server)
        try {
            val encryptedField = "${field}_encrypted"
            val encrypted = prefs.getString(encryptedField, null)
            if (encrypted != null) return@synchronized tokenCipher.decrypt(encrypted, field)
            val legacy = prefs.getString(field, null) ?: return@synchronized null
            migrateTokens(server)
            legacy
        } catch (error: Exception) {
            throw IOException("Cihazdaki oturum jetonu okunamadı.", error)
        }
    }

    private fun migrateTokens(server: SunucuProfili) {
        val prefs = prefs(server)
        val edit = prefs.edit()
        for (field in listOf("access", "refresh")) {
            val legacy = prefs.getString(field, null) ?: continue
            edit.putString("${field}_encrypted", tokenCipher.encrypt(legacy, field)).remove(field)
        }
        if (!edit.commit()) throw IOException("Oturum güvenli depoya taşınamadı.")
    }

    private fun storeSession(server: SunucuProfili, body: JsonObject, responseCookies: List<String>) {
        val token = body["erisimJetonu"].string()
            ?: throw IOException("Sunucu oturum jetonu döndürmedi.")
        val profile = body["kullanici"].obj()
            ?: throw IOException("Sunucu kullanıcı profili döndürmedi.")
        val responseUrl = server.tabanUrl.toHttpUrl()
        val newRefresh = responseCookies.mapNotNull { Cookie.parse(responseUrl, it) }
            .firstOrNull { it.name == "qm_yenileme" }?.value
        val encryptedAccess: String
        val encryptedRefresh: String?
        try {
            encryptedAccess = tokenCipher.encrypt(token, "access")
            encryptedRefresh = newRefresh?.let { tokenCipher.encrypt("qm_yenileme=$it", "refresh") }
        } catch (error: Exception) {
            throw IOException("Oturum jetonları şifrelenemedi.", error)
        }
        val edit = prefs(server).edit()
            .remove("access").remove("refresh")
            .putString("access_encrypted", encryptedAccess)
            .putString("profile", profile.toString())
        if (encryptedRefresh != null) edit.putString("refresh_encrypted", encryptedRefresh)
        else edit.remove("refresh_encrypted")
        if (!edit.commit()) throw IOException("Oturum cihazda saklanamadı.")
        if (server.id == servers.aktif.value.id) _profiles.value = profile
    }

    suspend fun session(path: String, payload: JsonObject = JsonObject(emptyMap())): JsonObject =
        withContext(Dispatchers.IO) {
            val server = servers.aktif.value
            val response = raw(server, "POST", path, payload, signed = false)
            storeSession(server, response.body, response.cookies)
            response.body
        }

    /**
     * `POST /api/oturum/sifre` (G-03). Geçici şifreli hesap da çağırabilir. Sunucu bütün eski
     * oturumları düşürür ve bu cihaza yeni jeton + yenileme çerezi verir; ikisi saklanır.
     * Eski şifre yanlışsa 400 döner (401 değil; yoksa jeton yenilenip istek tekrarlanırdı).
     */
    suspend fun changePassword(currentPassword: String, newPassword: String): JsonObject =
        withContext(Dispatchers.IO) {
            val server = servers.aktif.value
            val payload = JsonObject(
                mapOf("eskiSifre" to JsonPrimitive(currentPassword), "yeniSifre" to JsonPrimitive(newPassword)),
            )
            val response = try {
                raw(server, "POST", "api/oturum/sifre", payload, signed = true)
            } catch (e: BackendException) {
                if (e.statusCode != 401 || cookie(server) == null) throw e
                synchronized(renewalLock) { renewBlocking(server) }
                raw(server, "POST", "api/oturum/sifre", payload, signed = true)
            }
            storeSession(server, response.body, response.cookies)
            response.body
        }

    /** Sunucu bu hesabın şifresinin değişmesi gerektiğini söyledi: profil işaretlenir, ekran açılır. */
    private fun markPasswordChangeRequired(server: SunucuProfili) {
        val current = savedProfileOf(server) ?: return
        if (current["sifreDegismeli"].bool()) return
        val updated = JsonObject(current + ("sifreDegismeli" to JsonPrimitive(true)))
        prefs(server).edit().putString("profile", updated.toString()).apply()
        if (server.id == servers.aktif.value.id) _profiles.value = updated
    }

    suspend fun renew(): JsonObject = withContext(Dispatchers.IO) {
        val server = servers.aktif.value
        synchronized(renewalLock) { renewBlocking(server) }
    }

    suspend fun closeSession(): Unit = withContext(Dispatchers.IO) {
        val server = servers.aktif.value
        try {
            raw(server, "POST", "api/oturum/cikis", JsonObject(emptyMap()), signed = false, withCookie = true)
        } finally {
            clearSession(server)
        }
        Unit
    }

    private fun renewBlocking(server: SunucuProfili): JsonObject {
        if (cookie(server).isNullOrBlank()) throw BackendException(401, "Yenileme oturumu bulunamadı.")
        return try {
            val response = raw(server, "POST", "api/oturum/yenile", JsonObject(emptyMap()), signed = false, withCookie = true)
            storeSession(server, response.body, response.cookies)
            response.body
        } catch (e: BackendException) {
            if (e.statusCode == 401) clearSession(server)
            throw e
        }
    }

    // ---- istekler ------------------------------------------------------------------------

    suspend fun request(
        method: String,
        path: String,
        payload: JsonObject? = null,
        params: Map<String, String> = emptyMap(),
        idempotencyKey: String? = null,
    ): JsonElement = send(method, path, payload, params, idempotencyKey).body

    /**
     * Koşullu GET (il paketi, G-22): `If-None-Match` gönderir; içerik değişmediyse sunucu 304 döner
     * ve sonuç null olur. Değiştiyse gövde ve yeni `ETag`.
     */
    suspend fun conditionalGet(path: String, etag: String?): Pair<JsonObject, String?>? {
        val response = send("GET", path, null, emptyMap(), null, ifNoneMatch = etag)
        if (response.notModified) return null
        return response.body to response.etag
    }

    private suspend fun send(
        method: String,
        path: String,
        payload: JsonObject?,
        params: Map<String, String>,
        idempotencyKey: String?,
        ifNoneMatch: String? = null,
    ): RawResponse = withContext(Dispatchers.IO) {
        val server = servers.aktif.value
        try {
            raw(server, method, path, payload, params, signed = true, idempotencyKey = idempotencyKey, ifNoneMatch = ifNoneMatch)
        } catch (e: BackendException) {
            if (e.passwordChangeRequired) markPasswordChangeRequired(server)
            if (e.statusCode != 401 || cookie(server) == null) throw e
            val priorToken = sessionToken(server)
            synchronized(renewalLock) {
                if (sessionToken(server) == priorToken) renewBlocking(server)
            }
            raw(server, method, path, payload, params, signed = true, idempotencyKey = idempotencyKey, ifNoneMatch = ifNoneMatch)
        }
    }

    private class RawResponse(val body: JsonObject, val cookies: List<String>, val etag: String?, val notModified: Boolean)

    /**
     * Büyük yanıtı belleğe JSON ağacı kurmadan dosyaya yazar (harita altlığı, A-10). Sunucu gzip
     * gönderir; OkHttp kendi eklediği `Accept-Encoding` sayesinde açar, dosyaya düz JSON yazılır.
     * Önce geçici dosyaya yazılır, bitince yerine taşınır: yarım dosya kalmaz. 401'de bir kez yenilenir.
     */
    suspend fun downloadToFile(path: String, target: java.io.File): Unit = withContext(Dispatchers.IO) {
        val server = servers.aktif.value
        fun dene(): Int {
            val request = Request.Builder().url((server.tabanUrl + path.trimStart('/')).toHttpUrl()).get().apply {
                sessionToken(server)?.let { header("Authorization", "Bearer " + it) }
            }.build()
            val client = clientFor(server, inference = false).newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
            return client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use response.code
                val gecici = java.io.File(target.parentFile, target.name + ".part")
                gecici.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                if (!gecici.renameTo(target)) {
                    target.delete()
                    if (!gecici.renameTo(target)) throw IOException("Dosya yazılamadı.")
                }
                200
            }
        }
        var kod = dene()
        if (kod == 401 && cookie(server) != null) {
            val prior = sessionToken(server)
            synchronized(renewalLock) { if (sessionToken(server) == prior) renewBlocking(server) }
            kod = dene()
        }
        if (kod != 200) throw BackendException(kod, if (kod == 404) "Bu bölgenin altlığı üretilmedi." else "Altlık indirilemedi (HTTP $kod).")
    }

    private fun raw(
        server: SunucuProfili,
        method: String,
        path: String,
        payload: JsonObject? = null,
        params: Map<String, String> = emptyMap(),
        signed: Boolean,
        withCookie: Boolean = false,
        idempotencyKey: String? = null,
        ifNoneMatch: String? = null,
    ): RawResponse {
        val urlBuilder = (server.tabanUrl + path.trimStart('/')).toHttpUrl().newBuilder()
        for ((key, value) in params) urlBuilder.addQueryParameter(key, value)
        val requestBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json")
        val body = if (method != "GET") {
            (payload?.toString() ?: "{}").toRequestBody("application/json; charset=utf-8".toMediaType())
        } else null
        requestBuilder.method(method, body)
        if (signed) {
            sessionToken(server)?.let { requestBuilder.header("Authorization", "Bearer " + it) }
        }
        if (withCookie) cookie(server)?.let { requestBuilder.header("Cookie", it) }
        idempotencyKey?.let { requestBuilder.header("Idempotency-Key", it) }
        ifNoneMatch?.let { requestBuilder.header("If-None-Match", it) }
        val inference = path.startsWith("api/afetzede/fotograf-analiz") ||
            path.startsWith("api/afetzede/metin-analiz") ||
            path.startsWith("api/risk/predict") ||
            path.startsWith("api/road_damage/") ||
            path.startsWith("api/afetzede/rota")
        return clientFor(server, inference).newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                return@use RawResponse(JsonObject(emptyMap()), emptyList(), ifNoneMatch, notModified = true)
            }
            val rawBody = response.body?.string().orEmpty()
            val data: JsonElement? = if (rawBody.isBlank()) null else try {
                json.parseToJsonElement(rawBody)
            } catch (e: Exception) {
                if (response.isSuccessful) throw IOException("Sunucudan geçersiz JSON alındı.", e)
                null
            }
            if (!response.isSuccessful) {
                val detail = data.obj()?.get("detail").string()
                val offline = response.code == 503 && response.header("X-QuakeMind-Internetsiz") == "1"
                throw BackendException(
                    response.code,
                    detail ?: when (response.code) {
                        401 -> "Oturum açmanız gerekiyor."
                        403 -> "Bu işlem için yetkiniz bulunmuyor."
                        404 -> "İstenen kaynak bulunamadı."
                        429 -> "Çok fazla istek gönderildi."
                        in 500..599 -> "Sunucu şu anda yanıt veremiyor."
                        else -> "Sunucu isteği kabul etmedi (HTTP " + response.code + ")."
                    },
                    offlineFeature = offline,
                )
            }
            // All existing REST endpoints used by this client return objects or arrays.
            val wrapped = data as? JsonObject ?: JsonObject(mapOf("_items" to (data ?: JsonNull)))
            RawResponse(wrapped, response.headers.values("Set-Cookie"), response.header("ETag"), notModified = false)
        }
    }
}
