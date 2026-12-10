package com.quakemind.core.network.real

import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.IncidentDraft
import com.quakemind.core.model.IncidentType
import com.quakemind.core.model.Urgency
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** `POST /api/ihbarlar` gövdesi ve hata kararları sunucunun `IhbarIstegi` sözleşmesine uyuyor mu (G-01, G-02, G-12). */
class IhbarSozlesmesiTest {
    private val konum = GeoPoint(37.0662, 37.3826)
    private fun taslak(
        kind: String?,
        type: IncidentType = IncidentType.DEBRIS,
        analysisId: String? = null,
        needs: List<String> = emptyList(),
        source: String = "gps",
        location: GeoPoint? = konum,
        people: Int = 0,
        legacy: Boolean = false,
    ) = IncidentDraft(
        localId = "QM-1", type = type, description = "  Enkaz altında 3 kişi var  ", location = location,
        peopleCount = people, injuredCount = 1, urgency = Urgency.CRITICAL, idempotencyKey = "ihbar-1",
        locationSource = source, locationAccuracyMetres = 8f, legacyPayload = legacy,
        kind = kind, analysisId = analysisId, needs = needs,
    )

    private fun alanlar(d: IncidentDraft) = ihbarGovdesi(d).keys

    @Test fun yazili_ihbar_incelemeyle() {
        val g = ihbarGovdesi(taslak("metin", analysisId = "anl-abc", people = 3))
        assertEquals("metin", g["tur"]!!.jsonPrimitive.content)
        assertEquals("anl-abc", g["analizId"]!!.jsonPrimitive.content)
        assertEquals("Enkaz altında 3 kişi var", g["metin"]!!.jsonPrimitive.content)
        assertEquals("DEBRIS", g["bildirilenKategori"]!!.jsonPrimitive.content)
        assertEquals("3", g["mahsurSayisi"]!!.jsonPrimitive.content)
        assertEquals("8.0", g["konumDogrulukM"]!!.jsonPrimitive.content)
        assertFalse("kisiSayisi" in g)
    }

    @Test fun metindeki_adres_koordinatsiz_gider() {
        val g = ihbarGovdesi(taslak("metin", analysisId = "anl-abc", source = "metin", location = null))
        assertEquals("metin", g["konumKaynagi"]!!.jsonPrimitive.content)
        assertFalse("lat" in g || "lon" in g)
        assertFalse("doğruluk yalnız GPS'te", "konumDogrulukM" in g)
    }

    @Test fun ihtiyac_talebi_coklu_ve_kisi_sayisi() {
        val g = ihbarGovdesi(taslak("ihtiyac", type = IncidentType.OTHER, needs = listOf("su", "isinma", "tuvalet"), people = 4, analysisId = "anl-x"))
        assertEquals("ihtiyac", g["tur"]!!.jsonPrimitive.content)
        assertEquals(listOf("su", "isinma", "tuvalet"), (g["ihtiyaclar"] as JsonArray).map { it.jsonPrimitive.content })
        assertEquals("4", g["kisiSayisi"]!!.jsonPrimitive.content)
        // Sunucu ihtiyaçta inceleme kabul etmez (422); konsol mahsurSayisi'nı okumaz.
        for (yok in listOf("analizId", "mahsurSayisi", "yaraliSayisi", "bildirilenKategori", "bildirilenAciliyet")) {
            assertFalse(yok, yok in g)
        }
    }

    @Test fun fotograf_ihbari_kullanicinin_bildirmedigini_gondermez() {
        val g = ihbarGovdesi(taslak("fotograf", type = IncidentType.BUILDING_DAMAGE, analysisId = "anl-foto"))
        assertEquals("fotograf", g["tur"]!!.jsonPrimitive.content)
        assertEquals("anl-foto", g["analizId"]!!.jsonPrimitive.content)
        assertFalse("bildirilenKategori" in g || "bildirilenAciliyet" in g || "mahsurSayisi" in g)
    }

    @Test fun eski_kuyruk_kaydi_birebir_eski_govde() {
        // G-12 öncesi MEDICAL seçimi ihtiyaç talebi olarak gidiyordu; aynı anahtar için gövde değişmemeli.
        val g = ihbarGovdesi(taslak(kind = null, type = IncidentType.MEDICAL, people = 2, source = "manuel"))
        assertEquals(
            setOf("tur", "metin", "lon", "lat", "konumKaynagi", "ihtiyaclar", "bildirilenKategori", "bildirilenAciliyet", "mahsurSayisi", "yaraliSayisi", "konumDogrulukM"),
            g.keys,
        )
        assertEquals("  Enkaz altında 3 kişi var  ", g["metin"]!!.jsonPrimitive.content)
        assertEquals(listOf(JsonPrimitive("ilac")), (g["ihtiyaclar"] as JsonArray).toList())
        assertEquals(
            setOf("tur", "metin", "lon", "lat", "konumKaynagi", "ihtiyaclar", "kisiSayisi"),
            alanlar(taslak(kind = null, type = IncidentType.WATER, people = 2, legacy = true)),
        )
    }

    @Test fun metin_modelinin_dort_kategorisi_tam_eslesir() {
        assertEquals(IncidentType.DEBRIS, metinKategorisi("Enkaz Bildirimi"))
        assertEquals(IncidentType.MEDICAL, metinKategorisi("Acil Yardım İhtiyacı"))
        assertEquals(IncidentType.ROAD_CLOSURE, metinKategorisi("Yol Kapanma Bilgisi / Lojistik"))
        assertEquals(IncidentType.OTHER, metinKategorisi("Lojistik İhtiyaç Bildirimi"))
        // Kelime araması yok: eski kod "su" geçen her şeyi WATER yapıyordu.
        assertNull(metinKategorisi("su lazım"))
        assertNull(metinKategorisi(null))
    }

    @Test fun aciliyet_kategoriden() {
        assertEquals(Urgency.CRITICAL, metinAciliyeti(5.0))
        assertEquals(Urgency.HIGH, metinAciliyeti(4.0))
        assertEquals(Urgency.MEDIUM, metinAciliyeti(3.0))
        assertEquals(Urgency.LOW, metinAciliyeti(2.0))
        assertNull("Belirsiz kategoride aciliyet uydurulmaz", metinAciliyeti(null))
    }

    @Test fun hata_kararlari() {
        val k = { e: Exception, tur: String?, analiz: Boolean -> ihbarHatasi(e, tur, analiz) }
        assertEquals(IhbarHataKarari.YENIDEN_DENE, k(IOException("ağ"), "metin", true))
        assertEquals(IhbarHataKarari.YENIDEN_DENE, k(BackendException(503, "x"), "metin", true))
        assertEquals(IhbarHataKarari.YENIDEN_DENE, k(BackendException(429, "x"), "ihtiyac", false))
        assertEquals(IhbarHataKarari.INCELEMESIZ_GONDER, k(BackendException(410, "İnceleme sonucu artık yok"), "metin", true))
        assertEquals("fotoğraf incelemesiz gidemez", IhbarHataKarari.KALICI, k(BackendException(410, "İnceleme sonucu artık yok"), "fotograf", true))
        assertEquals(IhbarHataKarari.ZATEN_GONDERILDI, k(BackendException(409, "Bu inceleme için ihbar zaten gönderildi."), "fotograf", true))
        assertEquals(IhbarHataKarari.KALICI, k(BackendException(409, "Bu Idempotency-Key baska bir ihbar icin kullanildi."), "metin", true))
        assertEquals(IhbarHataKarari.KALICI, k(BackendException(409, "Metin incelendikten sonra değişti; yeniden inceletin."), "metin", true))
        assertEquals(IhbarHataKarari.KALICI, k(BackendException(422, "Konum gerekli."), "metin", false))
        assertTrue(IhbarHataKarari.entries.size == 4)
    }
}
