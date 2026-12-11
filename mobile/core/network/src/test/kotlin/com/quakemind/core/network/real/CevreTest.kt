package com.quakemind.core.network.real

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tehlike katmanı ve rota yanıtları (G-10, G-11): koordinat sırası sunucuyla aynı mı. */
class CevreTest {
    @Test
    fun cevre_kapanma_cizgisi_enlem_boylam_sirasinda() {
        val c = cevreOku(Json.parseToJsonElement("""
            {"kutu":[37.0,37.3,37.1,37.4],
             "kapaliYollar":[{"id":"k1","lon":37.06,"lat":37.38,"cizgi":[[37.381,37.061],[37.382,37.062]]},
                             {"id":"k2","lon":37.07,"lat":37.39,"cizgi":null}],
             "hasarBolgeleri":[{"kare":[37.3800,37.0600,37.3825,37.0625],"sayi":7,"seviye":2,
                                "kaynaklar":{"uydu":4,"fotograf":2,"metin":1},"sonZaman":1000}],
             "kaynak":{"kapaliYollar":"Uydu","hasarBolgeleri":"Bildirim","uyari":"Resmî uyarılara uyun."}}
        """).jsonObject)
        assertEquals(2, c.kapaliYollar.size)
        assertEquals(37.381, c.kapaliYollar[0].cizgi[0].latitude, 1e-9)
        assertEquals(37.061, c.kapaliYollar[0].cizgi[0].longitude, 1e-9)
        assertTrue(c.kapaliYollar[1].cizgi.isEmpty())
        val h = c.hasarBolgeleri.single()
        assertEquals(37.38, h.guney, 1e-9)
        assertEquals(37.0625, h.dogu, 1e-9)
        assertEquals(2, h.seviye)
        assertEquals(4, h.uydu)
        assertEquals("Resmî uyarılara uyun.", c.uyari)
    }

    @Test
    fun yurume_rotasi_boylam_enlem_sirasinda_adimli() {
        val r = yurumeRotasiOku(Json.parseToJsonElement("""
            {"koordinatlar":[[37.06,37.38],[37.07,37.39]],"uzunlukM":1250,"yuruyusDk":16,
             "adimlar":[{"ad":"Atatürk Cd.","uzunlukM":800,"manevra":"basla","yon":"kuzeydoğu"},{"ad":"","uzunlukM":450,"manevra":"sol"}],
             "algoritma":"Dijkstra","hasar":{"kapanma":2,"hasarNoktasi":1,"rotadaRiskliM":0,"rotadaKapanma":0},
             "baglanti":{"baslangicM":12,"hedefM":5},"kaynak":{"ag":"x","osm":"2026-11-01","uretim":"y"},"uyari":"u"}
        """).jsonObject, yedek = false)
        assertEquals(37.38, r.koordinatlar[0].latitude, 1e-9)
        assertEquals(37.06, r.koordinatlar[0].longitude, 1e-9)
        assertEquals(2, r.adimlar.size)
        assertEquals("kuzeydoğu", r.adimlar[0].yon)
        assertTrue(r.kaynak.contains("2026-11-01"))
    }

    @Test
    fun sokak_rotasi_kapanma_sayisini_okur() {
        val r = yurumeRotasiOku(Json.parseToJsonElement("""
            {"koordinatlar":[[37.06,37.38],[37.07,37.39]],"uzunlukM":900,"yuruyusDk":11,
             "kaynak":"OSRM yaya profili","kapanma":{"cevrede":3,"rotada":1,"denenenRota":4,"sapmaDenendi":true},"uyari":"Dikkat"}
        """).jsonObject, yedek = true)
        assertEquals(1, r.rotadaKapanma)
        assertEquals("OSRM yaya profili", r.kaynak)
        assertTrue(r.adimlar.isEmpty())
        assertTrue(r.yedek)
    }
}
