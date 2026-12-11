package com.quakemind.core.model

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Sunucudan gelen zamanları Türkiye saatiyle gösterir (G-06).
 *
 * Sunucu bildirim, ihbar ve SOS zamanını milisaniye sayısı olarak, deprem
 * kataloğunu UTC metin olarak gönderir. Ekranda ham sayı ya da UTC saat
 * görünmez: bugünse "14:05", dünse "Dün 23:48", bu yıl "12 Ara 09:30",
 * daha eskiyse "12 Ara 2025 09:30".
 */
object ZamanBicimi {
    val TURKIYE: ZoneId = ZoneId.of("Europe/Istanbul")
    private val TR = Locale.forLanguageTag("tr-TR")
    private val SAAT = DateTimeFormatter.ofPattern("HH:mm", TR)
    private val GUN_AY = DateTimeFormatter.ofPattern("d MMM HH:mm", TR)
    private val GUN_AY_YIL = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", TR)

    fun goster(epochMs: Long, simdiMs: Long = System.currentTimeMillis(), bolge: ZoneId = TURKIYE): String {
        val an = Instant.ofEpochMilli(epochMs).atZone(bolge)
        val bugun = Instant.ofEpochMilli(simdiMs).atZone(bolge).toLocalDate()
        val gun = an.toLocalDate()
        return when {
            gun == bugun -> an.format(SAAT)
            gun == bugun.minusDays(1) -> "Dün " + an.format(SAAT)
            gun.year == bugun.year -> an.format(GUN_AY)
            else -> an.format(GUN_AY_YIL)
        }
    }

    /**
     * Metin ya da sayı olarak gelen zamanı epoch ms'ye çevirir; okunamazsa null.
     * Saat dilimi yazmayan metin UTC sayılır (sunucunun deprem kataloğu böyle).
     * 10 haneli sayı saniye, 13 haneli sayı milisaniyedir.
     */
    fun ayristir(deger: String?): Long? {
        val metin = deger?.trim().orEmpty()
        if (metin.isEmpty()) return null
        metin.toDoubleOrNull()?.let { sayi ->
            if (!sayi.isFinite() || sayi <= 0) return null
            return if (sayi < 1e11) (sayi * 1000).toLong() else sayi.toLong()
        }
        val iso = metin.replace(' ', 'T')
        return try {
            OffsetDateTime.parse(iso).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            try {
                LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /** Okunabiliyorsa biçimler, okunamıyorsa metni olduğu gibi bırakır. */
    fun metinden(deger: String?, simdiMs: Long = System.currentTimeMillis()): String =
        ayristir(deger)?.let { goster(it, simdiMs) } ?: deger.orEmpty()
}
