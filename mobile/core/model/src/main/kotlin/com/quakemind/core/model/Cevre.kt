package com.quakemind.core.model

/**
 * Afetzedenin çevresindeki tehlike (G-10; sunucu `backend/uclar/afetzede_cevre.py`). Kapalı yollar
 * uydu analizinden, hasar bölgeleri ~250 m karelerde en az 3 bildirimden gelir; SOS sayılmaz.
 * Kaynak ve uyarı metni sunucudan gelir, ekranda olduğu gibi yazılır.
 */
data class KapaliYol(val id: String, val lat: Double, val lon: Double, val cizgi: List<GeoPoint> = emptyList())

data class HasarBolgesi(
    val guney: Double,
    val bati: Double,
    val kuzey: Double,
    val dogu: Double,
    val sayi: Int,
    /** 1: 3–5 bildirim · 2: 6–14 · 3: 15 ve üstü */
    val seviye: Int,
    val uydu: Int = 0,
    val fotograf: Int = 0,
    val metin: Int = 0,
)

data class Cevre(
    val kapaliYollar: List<KapaliYol>,
    val hasarBolgeleri: List<HasarBolgesi>,
    val kaynakKapaliYollar: String,
    val kaynakHasarBolgeleri: String,
    val uyari: String,
)

/** Rotadaki bir adım. [manevra]: basla | duz | hafif-sag | sag | keskin-sag | hafif-sol | sol | keskin-sol */
data class RotaAdimi(val ad: String, val uzunlukM: Int, val manevra: String, val yon: String? = null)

/**
 * Yürüme rotası (G-11). Asıl rota kendi yol ağımızdan (`/api/afetzede/rota`, hasar cezalı); bölgenin
 * yol ağı yoksa kullanıcı isterse dış servisten sokak rotası ([yedek] = true, adım yok, hasarı bilmez).
 */
data class YurumeRotasi(
    val koordinatlar: List<GeoPoint>,
    val uzunlukM: Int,
    val yuruyusDk: Int,
    val adimlar: List<RotaAdimi>,
    val uyari: String,
    val kaynak: String,
    val rotadaKapanma: Int,
    val yedek: Boolean,
)

fun manevraAdi(manevra: String): String = when (manevra) {
    "basla" -> "Başla"
    "duz" -> "Düz devam et"
    "hafif-sag" -> "Hafif sağa"
    "sag" -> "Sağa dön"
    "keskin-sag" -> "Keskin sağa dön"
    "hafif-sol" -> "Hafif sola"
    "sol" -> "Sola dön"
    "keskin-sol" -> "Keskin sola dön"
    else -> manevra
}
