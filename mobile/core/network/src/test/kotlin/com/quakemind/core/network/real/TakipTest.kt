package com.quakemind.core.network.real

import com.quakemind.core.model.DurumTonu
import com.quakemind.core.model.afetzedeDurumu
import com.quakemind.core.model.enIleriGorev
import com.quakemind.core.model.sonrakiAdim
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Afetzede takibi ve ekip ekranı (G-07, G-08): yanıt okuyucular sunucunun biçimini
 * (`uclar/gorev_bicim.py` `gorev_cikti`, `uclar/sozlesme.py` `_sos_cikti`, `uclar/gorev.py` `/api/ekibim`)
 * doğru okuyor mu, afetzedeye gösterilen durum web'deki kurallarla aynı mı.
 */
class TakipTest {
    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    private val yoldaGorev = """
        {"id":"g1","hedefTur":"sos","hedefId":"s1","durum":"yolda","kisiSayisi":4,"ekDestek":false,
         "atandi":1000,"yolaCikti":2000,"vardi":null,"bitti":null,
         "ekip":{"id":"e1","ad":"AKUT 3","kurum":"AKUT","tur":"arama-kurtarma"},
         "cikis":{"lon":37.0,"lat":37.3,"yerAdi":"Merkez"},
         "ekipKonumu":{"lon":37.05,"lat":37.36,"yerAdi":"Yeşilyurt","zaman":2500},
         "kalanM":1840,"yol":{"mesafeM":2300,"sureDk":6,"kapanmadanGecer":0},"rota":[[37.05,37.36],[37.06,37.38]]}
    """

    @Test
    fun gorev_sunucu_bicimini_okur() {
        val g = gorevOku(json(yoldaGorev))
        assertEquals("yolda", g.durum)
        assertEquals("AKUT 3", g.ekip.ad)
        assertEquals(4, g.kisiSayisi)
        assertEquals(37.36, g.ekipKonumu!!.lat, 1e-9)
        assertEquals(37.05, g.ekipKonumu!!.lon, 1e-9)
        assertEquals("Yeşilyurt", g.ekipKonumu!!.yerAdi)
        assertEquals(1840, g.kalanM)
        assertEquals(6, g.yolSureDk)
        assertNull(g.vardi)
        assertTrue(g.acik)
    }

    @Test
    fun ekip_gorevi_rotayi_lon_lat_sirasiyla_okur() {
        // J-202: sunucu rotayı [lon, lat] gönderir; GeoPoint(lat, lon) olmalı.
        val g = ekipGoreviOku(json(yoldaGorev.trim().removeSuffix("}") + ""","yol":{"mesafeM":2300,"sureDk":6,"kapanmadanGecer":2}}"""))
        assertEquals(2, g.rota.size)
        assertEquals(37.36, g.rota[0].latitude, 1e-9)
        assertEquals(37.05, g.rota[0].longitude, 1e-9)
        assertEquals(2, g.kapanmadanGecer)
        val bos = ekipGoreviOku(json("""{"id":"g2","durum":"atandi","ekip":{"id":"e1"}}"""))
        assertTrue(bos.rota.isEmpty())
        assertEquals(0, bos.kapanmadanGecer)
    }

    @Test
    fun sos_bildirimi_gorevle_ve_guncellemeyle() {
        val b = sosBildirimi(json("""
            {"id":"s1","lon":37.06,"lat":37.38,"oncelik":"kritik","durum":"atandi","zaman":900,
             "mahalle":"Yeşilyurt","ekipId":"e1","durumSecildi":true,"guncellemeSayisi":2,
             "gorevler":[$yoldaGorev]}
        """))
        assertEquals("sos", b.tur)
        assertEquals("Mahsur kaldım", b.baslik)
        assertEquals(2, b.guncellemeSayisi)
        assertFalse(b.eskiAtama)
        val d = afetzedeDurumu(b) { "12:00" }
        assertEquals("Ekip yolda", d.baslik)
        assertTrue(d.aciklama, d.aciklama.startsWith("AKUT 3 (4 kişi) 12:00'de yola çıktı."))
        assertTrue(d.aciklama.contains("~6 dk"))
        assertEquals(DurumTonu.IYI, d.ton)
    }

    @Test
    fun durum_secilmeyen_sos_ve_eski_atama() {
        val b = sosBildirimi(json("""{"id":"s2","lon":1,"lat":2,"oncelik":"kritik","durum":"atandi","zaman":1,"ekipId":"e9","durumSecildi":false,"gorevler":[]}"""))
        assertEquals("SOS (durum seçilmedi)", b.baslik)
        assertTrue(b.eskiAtama)
        assertEquals("Ekip görevlendirildi", afetzedeDurumu(b).baslik)
    }

    @Test
    fun bekleyen_sos_ve_iptal_edilen_gorev() {
        val iptal = yoldaGorev.replace("\"durum\":\"yolda\"", "\"durum\":\"iptal\"")
        val b = sosBildirimi(json("""{"id":"s3","lon":1,"lat":2,"oncelik":"orta","durum":"bekliyor","zaman":1,"gorevler":[$iptal]}"""))
        val d = afetzedeDurumu(b)
        assertEquals("Bekliyor", d.baslik)
        assertTrue(d.aciklama.contains("başka ekip gönderecek"))
        assertEquals(DurumTonu.BEKLIYOR, d.ton)
    }

    @Test
    fun ihbar_bildirimi_ihtiyac_ve_goruldu() {
        val b = ihbarBildirimi(json("""{"id":"i1","tur":"ihtiyac","durum":"goruldu","zaman":5,"ihtiyaclar":["su","isinma"],"gorevler":[]}"""))
        assertEquals("İhtiyaç: Su, Isınma", b.baslik)
        val d = afetzedeDurumu(b)
        assertEquals("Görüldü", d.baslik)
        assertEquals(DurumTonu.IYI, d.ton)
        val y = ihbarBildirimi(json("""{"id":"i2","tur":"metin","durum":"yeni","zaman":5,"etiket":"Enkaz Bildirimi"}"""))
        assertEquals("Enkaz Bildirimi", y.baslik)
        assertEquals("Alındı", afetzedeDurumu(y).baslik)
    }

    @Test
    fun kapanan_kayit_biten_ekibi_yazar() {
        val biten = yoldaGorev.replace("\"durum\":\"yolda\"", "\"durum\":\"tamamlandi\"").replace("\"bitti\":null", "\"bitti\":9000")
        val b = sosBildirimi(json("""{"id":"s4","lon":1,"lat":2,"oncelik":"yuksek","durum":"kapandi","zaman":1,"gorevler":[$biten]}"""))
        assertEquals("Kapandı", afetzedeDurumu(b) { "13:30" }.baslik)
        assertEquals("AKUT 3 işini bitirdi · 13:30.", afetzedeDurumu(b) { "13:30" }.aciklama)
    }

    @Test
    fun en_ileri_gorev_ve_sonraki_adim() {
        val g1 = gorevOku(json(yoldaGorev))
        val g2 = gorevOku(json(yoldaGorev.replace("\"durum\":\"yolda\"", "\"durum\":\"olay-yerinde\"").replace("\"id\":\"g1\"", "\"id\":\"g2\"")))
        assertEquals("g2", enIleriGorev(listOf(g1, g2))!!.id)
        assertEquals("yolda" to "Yola çıktık", sonrakiAdim("atandi"))
        assertEquals("tamamlandi" to "İşimiz bitti", sonrakiAdim("olay-yerinde"))
        assertNull(sonrakiAdim("tamamlandi"))
    }

    @Test
    fun ekibim_ekipsiz_ve_gorevli() {
        val bos = ekibimOku(json("""{"ekip":null,"gorev":null,"gecmis":[]}"""))
        assertNull(bos.ekip)
        val tam = ekibimOku(json("""
            {"ekip":{"id":"e1","ad":"AKUT 3","kurum":"AKUT","kisiSayisi":6,"durum":"musait","uyeler":[{"id":"u1","adSoyad":"Saha Bir"}]},
             "gorev":${yoldaGorev.trimEnd().removeSuffix("}")},
               "hedef":{"tur":"sos","id":"s1","lon":37.06,"lat":37.38,"mahalle":"Yeşilyurt","oncelik":"kritik","etiket":null,"durum":"atandi"},
               "olay":{"id":"s1","metin":"Bina çöktü","kisiSayisi":3,"ihtiyaclar":["ilac"],"konumKaynagi":"gps","konumDogrulukM":12}},
             "gecmis":[]}
        """))
        assertEquals(listOf("Saha Bir"), tam.ekip!!.uyeler)
        assertEquals(37.38, tam.gorev!!.hedef!!.lat!!, 1e-9)
        assertEquals("Bina çöktü", tam.gorev!!.olay!!.metin)
        assertEquals(listOf("ilac"), tam.gorev!!.olay!!.ihtiyaclar)
        assertEquals(12, tam.gorev!!.olay!!.konumDogrulukM)
    }

    @Test
    fun konum_esigi_web_ile_ayni() {
        assertTrue(konumGonderilsinMi(null, 37.0, 37.0, 0))
        val once = Triple(37.0, 37.0, 0L)
        assertFalse("10 sn, ~11 m", konumGonderilsinMi(once, 37.0001, 37.0, 10_000))
        assertTrue("10 sn, ~33 m", konumGonderilsinMi(once, 37.0003, 37.0, 10_000))
        assertTrue("30 sn geçti", konumGonderilsinMi(once, 37.0, 37.0, 30_000))
    }
}
