package com.quakemind.core.data.p2p

import android.content.Context
import com.quakemind.core.data.repository.SessionRepository
import com.quakemind.core.network.p2p.B64u
import com.quakemind.core.network.p2p.Duyuru
import com.quakemind.core.network.p2p.cihazKayitMetni
import com.quakemind.core.network.real.BackendClient
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.sunucu.AktifSunucu
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Bir eşitleme turunun özeti (ekranda ve işçide). */
data class P2pEsitlemeSonucu(val teslimEdilen: Int, val kalan: Int, val yeniDuyuru: Int, val hata: String? = null)

/**
 * Sunucuya ulaşılınca P2P işleri (sözleşme §5): anahtarları al, cihazı hesaba bağla (sunucu başına
 * bir kez), imzalı duyuruları al, taşınan zarfları 50'şer teslim et. Bağlantı yoksa sessizce biter.
 */
@Singleton
class P2pEsitleme @Inject constructor(
    @ApplicationContext context: Context,
    private val client: BackendClient,
    private val depo: P2pDeposu,
    private val anahtarlar: P2pAnahtarDeposu,
    private val cihaz: CihazAnahtari,
    private val oturum: SessionRepository,
    private val sunucu: AktifSunucu,
) {
    private val tercih = context.getSharedPreferences("p2p_esitleme", Context.MODE_PRIVATE)
    private val kilit = Mutex()

    suspend fun calis(): P2pEsitlemeSonucu = kilit.withLock {
        depo.buda()
        try {
            (client.request("GET", "api/p2p/anahtarlar") as? JsonObject)?.let(anahtarlar::ekle)
        } catch (e: IOException) {
            return P2pEsitlemeSonucu(0, depo.teslimEdilecekler(1).size, 0, "Sunucuya ulaşılamadı.")
        }
        val kullanici = oturum.currentSession()?.userId.orEmpty()
        if (kullanici.isBlank()) return P2pEsitlemeSonucu(0, depo.teslimEdilecekler(1).size, 0, "Oturum yok.")
        runCatching { cihazKaydi(kullanici) }
        val yeniDuyuru = runCatching { duyurulariAl() }.getOrDefault(0)
        var teslim = 0
        var hata: String? = null
        repeat(EN_COK_PARTI) {
            val parti = depo.teslimEdilecekler(PARTI)
            if (parti.isEmpty()) return@repeat
            val yanit = try {
                client.request("POST", "api/p2p/aktar", buildJsonObject {
                    put("zarflar", JsonArray(parti.map { it.json() }))
                }) as? JsonObject
            } catch (e: BackendException) {
                hata = if (e.statusCode == 429) "Sunucu şu an çok istek alıyor; sonra yeniden denenecek." else e.message
                null
            } catch (e: IOException) {
                hata = "Sunucuya ulaşılamadı."
                null
            } ?: return@repeat
            val sonuclar = (yanit["sonuclar"] as? JsonArray).orEmpty()
            var ilerledi = false
            for (s in sonuclar) {
                val o = s as? JsonObject ?: continue
                val mid = (o["mid"] as? JsonPrimitive)?.content ?: continue
                val sonuc = (o["sonuc"] as? JsonPrimitive)?.content ?: continue
                depo.teslimSonucu(mid, sonuc, (o["kayit"] as? JsonPrimitive)?.content)
                if (sonuc != "tekrar-dene") { teslim++; ilerledi = true }
            }
            if (!ilerledi) return@repeat // hepsi tekrar-dene: bu tur bitti
        }
        P2pEsitlemeSonucu(teslim, depo.teslimEdilecekler(1).size, yeniDuyuru, hata)
    }

    private suspend fun cihazKaydi(kullanici: String) {
        val anahtar = "kayit-${sunucu.aktifId()}-$kullanici"
        val pk = B64u.e(cihaz.acikNokta)
        if (tercih.getString(anahtar, null) == pk) return
        client.request("POST", "api/p2p/cihaz", buildJsonObject {
            put("pk", pk)
            put("imza", B64u.e(cihaz.imzala(cihazKayitMetni(kullanici, pk))))
        })
        tercih.edit().putString(anahtar, pk).apply()
    }

    private suspend fun duyurulariAl(): Int {
        val sonra = depo.sonSunucuDuyurusu()
        val yanit = client.request("GET", "api/p2p/duyurular", params = mapOf("sonra" to sonra.toString())) as? JsonObject ?: return 0
        return (yanit["duyurular"] as? JsonArray).orEmpty().count { e ->
            val d = runCatching { Duyuru.oku(e as JsonObject) }.getOrNull() ?: return@count false
            depo.duyuruAl(d, "sunucu")
        }
    }

    private companion object {
        const val PARTI = 50
        const val EN_COK_PARTI = 10
    }
}
