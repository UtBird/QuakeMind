package com.quakemind.core.network.real

import android.content.Context
import com.quakemind.core.network.BuildConfig
import com.quakemind.core.network.yerel.QrSunucuBilgisi
import com.quakemind.core.network.yerel.SunucuSecimi
import com.quakemind.core.network.yerel.WifiAgi
import com.quakemind.core.network.yerel.YerelCaGuveni
import com.quakemind.core.network.yerel.YerelSunucu
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

class BackendException(val statusCode: Int, message: String) : IOException(message)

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
 */
@Singleton
class BackendClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val http: OkHttpClient,
    private val sunucuSecimi: SunucuSecimi,
    private val wifiAgi: WifiAgi,
) {
    // Oturum sunucuya göre ayrı tutulur (J-196): canlı sunucunun jetonu yerel sunucuya,
    // yerel sunucununki canlıya gönderilmez. Yerel oturum CA parmak iziyle bağlıdır;
    // başka bir yerel sunucu (başka CA) seçilince eski yerel oturum silinir.
    private val canliPrefs = context.getSharedPreferences("quakemind_backend_session", Context.MODE_PRIVATE)
    private val yerelPrefs = context.getSharedPreferences("quakemind_backend_session_yerel", Context.MODE_PRIVATE)
    private val prefs get() = if (sunucuSecimi.yerel() != null) yerelPrefs else canliPrefs
    private val tokenCipher = SessionTokenCipher()
    private val json = Json { ignoreUnknownKeys = true }
    private val canliAdres = BuildConfig.API_BASE_URL.trimEnd('/') + "/"
    private val baseUrl get() = sunucuSecimi.yerel()?.adres ?: canliAdres
    private val renewalLock = Any()
    private val inferenceHttp by lazy { cikarimIstemcisi(http) }

    private fun cikarimIstemcisi(temel: OkHttpClient): OkHttpClient =
        temel.newBuilder()
            .readTimeout(150, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()

    /** Yerel sunucu istemcileri: yalnız QR'daki CA'ya güvenir, soketleri Wi-Fi ağından açar. */
    private class YerelIstemciler(val ca: String, val normal: OkHttpClient, val cikarim: OkHttpClient)
    @Volatile private var yerelIstemciler: YerelIstemciler? = null

    private fun yerelIstemciler(ca: String): YerelIstemciler {
        yerelIstemciler?.takeIf { it.ca == ca }?.let { return it }
        wifiAgi.izle()
        val guven = YerelCaGuveni(ca)
        val normal = http.newBuilder()
            .sslSocketFactory(guven.soketFabrikasi(), guven)
            .socketFactory(wifiAgi.soketFabrikasi)
            .build()
        return YerelIstemciler(ca, normal, cikarimIstemcisi(normal)).also { yerelIstemciler = it }
    }

    private val _profiles = MutableStateFlow(savedProfile())
    val profiles = _profiles.asStateFlow()

    /** null = canlı sunucu. */
    val sunucu: StateFlow<YerelSunucu?> get() = sunucuSecimi.secili

    /**
     * QR'daki adresleri sırayla `GET /api/hazir` ile dener; ilk 200 veren seçilir
     * ve uygulama bundan sonra o sunucuyla konuşur. Hiçbiri yanıt vermezse son
     * hatanın açıklamasıyla IOException.
     */
    suspend fun yerelSunucuyaBaglan(bilgi: QrSunucuBilgisi): YerelSunucu = withContext(Dispatchers.IO) {
        val deneme = yerelIstemciler(bilgi.caParmakIzi).normal.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        val wifiVar = wifiAgi.guncelAg() != null
        val hatalar = mutableListOf<String>()
        for (adres in bilgi.adresler) {
            try {
                deneme.newCall(Request.Builder().url(adres + "api/hazir").build()).execute().use { yanit ->
                    if (yanit.code == 200) {
                        val secilen = YerelSunucu(adres, bilgi.caParmakIzi)
                        if (yerelPrefs.getString("ca", null) != secilen.caParmakIzi) {
                            yerelPrefs.edit().clear().putString("ca", secilen.caParmakIzi).commit()
                        }
                        sunucuSecimi.sec(secilen)
                        _profiles.value = savedProfile()
                        return@withContext secilen
                    }
                    hatalar += "• $adres: yanıt verdi ama hazır değil (HTTP ${yanit.code})."
                }
            } catch (e: IOException) {
                hatalar += "• $adres: ${baglantiHatasi(e)}"
            }
        }
        val ozet = if (wifiVar) {
            "Sunucuya ulaşılamadı."
        } else {
            "Telefon bir Wi-Fi ağına bağlı görünmüyor. Laptopun erişim noktasına bağlanıp yeniden dene."
        }
        throw IOException((listOf(ozet) + hatalar).joinToString("\n"))
    }

    /** Bağlantı hatasını nedeniyle, kullanıcının yapabileceği şeyle anlatır. */
    private fun baglantiHatasi(e: IOException): String = when {
        e is javax.net.ssl.SSLException || e.cause is java.security.cert.CertificateException ->
            "sertifika doğrulanamadı (${(e.cause ?: e).message}). Konsoldaki QR'ı yeniden okut."
        e is java.net.SocketTimeoutException || e.cause is java.net.SocketTimeoutException ->
            "zaman aşımı. Telefon bu adresin ağında değil ya da laptopun güvenlik duvarı 8443'ü engelliyor."
        e is java.net.ConnectException ->
            "bağlantı reddedildi. Laptopta sunucu çalışıyor mu (./saha_denemesi/baslat.sh)?"
        e is java.net.NoRouteToHostException || e is java.net.UnknownHostException ->
            "bu adrese yol yok. Telefon laptopun erişim noktasına bağlı mı?"
        else -> "ulaşılamadı (${e::class.java.simpleName}: ${e.message})."
    }

    fun canliSunucuyaDon() {
        sunucuSecimi.canliyaDon()
        _profiles.value = savedProfile()
    }

    val isSignedIn: Boolean
        get() = prefs.contains("access_encrypted") || prefs.contains("access")
    fun savedProfile(): JsonObject? =
        prefs.getString("profile", null)?.let { runCatching { json.parseToJsonElement(it).obj() }.getOrNull() }

    fun clearSession() {
        prefs.edit()
            .remove("access").remove("refresh")
            .remove("access_encrypted").remove("refresh_encrypted")
            .remove("profile").apply()
        _profiles.value = null
    }

    private fun sessionToken(): String? = storedToken("access")
    private fun cookie(): String? = storedToken("refresh")

    private fun storedToken(field: String): String? = synchronized(renewalLock) {
        try {
            val encryptedField = "${field}_encrypted"
            val encrypted = prefs.getString(encryptedField, null)
            if (encrypted != null) return@synchronized tokenCipher.decrypt(encrypted, field)
            val legacy = prefs.getString(field, null) ?: return@synchronized null
            migrateTokens()
            legacy
        } catch (error: Exception) {
            throw IOException("Cihazdaki oturum jetonu okunamadı.", error)
        }
    }

    private fun migrateTokens() {
        val edit = prefs.edit()
        for (field in listOf("access", "refresh")) {
            val legacy = prefs.getString(field, null) ?: continue
            edit.putString("${field}_encrypted", tokenCipher.encrypt(legacy, field)).remove(field)
        }
        if (!edit.commit()) throw IOException("Oturum güvenli depoya taşınamadı.")
    }

    private fun storeSession(body: JsonObject, responseCookies: List<String>) {
        val token = body["erisimJetonu"].string()
            ?: throw IOException("Sunucu oturum jetonu döndürmedi.")
        val profile = body["kullanici"].obj()
            ?: throw IOException("Sunucu kullanıcı profili döndürmedi.")
        val responseUrl = baseUrl.toHttpUrl()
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
        val edit = prefs.edit()
            .remove("access").remove("refresh")
            .putString("access_encrypted", encryptedAccess)
            .putString("profile", profile.toString())
        if (encryptedRefresh != null) edit.putString("refresh_encrypted", encryptedRefresh)
        else edit.remove("refresh_encrypted")
        if (!edit.commit()) throw IOException("Oturum cihazda saklanamadı.")
        _profiles.value = profile
    }

    suspend fun session(path: String, payload: JsonObject = JsonObject(emptyMap())): JsonObject =
        withContext(Dispatchers.IO) {
            val response = raw("POST", path, payload, signed = false)
            storeSession(response.first, response.second)
            response.first
        }

    suspend fun renew(): JsonObject = withContext(Dispatchers.IO) {
        synchronized(renewalLock) { renewBlocking() }
    }

    suspend fun closeSession(): Unit = withContext(Dispatchers.IO) {
        try {
            raw("POST", "api/oturum/cikis", JsonObject(emptyMap()), signed = false, withCookie = true)
        } finally {
            clearSession()
        }
        Unit
    }

    private fun renewBlocking(): JsonObject {
        if (cookie().isNullOrBlank()) throw BackendException(401, "Yenileme oturumu bulunamadı.")
        return try {
            val response = raw("POST", "api/oturum/yenile", JsonObject(emptyMap()), signed = false, withCookie = true)
            storeSession(response.first, response.second)
            response.first
        } catch (e: BackendException) {
            if (e.statusCode == 401) clearSession()
            throw e
        }
    }

    suspend fun request(
        method: String,
        path: String,
        payload: JsonObject? = null,
        params: Map<String, String> = emptyMap(),
        idempotencyKey: String? = null,
    ): JsonElement = withContext(Dispatchers.IO) {
        try {
            raw(method, path, payload, params, signed = true, idempotencyKey = idempotencyKey).first
        } catch (e: BackendException) {
            if (e.statusCode != 401 || cookie() == null) throw e
            val priorToken = sessionToken()
            synchronized(renewalLock) {
                if (sessionToken() == priorToken) renewBlocking()
            }
            raw(method, path, payload, params, signed = true, idempotencyKey = idempotencyKey).first
        }
    }

    private fun raw(
        method: String,
        path: String,
        payload: JsonObject? = null,
        params: Map<String, String> = emptyMap(),
        signed: Boolean,
        withCookie: Boolean = false,
        idempotencyKey: String? = null,
    ): Pair<JsonObject, List<String>> {
        val urlBuilder = (baseUrl + path.trimStart('/')).toHttpUrl().newBuilder()
        for ((key, value) in params) urlBuilder.addQueryParameter(key, value)
        val requestBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json")
        val body = if (method != "GET") {
            (payload?.toString() ?: "{}").toRequestBody("application/json; charset=utf-8".toMediaType())
        } else null
        requestBuilder.method(method, body)
        if (signed) {
            sessionToken()?.let { requestBuilder.header("Authorization", "Bearer " + it) }
        }
        if (withCookie) cookie()?.let { requestBuilder.header("Cookie", it) }
        idempotencyKey?.let { requestBuilder.header("Idempotency-Key", it) }
        val cikarim = path.startsWith("api/afetzede/fotograf-analiz") ||
            path.startsWith("api/afetzede/metin-analiz") ||
            path.startsWith("api/risk/predict") ||
            path.startsWith("api/road_damage/") ||
            path.startsWith("api/afetzede/rota")
        val yerel = sunucuSecimi.yerel()?.let { yerelIstemciler(it.caParmakIzi) }
        val selectedHttp = when {
            yerel != null -> if (cikarim) yerel.cikarim else yerel.normal
            cikarim -> inferenceHttp
            else -> http
        }
        return selectedHttp.newCall(requestBuilder.build()).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            val data: JsonElement? = if (rawBody.isBlank()) null else try {
                json.parseToJsonElement(rawBody)
            } catch (e: Exception) {
                if (response.isSuccessful) throw IOException("Sunucudan geçersiz JSON alındı.", e)
                null
            }
            if (!response.isSuccessful) {
                val detail = data.obj()?.get("detail").string()
                // Sunucu internetsiz kipte: dış servise bağlı uç beklemeden 503 döner.
                // "Sunucuya ulaşılamadı" değil, "bu özellik internetsiz kullanılamıyor".
                if (response.code == 503 && response.header("X-QuakeMind-Internetsiz") == "1") {
                    throw BackendException(503, detail ?: "Bu özellik internetsiz kullanılamıyor.")
                }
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
                )
            }
            // All existing REST endpoints used by this client return objects or arrays.
            val wrapped = data as? JsonObject ?: JsonObject(mapOf("_items" to (data ?: JsonNull)))
            wrapped to response.headers.values("Set-Cookie")
        }
    }
}
