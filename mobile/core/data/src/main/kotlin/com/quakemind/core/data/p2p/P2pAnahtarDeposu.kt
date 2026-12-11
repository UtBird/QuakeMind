package com.quakemind.core.data.p2p

import android.content.Context
import com.quakemind.core.network.p2p.ProjeAnahtari
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

interface P2pAnahtarKaynagi {
    /** Şifrelemede kullanılacak en yeni alıcı anahtarı; hiç yoksa null. */
    fun alici(): ProjeAnahtari?
    fun duyuruAnahtarlari(): List<ProjeAnahtari>
}

/**
 * Proje açık anahtarları (sözleşme §2). Uygulamaya gömülü liste + güvenilen sunucudan
 * (`GET /api/p2p/anahtarlar`, canlı ya da QR ile güvenilen yerel) alınanlar.
 *
 * Gerçek proje anahtarı henüz üretilmedi (DEVIR §4.3, karar §8): gömülü liste BOŞ. Telefon bir
 * sunucuya bir kez bağlanınca anahtarları alır ve saklar; hiç bağlanmamış telefon P2P zarfı
 * üretemez (ekranda yazılır). Anahtar üretilince [GOMULU_ALICI] ve [GOMULU_DUYURU] doldurulacak.
 */
@Singleton
class P2pAnahtarDeposu @Inject constructor(@ApplicationContext context: Context) : P2pAnahtarKaynagi {
    private val tercih = context.getSharedPreferences("p2p_anahtar", Context.MODE_PRIVATE)

    override fun alici(): ProjeAnahtari? = enYeni(GOMULU_ALICI + oku("alici"))
    override fun duyuruAnahtarlari(): List<ProjeAnahtari> = (GOMULU_DUYURU + oku("duyuru")).distinctBy { it.id }

    /** Sunucu yanıtını ekler (eski kimlikler kalır: anahtar değişiminde iki sürüm birlikte durur). */
    fun ekle(yanit: JsonObject) {
        for (tur in listOf("alici", "duyuru")) {
            val yeni = anahtarListesi(yanit[tur])
            if (yeni.isEmpty()) continue
            val hepsi = (oku(tur) + yeni).distinctBy { it.id }
            tercih.edit().putString(tur, JsonArray(hepsi.map { a ->
                JsonObject(mapOf("id" to JsonPrimitive(a.id), "acik" to JsonPrimitive(a.acik)))
            }).toString()).apply()
        }
    }

    private fun oku(tur: String): List<ProjeAnahtari> =
        tercih.getString(tur, null)?.let { runCatching { anahtarListesi(Json.parseToJsonElement(it)) }.getOrNull() }.orEmpty()

    companion object {
        val GOMULU_ALICI: List<ProjeAnahtari> = emptyList()
        val GOMULU_DUYURU: List<ProjeAnahtari> = emptyList()
    }
}

internal fun anahtarListesi(e: kotlinx.serialization.json.JsonElement?): List<ProjeAnahtari> =
    (e as? JsonArray).orEmpty().mapNotNull { x ->
        val o = x as? JsonObject ?: return@mapNotNull null
        val id = (o["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
        val acik = (o["acik"] as? JsonPrimitive)?.content ?: return@mapNotNull null
        if (!Regex("^[a-z0-9-]{1,40}$").matches(id) || !Regex("^[A-Za-z0-9_-]{80,100}$").matches(acik)) return@mapNotNull null
        ProjeAnahtari(id, acik)
    }

/** Kimlikler tarihle başlar (`20261209-a1b2`); en büyüğü en yenisidir. */
internal fun enYeni(liste: List<ProjeAnahtari>): ProjeAnahtari? = liste.maxByOrNull { it.id }
