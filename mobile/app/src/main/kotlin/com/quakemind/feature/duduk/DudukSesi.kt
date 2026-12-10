package com.quakemind.feature.duduk

import kotlin.math.min

/**
 * Düdük sesi (J-202, web'deki J-50 ile aynı): üç kısa ses uluslararası yardım işaretidir,
 * 2,5 sn'de bir tekrarlanır. Ses cihazda üretilir, sunucuya hiçbir şey gitmez.
 *
 * Bir döngünün örnekleri (16 bit, tek kanal): 3150 Hz kare dalga, her ses 0,30 sn
 * (20 ms yükselme, 20 ms sönme), sesler 0,45 sn arayla, döngü 2,5 sn. Web'deki
 * `konsol/src/afetzede/duduk.ts` ile aynı değerler.
 */
object DudukSesi {
    const val FREKANS_HZ = 3150
    const val ORNEKLEME_HZ = 44_100
    const val DONGU_MS = 2_500
    const val SES_MS = 300
    const val ARALIK_MS = 450
    const val SES_SAYISI = 3
    private const val RAMPA_MS = 20
    /** Tam ölçeğin %70'i: kare dalga zaten yüksek; kırpılmadan en yüksek ses. */
    private const val GENLIK = (Short.MAX_VALUE * 0.7).toInt()

    fun dongu(orneklemeHz: Int = ORNEKLEME_HZ): ShortArray {
        val n = orneklemeHz * DONGU_MS / 1000
        val ornekler = ShortArray(n)
        val sesOrnek = orneklemeHz * SES_MS / 1000
        val rampa = orneklemeHz * RAMPA_MS / 1000
        val yariPeriyot = orneklemeHz.toDouble() / FREKANS_HZ / 2
        repeat(SES_SAYISI) { k ->
            val bas = orneklemeHz * (50 + k * ARALIK_MS) / 1000
            for (i in 0 until min(sesOrnek, n - bas)) {
                val zarf = when {
                    i < rampa -> i.toDouble() / rampa
                    i >= sesOrnek - rampa -> (sesOrnek - i).toDouble() / rampa
                    else -> 1.0
                }
                val isaret = if (((i / yariPeriyot).toInt() and 1) == 0) 1 else -1
                ornekler[bas + i] = (isaret * GENLIK * zarf).toInt().toShort()
            }
        }
        return ornekler
    }
}
