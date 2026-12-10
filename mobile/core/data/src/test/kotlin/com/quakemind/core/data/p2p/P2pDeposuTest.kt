package com.quakemind.core.data.p2p

import com.quakemind.core.database.dao.P2pDao
import com.quakemind.core.database.entity.P2pDuyuruEntity
import com.quakemind.core.database.entity.P2pZarfEntity
import com.quakemind.core.network.p2p.Imzaci
import com.quakemind.core.network.p2p.P256
import com.quakemind.core.network.p2p.ProjeAnahtari
import com.quakemind.core.network.p2p.B64u
import com.quakemind.core.network.p2p.zarfOlustur
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/** Sakla-ilet kuralları (sözleşme §4) sahte DAO ile; zarflar gerçek imzalı, test anahtarlarıyla. */
class P2pDeposuTest {
    private class SahteDao : P2pDao {
        val zarflar = linkedMapOf<String, P2pZarfEntity>()
        val duyurular = linkedMapOf<String, P2pDuyuruEntity>()
        override suspend fun zarf(mid: String) = zarflar[mid]
        override suspend fun zarfEkle(z: P2pZarfEntity): Long = if (zarflar.putIfAbsent(z.mid, z) == null) 1 else -1
        override suspend fun ttlYukselt(mid: String, json: String, ttl: Int): Int {
            val z = zarflar[mid] ?: return 0
            if (z.ttl >= ttl) return 0
            zarflar[mid] = z.copy(json = json, ttl = ttl); return 1
        }
        override suspend fun kidSayisi(kid: String, esik: Long) = zarflar.values.count { it.kid == kid && !it.kendi && it.ilkGorulme >= esik }
        override suspend fun yayilacaklar(esik: Long, yalnizKendi: Boolean, sinir: Int) = zarflar.values
            .filter { it.durum != "red" && it.ttl > 0 && it.ilkGorulme >= esik && (!yalnizKendi || it.kendi) }
            .sortedWith(compareByDescending<P2pZarfEntity> { it.kendi }.thenByDescending { it.ilkGorulme }).take(sinir)
        override suspend fun midler(sinir: Int) = zarflar.keys.toList().take(sinir)
        override suspend fun teslimEdilecekler(sinir: Int) = zarflar.values.filter { it.durum in setOf("tasiniyor", "tekrar") && !(it.kendi && it.sosYerelId != null) }.take(sinir)
        override suspend fun teslimSonucu(mid: String, durum: String, kayit: String?, zaman: Long): Int {
            val z = zarflar[mid] ?: return 0
            zarflar[mid] = z.copy(durum = durum, sunucuKaydi = kayit ?: z.sunucuKaydi, sonDeneme = zaman); return 1
        }
        override suspend fun iletildi(mid: String): Int { zarflar[mid]?.let { zarflar[mid] = it.copy(iletilen = it.iletilen + 1) }; return 1 }
        override suspend fun sosDogrudanGitti(sosYerelId: String): Int {
            zarflar.values.filter { it.sosYerelId == sosYerelId }.forEach { zarflar[it.mid] = it.copy(durum = "kabul") }; return 1
        }
        override fun kendiZarflari(): Flow<List<P2pZarfEntity>> = flowOf(zarflar.values.filter { it.kendi })
        override fun tasinanSayisi(): Flow<Int> = flowOf(0)
        override suspend fun sosunZarfi(sosYerelId: String) = zarflar.values.firstOrNull { it.sosYerelId == sosYerelId }
        override suspend fun buda(esik: Long): Int { val eski = zarflar.values.filter { it.ilkGorulme < esik }.map { it.mid }; eski.forEach(zarflar::remove); return eski.size }
        override suspend fun duyuruEkle(d: P2pDuyuruEntity): Long = if (duyurular.putIfAbsent(d.did, d) == null) 1 else -1
        override fun duyurular(simdi: Long): Flow<List<P2pDuyuruEntity>> = flowOf(duyurular.values.toList())
        override suspend fun gecerliDuyurular(simdi: Long, sinir: Int) = duyurular.values.filter { it.son > simdi }.take(sinir)
        override suspend fun sonSunucuDuyurusu(): Long? = duyurular.values.filter { it.kaynak == "sunucu" }.maxOfOrNull { it.olusma }
        override suspend fun duyuruBuda(simdi: Long): Int = 0
    }

    private class TestImzaci : Imzaci {
        private val cift = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        override val acikNokta: ByteArray = P256.nokta(cift.public as ECPublicKey)
        override fun imzala(metin: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run { initSign(cift.private); update(metin); sign() }
    }

    private val alici = run {
        val c = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        ProjeAnahtari("test-1", B64u.e(P256.nokta(c.public as ECPublicKey)))
    }
    private var simdi = 1_765_290_000_000L
    private var sira = 0L

    private fun depo(dao: P2pDao, anahtarVar: Boolean = true, imzaci: Imzaci = TestImzaci()) = P2pDeposu(
        dao,
        object : P2pAnahtarKaynagi {
            override fun alici() = if (anahtarVar) alici else null
            override fun duyuruAnahtarlari() = emptyList<ProjeAnahtari>()
        },
        { imzaci }, { ++sira }, { simdi },
    )

    private fun yabanci(imzaci: Imzaci = TestImzaci(), s: Long = 1, ttl: Int = 8) =
        zarfOlustur(imzaci, s, "sos", """{"lat":37.0,"lon":37.3,"oncelik":"yuksek"}""", alici, ilkTtl = ttl, olusma = simdi)

    @Test
    fun dogrulanan_alinir_ikincisi_tekrar_sayilir() = runTest {
        val dao = SahteDao(); val d = depo(dao)
        val z = yabanci()
        assertEquals(AlmaSonucu.Alindi, d.al(z))
        assertEquals(AlmaSonucu.Tekrar, d.al(z.copy(ttl = 3)))
        assertEquals("küçük ttl saklananı ezmez", 8, dao.zarflar[z.mid]!!.ttl)
    }

    @Test
    fun imzasi_bozuk_reddedilir_saklanmaz() = runTest {
        val dao = SahteDao()
        val z = yabanci()
        assertEquals(AlmaSonucu.Red("imza"), depo(dao).al(z.copy(olusma = z.olusma + 1)))
        assertTrue(dao.zarflar.isEmpty())
    }

    @Test
    fun yayarken_ttl_bir_azalir_sifir_yayilmaz() = runTest {
        val dao = SahteDao(); val d = depo(dao)
        val z = yabanci(ttl = 2)
        d.al(z)
        assertEquals(1, d.yayilacaklar(emptySet(), pilDusuk = false).single().ttl)
        d.al(yabanci(s = 2).copy()) // başka zarf
        assertEquals("karşıda olan verilmez", 1, d.yayilacaklar(setOf(z.mid), pilDusuk = false).size)
        dao.zarflar[z.mid] = dao.zarflar[z.mid]!!.copy(ttl = 0)
        assertTrue(d.yayilacaklar(emptySet(), false).none { it.mid == z.mid })
        assertEquals("ttl 0 yine sunucuya teslim edilir", true, d.teslimEdilecekler().any { it.mid == z.mid })
    }

    @Test
    fun ayni_cihazdan_saatte_yirmi_zarf() = runTest {
        val dao = SahteDao(); val d = depo(dao); val im = TestImzaci()
        repeat(20) { assertEquals(AlmaSonucu.Alindi, d.al(yabanci(im, s = it + 1L))) }
        assertEquals(AlmaSonucu.Sinir, d.al(yabanci(im, s = 21)))
        simdi += P2pDeposu.SAAT_MS + 1
        assertEquals(AlmaSonucu.Alindi, d.al(yabanci(im, s = 22)))
    }

    @Test
    fun yirmi_dort_saat_sonra_yayilmaz_pil_dusukse_yalniz_kendi() = runTest {
        val dao = SahteDao(); val d = depo(dao)
        d.al(yabanci())
        val kendi = d.kendiZarfi("sos", """{"lat":37.0,"lon":37.3,"oncelik":"kritik"}""", sosYerelId = "s1")!!
        assertEquals(listOf(kendi.mid), d.yayilacaklar(emptySet(), pilDusuk = true).map { it.mid })
        assertEquals(2, d.yayilacaklar(emptySet(), pilDusuk = false).size)
        simdi += P2pDeposu.YAYMA_SURESI_MS + 1
        assertTrue(d.yayilacaklar(emptySet(), false).isEmpty())
        assertEquals("teslim 24 saatten sonra da sürer; kendi SOS zarfı SOS kuyruğundan gider", 1, d.teslimEdilecekler().size)
        simdi += P2pDeposu.SAKLAMA_MS
        d.buda()
        assertTrue(dao.zarflar.isEmpty())
    }

    @Test
    fun ayni_sos_icin_ikinci_zarf_uretilmez_anahtar_yoksa_null() = runTest {
        val dao = SahteDao(); val d = depo(dao)
        val a = d.kendiZarfi("sos", "{}", sosYerelId = "s1")!!
        val b = d.kendiZarfi("sos", "{}", sosYerelId = "s1")!!
        assertEquals(a.mid, b.mid)
        assertEquals(1, dao.zarflar.size)
        assertNull(depo(SahteDao(), anahtarVar = false).kendiZarfi("sos", "{}", "s2"))
    }

    @Test
    fun teslim_sonucu_kabul_tekrar_red() = runTest {
        val dao = SahteDao(); val d = depo(dao)
        val (a, b, c) = listOf(yabanci(), yabanci(), yabanci())
        listOf(a, b, c).forEach { d.al(it) }
        d.teslimSonucu(a.mid, "kabul", "sos-1")
        d.teslimSonucu(b.mid, "tekrar-dene", null)
        d.teslimSonucu(c.mid, "red", null)
        assertEquals(setOf(b.mid), d.teslimEdilecekler().map { it.mid }.toSet())
        assertTrue("reddedilen yayılmaz", d.yayilacaklar(emptySet(), false).none { it.mid == c.mid })
        assertEquals("sos-1", dao.zarflar[a.mid]!!.sunucuKaydi)
    }

    @Test
    fun sos_yuku_sozlesme_alanlari() {
        val y = sosYuku(37.0662, 37.3826, "kritik", true, 1_765_290_000_000, 12, "  Enkaz  ", 3, listOf("su"))
        assertEquals("""{"lat":37.0662,"lon":37.3826,"konumZamani":1765290000000,"konumDogrulukM":12,"oncelik":"kritik","metin":"Enkaz","kisiSayisi":3,"ihtiyaclar":["su"],"durumSecildi":true}""", y)
    }

    /** Sahte taşıma: iki telefonun oturumu mesajlarını birbirine doğrudan verir. */
    private suspend fun karsilas(a: P2pOturumu, b: P2pOturumu) {
        val kuyrukA = ArrayDeque(listOf(a.acilis())) // a'dan b'ye
        val kuyrukB = ArrayDeque(listOf(b.acilis()))
        var tur = 0
        while ((kuyrukA.isNotEmpty() || kuyrukB.isNotEmpty()) && tur++ < 100) {
            kuyrukA.removeFirstOrNull()?.let { m -> assertTrue(m.size <= P2pOturumu.EN_COK_MESAJ_BAYT); kuyrukB.addAll(b.gelen(m)) }
            kuyrukB.removeFirstOrNull()?.let { m -> assertTrue(m.size <= P2pOturumu.EN_COK_MESAJ_BAYT); kuyrukA.addAll(a.gelen(m)) }
        }
    }

    @Test
    fun uc_telefon_zinciri_sos_merkeze_tasinir_ttl_azalir() = runTest {
        // A (bağlantısız, SOS basar) → B → C (sunucuya ulaşır). Gerçek imzalı zarf, sahte taşıma.
        val daoA = SahteDao(); val daoB = SahteDao(); val daoC = SahteDao()
        val a = depo(daoA); val b = depo(daoB); val c = depo(daoC)
        val sos = a.kendiZarfi("sos", """{"lat":37.0662,"lon":37.3826,"oncelik":"kritik"}""", "s1")!!
        // 60 başka zarf da taşınsın: paketleme 30 KiB sınırını aşmamalı.
        repeat(60) { a.al(yabanci()) }
        val oa = P2pOturumu(a) { false }; val ob = P2pOturumu(b) { false }
        karsilas(oa, ob)
        assertEquals(61, ob.alinan)
        assertEquals(7, daoB.zarflar[sos.mid]!!.ttl)
        assertEquals(1, daoA.zarflar[sos.mid]!!.iletilen)
        karsilas(P2pOturumu(b) { false }, P2pOturumu(c) { false })
        assertEquals(6, daoC.zarflar[sos.mid]!!.ttl)
        assertTrue(c.teslimEdilecekler(100).any { it.mid == sos.mid })
        // Tekrar karşılaşma: yeni şey yok, kimse bir şey almaz.
        val ob2 = P2pOturumu(b) { false }; val oc2 = P2pOturumu(c) { false }
        karsilas(ob2, oc2)
        assertEquals(0, ob2.alinan + oc2.alinan)
        assertTrue(ob2.karsiBitti && oc2.karsiBitti)
    }

    @Test
    fun pil_dusukken_yalniz_kendi_zarfi_verilir() = runTest {
        val daoA = SahteDao(); val a = depo(daoA); val b = depo(SahteDao())
        a.al(yabanci())
        a.kendiZarfi("sos", "{}", "s1")
        val ob = P2pOturumu(b) { false }
        karsilas(P2pOturumu(a) { true }, ob)
        assertEquals(1, ob.alinan)
    }

    @Test
    fun bozuk_mesaj_oturumu_bozmaz() = runTest {
        val o = P2pOturumu(depo(SahteDao())) { false }
        assertTrue(o.gelen("çöp".toByteArray()).isEmpty())
        assertTrue(o.gelen("""{"t":"paket","zarflar":[{"v":1}]}""".toByteArray()).isEmpty())
        assertEquals(0, o.alinan)
    }
}
