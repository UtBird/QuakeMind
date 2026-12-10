package com.quakemind.feature.duduk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DudukSesiTest {
    private val hz = DudukSesi.ORNEKLEME_HZ
    private val ornekler = DudukSesi.dongu()
    private fun ms(ms: Int) = hz * ms / 1000

    @Test
    fun donguWebdekiGibi25Saniye() {
        assertEquals(ms(2_500), ornekler.size)
    }

    @Test
    fun ucSesVarArasiSessiz() {
        // Sesler 50, 500 ve 950 ms'de başlar, 300 ms sürer (web ile aynı).
        for (bas in listOf(50, 500, 950)) {
            val ortasi = ornekler.copyOfRange(ms(bas + 100), ms(bas + 200))
            assertTrue("$bas ms'deki ses duyulmalı", ortasi.any { it > 10_000 })
        }
        for ((a, b) in listOf(370 to 480, 820 to 930, 1_270 to 2_490)) {
            assertTrue("$a–$b ms sessiz olmalı", ornekler.copyOfRange(ms(a), ms(b)).all { it.toInt() == 0 })
        }
    }

    @Test
    fun frekans3150Hz() {
        // Ses ortasında 100 ms'de işaret değişimi sayısı ≈ 2 × 3150 × 0,1 = 630.
        val p = ornekler.copyOfRange(ms(150), ms(250))
        var degisim = 0
        for (i in 1 until p.size) if ((p[i] > 0) != (p[i - 1] > 0)) degisim++
        assertTrue("değişim $degisim", degisim in 600..660)
    }

    @Test
    fun kirpilmaYok() {
        assertTrue(ornekler.all { it in Short.MIN_VALUE + 1..Short.MAX_VALUE })
        assertTrue(ornekler.maxOf { it.toInt() } <= (Short.MAX_VALUE * 0.7).toInt())
    }
}
