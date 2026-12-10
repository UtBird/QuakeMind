package com.quakemind.core.data.ilpaketi

import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.MapPointType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IlPaketiTest {
    private val paket = IlPaketi(
        kod = "gaziantep", il = "Gaziantep", surum = "abc", indirildi = 1_765_280_000_000,
        toplanma = listOf(
            PaketYeri("afad-1", "Yakın Park", "Şahinbey", lat = 37.0662, lon = 37.3830),
            PaketYeri("afad-2", "Uzak Alan", null, lat = 37.30, lon = 37.80),
        ),
        hizmetler = listOf(
            PaketYeri("osm-1", "Devlet Hastanesi", tur = "hastane", lat = 37.0700, lon = 37.3826),
            PaketYeri("osm-2", null, tur = "eczane", lat = 37.0665, lon = 37.3826),
            PaketYeri("osm-3", "Bilinmeyen", tur = "okul", lat = 37.0662, lon = 37.3826),
        ),
    )

    @Test fun yaricap_icindekiler_yakindan_uzaga_ve_kaynakli() {
        val sonuc = yakindakiler(listOf(paket), GeoPoint(37.0662, 37.3826), yaricapKm = 5.0)
        assertEquals(listOf("osm-2", "afad-1", "osm-1"), sonuc.map { it.id })
        assertEquals(MapPointType.PHARMACY, sonuc[0].type)
        assertEquals("Adı kayıtlı değil", sonuc[0].title)
        assertTrue("kaynak yazılı", sonuc.all { "il paketi" in it.statusText })
        assertTrue(sonuc.first { it.id == "afad-1" }.statusText.startsWith("AFAD toplanma alanı"))
    }

    @Test fun paket_yoksa_bos() =
        assertTrue(yakindakiler(emptyList(), GeoPoint(37.0, 37.0), 5.0).isEmpty())

    @Test fun tur_basina_sinir() {
        val cok = paket.copy(
            toplanma = (1..30).map { PaketYeri("t$it", "Alan $it", lat = 37.0662 + it * 1e-4, lon = 37.3826) },
            hizmetler = emptyList(),
        )
        assertEquals(10, yakindakiler(listOf(cok), GeoPoint(37.0662, 37.3826), 5.0).size)
    }
}
