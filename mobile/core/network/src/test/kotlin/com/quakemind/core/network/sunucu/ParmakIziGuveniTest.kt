package com.quakemind.core.network.sunucu

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** A-2: yerel CA'ya yalnız QR'deki parmak izi tutarsa ve zincir standart doğrulamadan geçerse güvenilir. */
class ParmakIziGuveniTest {
    private fun kaynak(ad: String) = javaClass.classLoader!!.getResourceAsStream("tls/$ad")!!
    private fun zincir(ad: String): Array<X509Certificate> =
        CertificateFactory.getInstance("X.509").generateCertificates(kaynak(ad)).map { it as X509Certificate }.toTypedArray()
    private val izler = Json.parseToJsonElement(kaynak("parmak_izleri.json").reader().readText()).jsonObject
    private val a = izler["a"]!!.jsonPrimitive.content
    private val b = izler["b"]!!.jsonPrimitive.content

    private fun reddedilir(guven: ParmakIziGuveni, z: Array<X509Certificate>) {
        try {
            guven.checkServerTrusted(z, "ECDHE_ECDSA")
            fail("kabul edilmemeliydi")
        } catch (_: CertificateException) {
        }
    }

    @Test fun parmak_izi_hesabi_sunucuyla_ayni() =
        assertEquals(a, ParmakIziGuveni.parmakIzi(zincir("zincir_a.pem").last()))

    @Test fun dogru_ca_ile_kabul() = ParmakIziGuveni(a).checkServerTrusted(zincir("zincir_a.pem"), "ECDHE_ECDSA")

    @Test fun baska_ca_parmak_izi_reddedilir() = reddedilir(ParmakIziGuveni(b), zincir("zincir_a.pem"))

    @Test fun ad_kisiti_disindaki_sunucu_reddedilir() = reddedilir(ParmakIziGuveni(a), zincir("zincir_disari.pem"))

    @Test fun imzasi_tutmayan_zincir_reddedilir() = reddedilir(ParmakIziGuveni(a), zincir("zincir_karisik.pem"))

    @Test fun bos_zincir_reddedilir() = reddedilir(ParmakIziGuveni(a), emptyArray())
}
