package com.quakemind.core.data.sos

import com.quakemind.core.data.repository.SessionRepository
import com.quakemind.core.database.dao.SosDao
import com.quakemind.core.database.entity.SosEntity
import com.quakemind.core.model.SecilebilirYer
import com.quakemind.core.model.SosIstegi
import com.quakemind.core.model.SosKuyrukDurumu
import com.quakemind.core.model.SosYaniti
import com.quakemind.core.model.UserSession
import com.quakemind.core.network.api.SosService
import com.quakemind.core.network.real.BackendException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** SOS kuyruğunun sözleşmesi (A-6, G-23): kaybolmaz, tek anahtarla gider, kalıcı hatada durur. */
class SosKuyruguTest {
    private val istek = SosIstegi(lat = 37.06, lon = 37.38, oncelik = "kritik", durumSecildi = true, konumKaynagi = "gps", konumDogrulukM = 8)
    private var simdi = 1_765_280_000_000L
    private var sayac = 0

    private class SahteDao : SosDao {
        val satirlar = linkedMapOf<String, SosEntity>()
        private val akis = MutableStateFlow(0)
        private fun degisti() { akis.value++ }

        override suspend fun ekle(kayit: SosEntity) {
            check(satirlar.values.none { it.anahtar == kayit.anahtar }) { "anahtar tekil olmalı" }
            satirlar[kayit.yerelId] = kayit; degisti()
        }
        override fun izle(sunucu: String, kullaniciId: String): Flow<List<SosEntity>> =
            akis.map { satirlar.values.filter { it.kullaniciId == kullaniciId && it.sunucu == sunucu }.sortedByDescending { it.olusturma } }
        override suspend fun bekleyenler(sinir: Int) =
            satirlar.values.filter { it.durum == "BEKLIYOR" }.sortedBy { it.olusturma }.take(sinir)
        override suspend fun bul(yerelId: String) = satirlar[yerelId]
        override suspend fun guncelle(
            yerelId: String, durum: String, deneme: Int, sunucuId: String?, guncellendi: Boolean, hata: String?, zaman: Long,
        ) {
            val k = satirlar[yerelId] ?: return
            satirlar[yerelId] = k.copy(durum = durum, deneme = deneme, sunucuId = sunucuId, guncellendi = guncellendi, hata = hata, guncelleme = zaman)
            degisti()
        }
        override suspend fun sahiplen(yerelId: String, zaman: Long): Int {
            val k = satirlar[yerelId] ?: return 0
            if (k.durum != "BEKLIYOR") return 0
            satirlar[yerelId] = k.copy(durum = "GONDERILIYOR", guncelleme = zaman); return 1
        }
        override suspend fun takilanlariCoz(esik: Long, zaman: Long): Int {
            var n = 0
            for ((id, k) in satirlar.entries.toList()) if (k.durum == "GONDERILIYOR" && k.guncelleme < esik) {
                satirlar[id] = k.copy(durum = "BEKLIYOR", guncelleme = zaman); n++
            }
            return n
        }
        override suspend fun eskileriKapat(esik: Long, zaman: Long): Int {
            var n = 0
            for ((id, k) in satirlar.entries.toList()) if (k.durum == "BEKLIYOR" && k.olusturma < esik) {
                satirlar[id] = k.copy(durum = "SURESI_DOLDU", guncelleme = zaman); n++
            }
            return n
        }
        override suspend fun sil(yerelId: String): Int {
            val k = satirlar[yerelId] ?: return 0
            if (k.durum !in setOf("BEKLIYOR", "REDDEDILDI", "SURESI_DOLDU")) return 0
            satirlar.remove(yerelId); degisti(); return 1
        }
        override suspend fun buda(esik: Long): Int {
            val sil = satirlar.values.filter { it.durum in setOf("GONDERILDI", "REDDEDILDI", "SURESI_DOLDU") && it.guncelleme < esik }
            sil.forEach { satirlar.remove(it.yerelId) }
            return sil.size
        }
    }

    /** Sırayla verilen sonuçları döndürür; her çağrının anahtarını kaydeder. */
    private class SahteServis(vararg sonuclar: Any) : SosService {
        val kuyruk = ArrayDeque(sonuclar.toList())
        val anahtarlar = mutableListOf<String>()
        val govdeler = mutableListOf<SosIstegi>()
        override suspend fun send(istek: SosIstegi, idempotencyKey: String): SosYaniti {
            anahtarlar += idempotencyKey; govdeler += istek
            return when (val s = kuyruk.removeFirstOrNull() ?: SosYaniti("sos-1", "bekliyor")) {
                is SosYaniti -> s
                is Exception -> throw s
                else -> error("bilinmeyen")
            }
        }
        override suspend fun places(): List<SecilebilirYer> = emptyList()
    }

    private class SahteOturum(var kimlik: String) : SessionRepository {
        private fun oturum() = UserSession(displayName = "T", city = "", capabilities = emptySet(), isGuest = true, userId = kimlik)
        override fun session(): Flow<UserSession> = MutableStateFlow(oturum())
        override fun currentSession() = oturum()
    }

    private var aktifSunucu = "canli"

    private fun kuyruk(dao: SosDao, servis: SosService, oturum: SessionRepository = SahteOturum("u1")) =
        SosKuyrugu(dao, servis, oturum, { aktifSunucu }, saat = { simdi }, anahtarUret = { "sos-anahtar-${++sayac}" })

    @Test fun baglanti_varken_hemen_gider() = runTest {
        val dao = SahteDao(); val servis = SahteServis(SosYaniti("sos-42", "bekliyor"))
        val sonuc = kuyruk(dao, servis).bas(istek)
        assertTrue(sonuc is SosDenemesi.Kabul)
        val satir = dao.satirlar.values.single()
        assertEquals("GONDERILDI", satir.durum)
        assertEquals("sos-42", satir.sunucuId)
        assertEquals(listOf("sos-anahtar-1"), servis.anahtarlar)
    }

    @Test fun baglanti_yoksa_saklanir_sonra_ayni_anahtar_ve_govdeyle_gider() = runTest {
        val dao = SahteDao()
        val servis = SahteServis(IOException("ağ yok"), BackendException(503, "Sunucu şu anda yanıt veremiyor."), SosYaniti("sos-7", "bekliyor"))
        val k = kuyruk(dao, servis)
        val ilk = k.bas(istek)
        assertTrue(ilk is SosDenemesi.Bekliyor)
        assertEquals("BEKLIYOR", dao.satirlar.values.single().durum)

        simdi += 30_000
        assertTrue("503 sonrası hâlâ bekliyor", k.bekleyenleriGonder())
        simdi += 30_000
        assertFalse(k.bekleyenleriGonder())

        val satir = dao.satirlar.values.single()
        assertEquals("GONDERILDI", satir.durum)
        assertEquals(3, satir.deneme)
        assertEquals("her deneme aynı anahtar", setOf("sos-anahtar-1"), servis.anahtarlar.toSet())
        assertEquals("her deneme aynı gövde", 1, servis.govdeler.toSet().size)
    }

    @Test fun sunucu_tekrar_derse_gonderildi_sayilir() = runTest {
        val dao = SahteDao(); val servis = SahteServis(SosYaniti("sos-9", "atandi", tekrar = true))
        kuyruk(dao, servis).bas(istek)
        assertEquals("GONDERILDI", dao.satirlar.values.single().durum)
    }

    @Test fun acik_cagri_guncellendiyse_isaretlenir() = runTest {
        val dao = SahteDao(); val servis = SahteServis(SosYaniti("sos-9", "bekliyor", guncellendi = true))
        kuyruk(dao, servis).bas(istek)
        assertTrue(dao.satirlar.values.single().guncellendi)
    }

    @Test fun kalici_red_yeniden_denenmez() = runTest {
        for (kod in listOf(409, 422, 400)) {
            val dao = SahteDao(); val servis = SahteServis(BackendException(kod, "Sunucu metni $kod"))
            val k = kuyruk(dao, servis)
            val sonuc = k.bas(istek)
            assertTrue("$kod kalıcı", sonuc is SosDenemesi.Red)
            assertEquals("REDDEDILDI", dao.satirlar.values.single().durum)
            assertEquals("Sunucu metni $kod", dao.satirlar.values.single().hata)
            assertFalse(k.bekleyenleriGonder())
            assertEquals(1, servis.anahtarlar.size)
        }
    }

    @Test fun gecici_hatalar_bekletir() = runTest {
        for (e in listOf(BackendException(429, "x"), BackendException(401, "x"), BackendException(403, "SIFRE_DEGISMELI: x"), BackendException(500, "x"))) {
            val dao = SahteDao()
            val sonuc = kuyruk(dao, SahteServis(e)).bas(istek)
            assertTrue("${e.statusCode} geçici", sonuc is SosDenemesi.Bekliyor)
            assertEquals("BEKLIYOR", dao.satirlar.values.single().durum)
        }
        assertEquals(HataSinifi.KALICI_RED, hatayiSiniflandir(BackendException(403, "Bu islem icin yetkiniz yok.")).first)
    }

    @Test fun yetmis_iki_saatten_eski_sos_gonderilmez() = runTest {
        val dao = SahteDao(); val servis = SahteServis(IOException("ağ yok"))
        val k = kuyruk(dao, servis)
        k.bas(istek)
        simdi += SosKuyrugu.OMUR_MS + 1
        assertFalse(k.bekleyenleriGonder())
        assertEquals("SURESI_DOLDU", dao.satirlar.values.single().durum)
        assertEquals(1, servis.anahtarlar.size)
    }

    @Test fun baska_hesabin_sosu_bu_oturumla_gitmez() = runTest {
        val dao = SahteDao(); val servis = SahteServis(IOException("ağ yok"), SosYaniti("sos-5", "bekliyor"))
        val oturum = SahteOturum("u1")
        val k = kuyruk(dao, servis, oturum)
        k.bas(istek)
        oturum.kimlik = "u2"
        k.bekleyenleriGonder()
        assertEquals("u1'in SOS'u u2 ile gönderilmedi", 1, servis.anahtarlar.size)
        assertEquals("BEKLIYOR", dao.satirlar.values.single().durum)
        oturum.kimlik = "u1"
        k.bekleyenleriGonder()
        assertEquals("GONDERILDI", dao.satirlar.values.single().durum)
    }

    @Test fun baska_sunucuda_basilan_sos_o_sunucuya_gider() = runTest {
        val dao = SahteDao(); val servis = SahteServis(IOException("ağ yok"), SosYaniti("sos-8", "bekliyor"))
        aktifSunucu = "yerel-abc"
        val k = kuyruk(dao, servis)
        k.bas(istek)
        assertEquals("yerel-abc", dao.satirlar.values.single().sunucu)
        aktifSunucu = "canli"
        k.bekleyenleriGonder()
        assertEquals("yerel sunucuda basılan SOS canlıya gitmedi", 1, servis.anahtarlar.size)
        assertEquals("BEKLIYOR", dao.satirlar.values.single().durum)
        aktifSunucu = "yerel-abc"
        k.bekleyenleriGonder()
        assertEquals("GONDERILDI", dao.satirlar.values.single().durum)
    }

    @Test fun oturum_yoksa_kaydedilmez() = runTest {
        val dao = SahteDao()
        try {
            kuyruk(dao, SahteServis(), SahteOturum("")).bas(istek)
            fail("oturumsuz SOS kaydedilmemeli")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(dao.satirlar.isEmpty())
    }

    @Test fun gonderirken_kapanan_uygulama_kaydi_kaybetmez() = runTest {
        val dao = SahteDao(); val servis = SahteServis(SosYaniti("sos-3", "bekliyor"))
        // Uygulama "gönderiliyor" anında öldü: satır GONDERILIYOR'da kaldı.
        dao.ekle(SosEntity("y1", "sos-anahtar-x", "u1", """{"lat":37.0,"lon":37.0,"oncelik":"kritik","durumSecildi":false,"konumKaynagi":"gps"}""",
            "GONDERILIYOR", simdi, simdi, 0))
        val k = kuyruk(dao, servis)
        k.bekleyenleriGonder()
        assertEquals("3 dk dolmadan dokunulmaz", "GONDERILIYOR", dao.satirlar.getValue("y1").durum)
        simdi += SosKuyrugu.TAKILMA_MS + 1
        k.bekleyenleriGonder()
        assertEquals("GONDERILDI", dao.satirlar.getValue("y1").durum)
        assertEquals(listOf("sos-anahtar-x"), servis.anahtarlar)
    }

    @Test fun vazgecilen_bekleyen_silinir_gonderilen_silinmez() = runTest {
        val dao = SahteDao()
        val k = kuyruk(dao, SahteServis(IOException("ağ yok"), SosYaniti("sos-1", "bekliyor")))
        k.bas(istek)
        val id = dao.satirlar.keys.single()
        assertTrue(k.sil(id))
        assertTrue(dao.satirlar.isEmpty())
        k.bas(istek)
        assertFalse("gönderilmiş SOS cihazdan silinemez", k.sil(dao.satirlar.keys.single()))
    }

    @Test fun mahalle_aramasi_webdeki_kuralla() {
        val yerler = listOf(
            SecilebilirYer("Çukurova", "suburb", 37.0, 35.3, "Adana"),
            SecilebilirYer("Cumhuriyet", "neighbourhood", 37.0, 37.3, "Gaziantep"),
            SecilebilirYer("Mehmet Akif", "neighbourhood", 37.0, 37.3, "Gaziantep"),
            SecilebilirYer("Işıklar", "neighbourhood", 37.0, 37.3, "Hatay"),
        )
        assertEquals(listOf("Cumhuriyet", "Çukurova"), yerAra(yerler, "cu").map { it.ad }.sorted())
        assertEquals(listOf("Çukurova"), yerAra(yerler, "ÇUKUR").map { it.ad })
        assertEquals("kelime başı da bulunur", listOf("Mehmet Akif"), yerAra(yerler, "ak").map { it.ad })
        assertEquals("ortadaki harf dizisi eşleşmez", emptyList<String>(), yerAra(yerler, "kur").map { it.ad })
        assertEquals(listOf("Işıklar"), yerAra(yerler, "isik").map { it.ad })
        assertEquals(emptyList<String>(), yerAra(yerler, "  ").map { it.ad })
    }
}
