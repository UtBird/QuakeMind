package com.quakemind.core.network.canli

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Sunucunun `canli_yayin.sse_bicimle` çıktısı ve `uclar/canli.py` kareleri doğru çözülüyor mu (G-13). */
class SseCozucuTest {
    private fun coz(vararg satirlar: String): List<CanliOlay> {
        val c = SseCozucu()
        return satirlar.mapNotNull { c.satir(it) }
    }

    @Test
    fun yorum_karesi_atlanir() {
        assertEquals(emptyList<CanliOlay>(), coz(": akis acildi", ""))
    }

    @Test
    fun olay_tip_alaniyla_cozulur() {
        val o = coz("event: gorev", """data: {"tip": "gorev", "zaman": 1.5, "hedefTur": "sos", "hedefId": "s1", "durum": "yolda"}""", "")
        assertEquals(1, o.size)
        assertEquals("gorev", o[0].tur)
        assertEquals("yolda", o[0].veri["durum"]!!.jsonPrimitive.content)
    }

    @Test
    fun nabiz_ve_oturum_bitti_tipleri() {
        val o = coz("event: nabiz", """data: {"tip":"nabiz"}""", "", "event: oturum-bitti", """data: {"tip":"oturum-bitti"}""", "")
        assertEquals(listOf("nabiz", "oturum-bitti"), o.map { it.tur })
    }

    @Test
    fun govdesiz_olay_event_adini_kullanir_bos_satir_tek_basina_olay_degil() {
        assertEquals(listOf("kapanma"), coz("event: kapanma", "data: ", "").map { it.tur })
        val c = SseCozucu()
        assertNull(c.satir(""))
    }
}
