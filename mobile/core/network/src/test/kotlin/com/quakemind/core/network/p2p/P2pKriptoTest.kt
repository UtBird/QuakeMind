package com.quakemind.core.network.p2p

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECPrivateKeySpec

/**
 * Sözleşme uyumu (P2P_SOZLESMESI.md §8): sunucunun sabit vektörü `backend/tests/veri/p2p_vektor.json`
 * kopyalanmadan okunur. Vektör ya da sözleşme değişirse bu test kırılır.
 */
class P2pKriptoTest {
    private val vektor: JsonObject by lazy {
        val f = listOf("../../../backend/tests/veri/p2p_vektor.json", "../../backend/tests/veri/p2p_vektor.json")
            .map(::File).firstOrNull { it.exists() } ?: error("p2p_vektor.json bulunamadı (depo kökünden backend/tests/veri)")
        Json.parseToJsonElement(f.readText(Charsets.UTF_8)).jsonObject
    }

    private fun s(o: JsonObject, ad: String) = o[ad]!!.jsonPrimitive.content
    private fun ozel(ad: String): PrivateKey {
        val hex = s(vektor["ozelAnahtarHex"]!!.jsonObject, ad)
        return KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(hex, 16), P256.parametreler))
    }

    /** Testte yazılım anahtarı; telefonda Keystore. */
    private class YazilimImzaci(private val ozel: PrivateKey, override val acikNokta: ByteArray) : Imzaci {
        override fun imzala(metin: ByteArray): ByteArray =
            Signature.getInstance("SHA256withECDSA").run { initSign(ozel); update(metin); sign() }
    }

    private val zarf by lazy { Zarf.oku(vektor["zarf"]!!.jsonObject) }

    @Test
    fun kid_ve_imza_metni_vektorle_ayni() {
        assertEquals(s(vektor, "kid"), P256.kid(B64u.d(s(vektor, "cihazAcik"))))
        assertEquals(s(vektor, "imzaMetni"), String(imzaMetni(zarf), Charsets.UTF_8))
    }

    @Test
    fun vektor_zarfi_dogrulanir_ve_acilir() {
        zarfDogrula(zarf)
        val yuk = Json.parseToJsonElement(sifreCoz(zarf, ozel("alici"))).jsonObject
        assertEquals(vektor["yuk"]!!.jsonObject, yuk)
    }

    @Test
    fun ttl_imzaya_girmez_degisen_alan_reddedilir() {
        zarfDogrula(zarf.copy(ttl = 3))
        for (bozuk in listOf(zarf.copy(tur = "ihbar"), zarf.copy(olusma = zarf.olusma + 1), zarf.copy(ilkTtl = 9, ttl = 9))) {
            try { zarfDogrula(bozuk); fail("bozuk zarf kabul edildi") } catch (e: ZarfHatasi) { assertEquals("imza", e.neden) }
        }
        try { zarfDogrula(zarf.copy(mid = "AAAAAAAAAAAAAAAAAAAAAA.17")); fail() } catch (e: ZarfHatasi) { assertEquals("bicim", e.neden) }
    }

    @Test
    fun aad_mid_govde_baska_zarfa_tasinamaz() {
        // Aynı cihaz, başka sıra: imza yeniden atılsa bile gövde açılmaz.
        try {
            sifreCoz(zarf.copy(mid = zarf.kid + ".18"), ozel("alici")); fail("gövde başka mid ile açıldı")
        } catch (e: ZarfHatasi) { assertEquals("sifre", e.neden) }
    }

    @Test
    fun kotlinin_urettigi_zarf_dogrulanir_ve_acilir() {
        val imzaci = YazilimImzaci(ozel("cihaz"), B64u.d(s(vektor, "cihazAcik")))
        val alici = ProjeAnahtari("test-1", s(vektor, "aliciAcik"))
        val yuk = """{"lat":37.0662,"lon":37.3826,"oncelik":"kritik","metin":"Enkaz altındayız","kisiSayisi":2}"""
        val z = zarfOlustur(imzaci, 42, "sos", yuk, alici, ilkTtl = 8, olusma = 1_765_290_000_000)
        assertEquals(s(vektor, "kid") + ".42", z.mid)
        zarfDogrula(z)
        assertEquals(yuk, sifreCoz(z, ozel("alici")))
        // Python referansıyla çapraz denetim için dosyaya yazılır (araç: backend p2p_zarf.zarf_dogrula).
        File("build/p2p_kotlin_zarf.json").apply { parentFile?.mkdirs() }.writeText(z.metin())
    }

    @Test
    fun hkdf_rfc5869_test_vakasi_1() {
        // RFC 5869 A.1: HKDF-SHA256.
        val ikm = ByteArray(22) { 0x0b }
        val salt = ByteArray(13) { it.toByte() }
        val info = ByteArray(10) { (0xf0 + it).toByte() }
        val okm = hkdf(ikm, salt, info, 42)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
            okm.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun duyuru_dogrulanir_imza_metni_ayni() {
        val d = Duyuru.oku(vektor["duyuru"]!!.jsonObject)
        assertEquals(s(vektor, "duyuruImzaMetni"), String(duyuruImzaMetni(d), Charsets.UTF_8))
        val anahtar = ProjeAnahtari("test-d1", s(vektor, "duyuruAcik"))
        assertTrue(duyuruDogru(d, listOf(anahtar)))
        assertFalse("başka anahtar kimliği", duyuruDogru(d, listOf(anahtar.copy(id = "baska"))))
        assertFalse("değişen metin", duyuruDogru(d.copy(metin = d.metin + "!"), listOf(anahtar)))
        assertFalse("alıcı anahtarıyla imzalı sayılmaz", duyuruDogru(d, listOf(ProjeAnahtari("test-d1", s(vektor, "aliciAcik")))))
    }

    @Test
    fun cihaz_kayit_metni_ve_nokta_gidis_donus() {
        val pk = s(vektor, "cihazAcik")
        assertEquals("QM-P2P-CIHAZ-1\nkul-1\n$pk", String(cihazKayitMetni("kul-1", pk), Charsets.UTF_8))
        val nokta = B64u.d(pk)
        assertArrayEquals(nokta, P256.nokta(P256.acik(nokta)))
    }
}
