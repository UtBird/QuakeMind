package com.quakemind.core.network.real

import com.quakemind.core.model.AlertSeverity
import com.quakemind.core.model.SosIstegi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mobilin gönderdiği/okuduğu alanlar sunucunun sözleşmesiyle aynı mı (G-06, G-09, G-03). */
class SozlesmeTest {
    @Test fun bildirim_onemi_sunucunun_degerleriyle() {
        assertEquals(AlertSeverity.CRITICAL, alertSeverity("acil"))
        assertEquals(AlertSeverity.CRITICAL, alertSeverity("kritik"))
        assertEquals(AlertSeverity.WARNING, alertSeverity("uyari"))
        assertEquals(AlertSeverity.INFO, alertSeverity("bilgi"))
        assertEquals(AlertSeverity.WARNING, alertSeverity("bilinmeyen"))
    }

    @Test fun sos_govdesi_gps() {
        val govde = sosGovdesi(
            SosIstegi(
                lat = 37.0, lon = 36.2, oncelik = "yuksek", durumSecildi = true, konumKaynagi = "gps",
                konumDogrulukM = 12, kisiSayisi = 3, ihtiyaclar = listOf("ilac", "su"), metin = "  ",
            ),
        )
        assertEquals("yuksek", (govde["oncelik"] as JsonPrimitive).content)
        assertEquals("android", (govde["kanal"] as JsonPrimitive).content)
        assertEquals("true", (govde["durumSecildi"] as JsonPrimitive).content)
        assertEquals("12", (govde["konumDogrulukM"] as JsonPrimitive).content)
        assertEquals("3", (govde["kisiSayisi"] as JsonPrimitive).content)
        assertEquals(listOf("ilac", "su"), (govde["ihtiyaclar"] as JsonArray).map { (it as JsonPrimitive).content })
        assertFalse("boş not gönderilmez", "metin" in govde)
        assertFalse("GPS'te mahalle yok", "mahalle" in govde)
    }

    @Test fun sos_govdesi_mahalle_ve_ihtiyacsiz() {
        val govde = sosGovdesi(
            SosIstegi(lat = 37.0, lon = 36.2, oncelik = "kritik", durumSecildi = false, konumKaynagi = "mahalle", mahalle = "Çukurova"),
        )
        assertEquals("mahalle", (govde["konumKaynagi"] as JsonPrimitive).content)
        assertEquals("Çukurova", (govde["mahalle"] as JsonPrimitive).content)
        assertEquals("false", (govde["durumSecildi"] as JsonPrimitive).content)
        assertFalse("ihtiyaclar" in govde)
        assertFalse("konumDogrulukM" in govde)
    }

    @Test fun sifre_degismeli_403_taninir_ve_onek_gosterilmez() {
        val e = BackendException(403, "SIFRE_DEGISMELI: Devam etmeden önce geçici şifreni değiştir.")
        assertTrue(e.passwordChangeRequired)
        assertEquals("Devam etmeden önce geçici şifreni değiştir.", e.userMessage())
        assertFalse(BackendException(403, "Bu islem icin yetkiniz yok.").passwordChangeRequired)
        assertFalse(BackendException(400, "SIFRE_DEGISMELI: x").passwordChangeRequired)
    }
}
