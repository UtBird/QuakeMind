package com.quakemind.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZonedDateTime

class ZamanBicimiTest {
    // 9 Aralık 2026 15:00 Türkiye saati (UTC+3)
    private val simdi = ZonedDateTime.of(2026, 12, 9, 15, 0, 0, 0, ZamanBicimi.TURKIYE).toInstant().toEpochMilli()

    private fun ms(y: Int, ay: Int, g: Int, s: Int, dk: Int) =
        ZonedDateTime.of(y, ay, g, s, dk, 0, 0, ZamanBicimi.TURKIYE).toInstant().toEpochMilli()

    @Test fun bugun_yalniz_saat() = assertEquals("14:05", ZamanBicimi.goster(ms(2026, 12, 9, 14, 5), simdi))

    @Test fun dun() = assertEquals("Dün 23:48", ZamanBicimi.goster(ms(2026, 12, 8, 23, 48), simdi))

    @Test fun bu_yil() = assertEquals("12 Kas 09:30", ZamanBicimi.goster(ms(2026, 11, 12, 9, 30), simdi))

    @Test fun gecen_yil() = assertEquals("12 Ara 2025 09:30", ZamanBicimi.goster(ms(2025, 12, 12, 9, 30), simdi))

    @Test fun utc_metin_turkiye_saatine_doner() {
        // Katalog "2026-12-09 08:00:00+00:00" ya da saat dilimsiz UTC yazar → 11:00 TR
        assertEquals("11:00", ZamanBicimi.metinden("2026-12-09 08:00:00+00:00", simdi))
        assertEquals("11:00", ZamanBicimi.metinden("2026-12-09T08:00:00", simdi))
        assertEquals("11:00", ZamanBicimi.metinden("2026-12-09T08:00:00Z", simdi))
    }

    @Test fun milisaniye_ve_saniye_sayisi() {
        val an = ms(2026, 12, 9, 14, 5)
        assertEquals("14:05", ZamanBicimi.metinden(an.toString(), simdi))
        assertEquals("14:05", ZamanBicimi.metinden((an / 1000).toString(), simdi))
        assertEquals("14:05", ZamanBicimi.metinden("$an.0", simdi))
    }

    @Test fun okunamayan_metin_oldugu_gibi_kalir() {
        assertNull(ZamanBicimi.ayristir("dün akşam"))
        assertEquals("dün akşam", ZamanBicimi.metinden("dün akşam", simdi))
        assertEquals("", ZamanBicimi.metinden(null, simdi))
    }
}
