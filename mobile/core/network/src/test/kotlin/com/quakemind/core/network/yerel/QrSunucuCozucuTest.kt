package com.quakemind.core.network.yerel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QrSunucuCozucuTest {
    private val iz = (1..32).joinToString(":") { "AB" }

    private fun qr(adresler: String = """["https://10.42.0.1:8443/"]""", ca: String? = "\"$iz\"", tur: String = "quakemind-sunucu", s: Int = 1) =
        """{"tur":"$tur","s":$s,"adresler":$adresler,"ca":${ca ?: "null"}}"""

    @Test
    fun gecerli_qr_cozulur() {
        val b = QrSunucuCozucu.coz(qr())
        assertEquals(listOf("https://10.42.0.1:8443/"), b.adresler)
        assertEquals(iz, b.caParmakIzi)
    }

    @Test
    fun kucuk_harf_parmak_izi_buyutulur() {
        assertEquals(iz, QrSunucuCozucu.coz(qr(ca = "\"${iz.lowercase()}\"")).caParmakIzi)
    }

    @Test
    fun yanlis_tur_ya_da_surum_reddedilir() {
        assertThrows(GecersizQrHatasi::class.java) { QrSunucuCozucu.coz(qr(tur = "baska")) }
        assertThrows(GecersizQrHatasi::class.java) { QrSunucuCozucu.coz(qr(s = 2)) }
        assertThrows(GecersizQrHatasi::class.java) { QrSunucuCozucu.coz("https://10.42.0.1:8443/") }
    }

    @Test
    fun ca_yoksa_http_sunucu_reddedilir() {
        assertThrows(GecersizQrHatasi::class.java) { QrSunucuCozucu.coz(qr(ca = null)) }
    }

    @Test
    fun yalniz_https_ve_yerel_adresler_kalir() {
        val b = QrSunucuCozucu.coz(qr("""["http://10.42.0.1:8443/","https://ornek.com/","https://192.168.137.1:8443","https://10.42.0.1:8443/x?y=1","https://10.42.0.1:8443/"]"""))
        assertEquals(listOf("https://192.168.137.1:8443/", "https://10.42.0.1:8443/"), b.adresler)
    }

    @Test
    fun hic_yerel_adres_yoksa_red() {
        assertThrows(GecersizQrHatasi::class.java) { QrSunucuCozucu.coz(qr("""["https://8.8.8.8/"]""")) }
    }

    @Test
    fun yerel_adres_kumesi_sunucunun_ad_kisitiyla_ayni() {
        for (h in listOf("localhost", "laptop.local", "a.lan", "x.home.arpa", "y.internal", "10.1.2.3", "127.0.0.1",
            "172.16.0.1", "172.31.255.255", "192.168.1.191", "169.254.1.1", "::1", "fd00::1", "fe80::1")) {
            assertTrue(h, QrSunucuCozucu.yerelMi(h))
        }
        for (h in listOf("ornek.com", "8.8.8.8", "172.32.0.1", "100.64.0.1", "192.169.0.1", "2001:db8::1", "local")) {
            assertFalse(h, QrSunucuCozucu.yerelMi(h))
        }
    }
}
