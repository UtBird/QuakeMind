package com.quakemind.feature.map.altlik

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** İnternetsiz harita zemini (A-10): paket biçimi, izdüşüm ve bölge seçimi. */
class AltlikHesapTest {
    @Test
    fun ardisik_fark_web_ile_ayni_acilir() {
        // backend/veri/altlik/antep.json.gz ilk yolun ilk üç köşesi (koord[:6]).
        val acik = deltaAc(intArrayOf(3737252, 3707644, -26, 18, -3, 6))
        assertArrayEquals(intArrayOf(3737252, 3707644, 3737226, 3707662, 3737223, 3707668), acik)
    }

    @Test
    fun nesne_kutusu_ve_son_indeksi() {
        val k = KodluKatman(intArrayOf(0, 2), intArrayOf(10, 20, 30, 5, 100, 100, 90, 120, 95, 110))
        assertEquals(2, k.adet)
        assertEquals(2, k.son(0))
        assertEquals(5, k.son(1))
        assertArrayEquals(intArrayOf(10, 5, 30, 20, 90, 100, 100, 120), k.kutu)
    }

    @Test
    fun mercator_bilinen_degerler() {
        assertEquals(128.0, Mercator.dunyaX(0.0, 0), 1e-9)
        assertEquals(128.0, Mercator.dunyaY(0.0, 0), 1e-9)
        // z=10'da Gaziantep (37.37 D, 37.07 K) karo x=618, y=398 (OSM wiki formülüyle Python’da hesaplandı).
        assertEquals(618, (Mercator.dunyaX(37.37, 10) / 256).toInt())
        assertEquals(398, (Mercator.dunyaY(37.07, 10) / 256).toInt())
        assertEquals(37.07, Mercator.enlem(Mercator.dunyaY(37.07, 14), 14), 1e-9)
        assertEquals(37.37, Mercator.boylam(Mercator.dunyaX(37.37, 14), 14), 1e-9)
    }

    @Test
    fun karo_kutusu_karonun_icini_kapsar() {
        val k = Mercator.karoKutusu(618, 398, 10)
        assertTrue(k[0] < 37.37 && 37.37 < k[2])
        assertTrue(k[1] < 37.07 && 37.07 < k[3])
        val pay = Mercator.karoKutusu(618, 398, 10, payPiksel = 8)
        assertTrue(pay[0] < k[0] && pay[3] > k[3])
    }

    @Test
    fun bolge_secimi_ulke_ve_operasyon_once() {
        val katalog = listOf(
            AltlikKatalogBolgesi("ulke", "ulke", doubleArrayOf(25.0, 35.0, 45.0, 43.0), 1),
            AltlikKatalogBolgesi("gaziantepil", "il", doubleArrayOf(36.5, 36.5, 38.0, 37.5), 1),
            AltlikKatalogBolgesi("antep", "operasyon", doubleArrayOf(37.28994, 36.98765, 37.47006, 37.13235), 1),
        )
        assertEquals(listOf("ulke", "antep"), gerekenBolgeler(katalog, 37.0662, 37.3826).map { it.id })
        assertEquals(listOf("ulke", "gaziantepil"), gerekenBolgeler(katalog, 36.7, 37.0).map { it.id })
        assertEquals(listOf("ulke"), gerekenBolgeler(katalog, null, null).map { it.id })
    }

    @Test
    fun katalog_okunur_gecersiz_ad_atilir() {
        val k = katalogOku("""{"bolgeler":[{"id":"antep","tur":"operasyon","kutu":[37.2,36.9,37.4,37.1],"boyutBayt":2427265},
            {"id":"../x","kutu":[1,2,3,4]},{"id":"eski","kutu":[1,2,3,4]}]}""")
        assertEquals(listOf("antep", "eski"), k.map { it.id })
        assertEquals("operasyon", k[1].tur)
    }

    @Test
    fun gorunurluk_kurallari() {
        assertTrue(Gorunurluk.yol(0, 6))
        assertFalse(Gorunurluk.yol(3, 12))
        assertTrue(Gorunurluk.yol(3, 13))
        assertFalse(Gorunurluk.yapi(14))
        assertTrue(Gorunurluk.yapi(15))
    }

    @Test
    fun izgara_adaylari_kaba_taramayla_ayni() {
        // 300 rastgele küçük nesne + bir büyük; her sorguda ızgara adayları ⊇ kutusu kesişenler.
        val r = java.util.Random(7)
        val bas = IntArray(301) { it * 2 }
        val koord = IntArray(1204)
        for (n in 0 until 300) {
            val x = r.nextInt(100_000); val y = r.nextInt(100_000)
            koord[4 * n] = x; koord[4 * n + 1] = y; koord[4 * n + 2] = x + r.nextInt(800); koord[4 * n + 3] = y + r.nextInt(800)
        }
        koord[1202] = 100_000; koord[1203] = 100_000 // son nesne bütün alanı kaplar: 'büyükler' listesi
        val k = KodluKatman(bas.copyOf(301), koord)
        repeat(50) {
            val b = r.nextInt(100_000) - 5_000; val g = r.nextInt(100_000) - 5_000
            val d = b + r.nextInt(20_000); val kz = g + r.nextInt(20_000)
            val kaba = (0 until k.adet).filter { n ->
                !(k.kutu[4 * n + 2] < b || k.kutu[4 * n] > d || k.kutu[4 * n + 3] < g || k.kutu[4 * n + 1] > kz)
            }
            val aday = k.adaylar(b, g, d, kz, 1_000).toSet()
            assertTrue(aday.containsAll(kaba))
        }
    }
}
