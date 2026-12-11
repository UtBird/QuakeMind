package com.quakemind.core.network.sunucu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCozucuTest {
    private val fp = (1..32).joinToString(":") { "%02X".format(it) }
    private fun qr(adresler: String, ca: String? = "\"$fp\"", tur: String = "quakemind-sunucu", s: Int = 1) =
        """{"tur":"$tur","s":$s,"adresler":[$adresler],"ca":${ca ?: "null"}}"""

    private fun gecerli(metin: String) = (QrCozucu.coz(metin, simdi = 1L) as QrSonucu.Gecerli).profil
    private fun neden(metin: String) = (QrCozucu.coz(metin) as QrSonucu.Gecersiz).neden

    @Test fun konsolun_qrsi_okunur() {
        val p = gecerli(qr("\"https://192.168.137.1:8443/\",\"https://furkan.local:8443/\""))
        assertEquals(listOf("https://192.168.137.1:8443/", "https://furkan.local:8443/"), p.adresler)
        assertEquals(fp, p.caParmakIzi)
        assertEquals("yerel-0102030405060708", p.id)
        assertEquals("01:02:03:04", p.kisaParmakIzi)
        assertEquals("https://192.168.137.1:8443/", p.tabanUrl)
        assertTrue(p.yerel)
    }

    @Test fun kucuk_harf_parmak_izi_buyutulur() =
        assertEquals(fp, gecerli(qr("\"https://10.42.0.1:8443/\"", "\"${fp.lowercase()}\"")).caParmakIzi)

    @Test fun baska_tur_ya_da_surum_reddedilir() {
        assertTrue(neden(qr("\"https://10.0.0.1/\"", tur = "wifi")).contains("QuakeMind"))
        assertTrue(neden(qr("\"https://10.0.0.1/\"", s = 2)).contains("güncelleyin"))
        assertTrue(neden("WIFI:S:ag;T:WPA;P:x;;").contains("QuakeMind"))
    }

    @Test fun ca_yoksa_http_sunucuya_baglanilmaz() =
        assertTrue(neden(qr("\"https://10.0.0.1/\"", ca = null)).contains("HTTPS"))

    @Test fun yerel_olmayan_ya_da_supheli_adres_reddedilir() {
        for (adres in listOf(
            "http://192.168.1.5:8443/",          // düz HTTP
            "https://8.8.8.8/",                   // internetteki IP
            "https://quakemind.example.com/",     // internetteki ad
            "https://dead.beef/",                 // onaltılık harflerle ad: DNS'e sorulmamalı
            "https://192.168.1.5:8443/api/x",     // yol
            "https://kullanici@192.168.1.5/",     // kullanıcı bilgisi
            "https://100.64.0.1/",                // CGNAT, özel ağ değil
        )) {
            assertTrue(adres, QrCozucu.coz(qr("\"$adres\"")) is QrSonucu.Gecersiz)
        }
    }

    @Test fun yerel_adresler_kabul() {
        for (adres in listOf("https://172.20.10.1:8443/", "https://169.254.1.2/", "https://laptop.lan:8443", "https://[fd00::1]:8443/")) {
            assertTrue(adres, QrCozucu.coz(qr("\"$adres\"")) is QrSonucu.Gecerli)
        }
    }

    @Test fun en_cok_dort_adres() {
        val adresler = (1..6).joinToString(",") { "\"https://192.168.1.$it:8443/\"" }
        assertEquals(QrCozucu.EN_COK_ADRES, gecerli(qr(adresler)).adresler.size)
    }

    @Test fun bozuk_parmak_izi_reddedilir() =
        assertTrue(neden(qr("\"https://10.0.0.1/\"", "\"AB:CD\"")).contains("parmak izi"))
}
