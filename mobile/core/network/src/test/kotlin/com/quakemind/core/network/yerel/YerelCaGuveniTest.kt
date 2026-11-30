package com.quakemind.core.network.yerel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Yerel CA güveni (G-16). Sertifikalar bu test için üretildi (2026–2046, EC P-256):
 * ad kısıtlı test CA'sı, onun 10.42.0.1 için imzaladığı sunucu sertifikası ve ilgisiz
 * ikinci bir CA. Yalnız açık sertifikalar; özel anahtar yok.
 */
class YerelCaGuveniTest {
    private fun sertifika(pem: String): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(pem.trimIndent().byteInputStream()) as X509Certificate

    private val ca = sertifika(CA_PEM)
    private val sunucu = sertifika(SUNUCU_PEM)
    private val baskaCa = sertifika(BASKA_CA_PEM)

    @Test
    fun parmakIzi_sunucuyla_ayni_bicimde() {
        assertEquals(CA_IZ, parmakIzi(ca))
    }

    @Test
    fun dogru_ca_ile_zincir_kabul() {
        YerelCaGuveni(CA_IZ).checkServerTrusted(arrayOf(sunucu, ca), "ECDHE_ECDSA")
    }

    @Test
    fun zincirde_ca_yoksa_red() {
        assertThrows(CertificateException::class.java) {
            YerelCaGuveni(CA_IZ).checkServerTrusted(arrayOf(sunucu), "ECDHE_ECDSA")
        }
    }

    @Test
    fun parmak_izi_baska_ca_ise_red() {
        assertThrows(CertificateException::class.java) {
            YerelCaGuveni(BASKA_IZ).checkServerTrusted(arrayOf(sunucu, ca), "ECDHE_ECDSA")
        }
    }

    @Test
    fun parmak_izi_tutan_ca_sunucuyu_imzalamamissa_red() {
        // Zincire QR'daki parmak iziyle eşleşen bir CA eklemek yetmez: sunucu sertifikası
        // o CA'nın imzasını taşımalı (platformun zincir doğrulaması).
        assertThrows(CertificateException::class.java) {
            YerelCaGuveni(BASKA_IZ).checkServerTrusted(arrayOf(sunucu, baskaCa), "ECDHE_ECDSA")
        }
    }

    @Test
    fun istemci_sertifikasi_kabul_edilmez() {
        assertThrows(CertificateException::class.java) {
            YerelCaGuveni(CA_IZ).checkClientTrusted(arrayOf(sunucu), "ECDHE_ECDSA")
        }
    }

    private companion object {
        const val CA_IZ = "4C:4F:CE:3A:93:DF:FF:70:15:E6:F6:C4:78:C7:D2:26:FB:5C:06:C6:84:43:EF:DC:EF:69:A7:CC:C4:B5:1C:44"
        const val BASKA_IZ = "C1:93:F1:E2:AE:7C:95:73:DD:35:6D:B8:2D:BE:23:CA:16:71:8C:58:95:E6:AC:48:EC:DA:17:63:60:73:61:0C"
        val CA_PEM = """
-----BEGIN CERTIFICATE-----
MIIBlDCCATugAwIBAgIUCOmVgPCX58y2HXOxyWuhEN3+AoEwCgYIKoZIzj0EAwIw
HDEaMBgGA1UEAwwRUXVha2VNaW5kIHRlc3QgQ0EwHhcNMjYwMTAxMDAwMDAwWhcN
NDYwMTAxMDAwMDAwWjAcMRowGAYDVQQDDBFRdWFrZU1pbmQgdGVzdCBDQTBZMBMG
ByqGSM49AgEGCCqGSM49AwEHA0IABPiXTc//kHBxmg6TA/dNfeApobk3kRtCwZyx
7fxUbd98XGaDCH0fDKilLefqSTl7sdeOawVSFziOcgbN+Hmpq6KjWzBZMBIGA1Ud
EwEB/wQIMAYBAf8CAQAwDgYDVR0PAQH/BAQDAgEGMDMGA1UdHgEB/wQpMCegJTAL
gglsb2NhbGhvc3QwCocICgAAAP8AAAAwCocIwKgAAP//AAAwCgYIKoZIzj0EAwID
RwAwRAIgOL1J2/EN1jDtUmcfFPDgxmiBkH+5vBpMf777ZPZh/LwCIA8f0y33kkod
IJNaUgystvlOlhF1yPZwA8m5IBDl6rCV
-----END CERTIFICATE-----
"""
        val SUNUCU_PEM = """
-----BEGIN CERTIFICATE-----
MIIBbDCCAROgAwIBAgIUOFxKDW/YnRvS9meB3+0TsiFT+OkwCgYIKoZIzj0EAwIw
HDEaMBgGA1UEAwwRUXVha2VNaW5kIHRlc3QgQ0EwHhcNMjYwMTAxMDAwMDAwWhcN
NDYwMTAxMDAwMDAwWjAZMRcwFQYDVQQDDA5RdWFrZU1pbmQgdGVzdDBZMBMGByqG
SM49AgEGCCqGSM49AwEHA0IABJXchvuh1rakv/P5YL/x78Xl9XbQR5JbUBCTFHFu
Lpi3zs1d4Wnp5qCSWmKldjulhffZAO17ylfBjxS+pSQI5qejNjA0MAwGA1UdEwEB
/wQCMAAwDwYDVR0RBAgwBocECioAATATBgNVHSUEDDAKBggrBgEFBQcDATAKBggq
hkjOPQQDAgNHADBEAiB4fOTuw3gRDNN8+Jgf42sXyDyFF2VT4fXJt0kauBEKcwIg
AX8dTXoqu2LUcUzYmg7+FF1Xvm71UTMXU7q5aU5zUJA=
-----END CERTIFICATE-----
"""
        val BASKA_CA_PEM = """
-----BEGIN CERTIFICATE-----
MIIBgjCCASmgAwIBAgIUZq7jjCOH70SAORBY+l2KpqTBkswwCgYIKoZIzj0EAwIw
EzERMA8GA1UEAwwIQmFza2EgQ0EwHhcNMjYwMTAxMDAwMDAwWhcNNDYwMTAxMDAw
MDAwWjATMREwDwYDVQQDDAhCYXNrYSBDQTBZMBMGByqGSM49AgEGCCqGSM49AwEH
A0IABFoKYmoLZA4Oaa3o91ASgQ3k394nTnuECOBqU0V48eSRz0YeSIfkYzOMxbrs
iGpTA+XJ7keMrcu9XKiU56YktAOjWzBZMBIGA1UdEwEB/wQIMAYBAf8CAQAwDgYD
VR0PAQH/BAQDAgEGMDMGA1UdHgEB/wQpMCegJTALgglsb2NhbGhvc3QwCocICgAA
AP8AAAAwCocIwKgAAP//AAAwCgYIKoZIzj0EAwIDRwAwRAIgNhgCK/AAftdXUqNa
Z/3z2spSBwnbENsVFXCWiHGJqxoCIBrgyhopQrjIw4dZ7BH1eaS1hNchRK3ssNHO
Ckj+0dmk
-----END CERTIFICATE-----
"""
    }
}
