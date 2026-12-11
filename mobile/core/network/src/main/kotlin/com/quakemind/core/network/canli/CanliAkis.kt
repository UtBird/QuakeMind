package com.quakemind.core.network.canli

import com.quakemind.core.network.real.BackendClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Akıştan gelen bir olay. [tur] sunucunun `tip` alanı: bildirim, gorev, ihbar, yeni-sos, ekip-konumu, kapanma … */
data class CanliOlay(val tur: String, val veri: JsonObject = JsonObject(emptyMap()))

enum class AkisDurumu { KAPALI, BAGLANIYOR, BAGLI, KOPUK }

/**
 * SSE satır çözücü (saf, test edilebilir). `event:` ve `data:` satırlarını biriktirir, boş satırda
 * olayı verir; `:` ile başlayan yorumlar (sunucunun "akis acildi" karesi) atlanır.
 */
class SseCozucu {
    private var event: String? = null
    private val data = StringBuilder()
    private val json = Json { ignoreUnknownKeys = true }

    fun satir(line: String): CanliOlay? {
        if (line.isEmpty()) {
            val olay = bitir()
            event = null
            data.setLength(0)
            return olay
        }
        if (line.startsWith(":")) return null
        val (alan, deger) = line.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" }.removePrefix(" ") }
        when (alan) {
            "event" -> event = deger
            "data" -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(deger)
            }
        }
        return null
    }

    private fun bitir(): CanliOlay? {
        if (data.isEmpty() && event == null) return null
        val govde = runCatching { json.parseToJsonElement(data.toString()) as? JsonObject }.getOrNull()
        val tip = (govde?.get("tip") as? JsonPrimitive)?.content ?: event ?: return null
        return CanliOlay(tip, govde ?: JsonObject(emptyMap()))
    }
}

/**
 * Tek canlı akış (G-13; MIMARI §6). Uygulama ön plandayken ve oturum varken [calis] koşar; ekranlar
 * [olaylar]'ı dinler ve yalnız olay gelince kendi listesini tazeler. Yoklama yok (CLAUDE.md §4).
 * Bağlantı koparsa artan beklemeyle yeniden bağlanılır; yeniden bağlanınca `yeniden-baglandi`
 * olayı verilir, çünkü kopukken gelen olaylar kaçmış olabilir.
 */
@Singleton
class CanliAkis @Inject constructor(private val client: BackendClient) {
    private val _olaylar = MutableSharedFlow<CanliOlay>(extraBufferCapacity = 32)
    val olaylar: SharedFlow<CanliOlay> = _olaylar.asSharedFlow()

    private val _durum = MutableStateFlow(AkisDurumu.KAPALI)
    val durum: StateFlow<AkisDurumu> = _durum.asStateFlow()

    /** İptal edilene kadar bağlı kalmaya çalışır. Oturum biterse döner. */
    suspend fun calis() {
        var bekleme = 0
        var oncedenBaglandi = false
        try {
            while (coroutineContext.isActive) {
                val call = client.liveCall() ?: run { _durum.value = AkisDurumu.KAPALI; return }
                _durum.value = AkisDurumu.BAGLANIYOR
                val bitti = try {
                    coroutineScope {
                        // Okuma engelleyicidir; iptal gelince bağlantı kapatılır ki okuma dursun.
                        val okuma = async(Dispatchers.IO) {
                            oku(call) {
                                _durum.value = AkisDurumu.BAGLI
                                bekleme = 0
                                if (oncedenBaglandi) _olaylar.tryEmit(CanliOlay("yeniden-baglandi"))
                                oncedenBaglandi = true
                            }
                        }
                        try {
                            okuma.await()
                        } catch (cancel: CancellationException) {
                            call.cancel()
                            throw cancel
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: IOException) {
                    false
                }
                if (bitti) {
                    _durum.value = AkisDurumu.KAPALI
                    return
                }
                _durum.value = AkisDurumu.KOPUK
                delay(BEKLEMELER_MS[bekleme.coerceAtMost(BEKLEMELER_MS.lastIndex)])
                bekleme++
            }
        } finally {
            if (_durum.value != AkisDurumu.KAPALI) _durum.value = AkisDurumu.KAPALI
        }
    }

    /** Akışı okur. Sunucu `oturum-bitti` derse ya da 401 verirse true (yeniden bağlanma). */
    private fun oku(call: okhttp3.Call, baglandi: () -> Unit): Boolean {
        call.execute().use { response ->
            if (response.code == 401 || response.code == 403) return true
            if (!response.isSuccessful) throw IOException("Canlı akış: HTTP ${response.code}")
            baglandi()
            val source = response.body.source()
            val cozucu = SseCozucu()
            while (true) {
                val line = source.readUtf8Line() ?: throw IOException("Akış kapandı.")
                val olay = cozucu.satir(line) ?: continue
                when (olay.tur) {
                    "nabiz" -> Unit
                    "oturum-bitti" -> return true
                    else -> _olaylar.tryEmit(olay)
                }
            }
        }
    }

    private companion object {
        val BEKLEMELER_MS = longArrayOf(2_000, 5_000, 10_000, 30_000)
    }
}
