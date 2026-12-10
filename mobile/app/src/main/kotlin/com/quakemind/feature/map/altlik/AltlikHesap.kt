package com.quakemind.feature.map.altlik

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/*
 * Harita altlığı (A-10): sunucunun `/api/altlik/{bolge}` paketleri (backend/uclar/altlik.py,
 * araclar_altlik_uret.py). Koordinatlar `olcek` (1e5) ile çarpılmış tamsayı, her katmanda bütün dizi
 * boyunca ardışık fark; çiftler [boylam, enlem]. `baslangic` her nesnenin ilk KÖŞE indeksi
 * (web `konsol/src/veri/altlik.ts` aynı biçimi okur). Bu dosya Android'e bağlı olmayan hesapları tutar.
 */

/** Bir katman: [baslangic] köşe indeksleri, [koord] mutlak tamsayı (ölçekli) [boylam, enlem] çiftleri. */
class KodluKatman(val baslangic: IntArray, val koord: IntArray) {
    val adet: Int get() = baslangic.size
    /** Nesne başına sınır kutusu (ölçekli tamsayı): bati, guney, dogu, kuzey. */
    val kutu: IntArray = IntArray(adet * 4).also { k ->
        for (n in 0 until adet) {
            val bas = baslangic[n]
            val son = if (n + 1 < adet) baslangic[n + 1] else koord.size / 2
            var b = Int.MAX_VALUE; var g = Int.MAX_VALUE; var d = Int.MIN_VALUE; var kz = Int.MIN_VALUE
            for (i in bas until son) {
                val x = koord[2 * i]; val y = koord[2 * i + 1]
                if (x < b) b = x; if (x > d) d = x; if (y < g) g = y; if (y > kz) kz = y
            }
            k[4 * n] = b; k[4 * n + 1] = g; k[4 * n + 2] = d; k[4 * n + 3] = kz
        }
    }

    fun son(n: Int): Int = if (n + 1 < adet) baslangic[n + 1] else koord.size / 2

    /** Izgara dizini: hücre → nesneler. Çok hücreye yayılan büyük nesneler ayrı listede, hep denenir. */
    private class Izgara(val hucre: Int, val hucreler: Map<Long, IntArray>, val buyukler: IntArray)

    @Volatile private var izgara: Izgara? = null

    private fun izgara(hucre: Int): Izgara {
        izgara?.takeIf { it.hucre == hucre }?.let { return it }
        val gecici = HashMap<Long, MutableList<Int>>()
        val buyuk = mutableListOf<Int>()
        for (n in 0 until adet) {
            val x0 = Math.floorDiv(kutu[4 * n], hucre); val x1 = Math.floorDiv(kutu[4 * n + 2], hucre)
            val y0 = Math.floorDiv(kutu[4 * n + 1], hucre); val y1 = Math.floorDiv(kutu[4 * n + 3], hucre)
            if ((x1 - x0 + 1).toLong() * (y1 - y0 + 1) > EN_COK_HUCRE) { buyuk += n; continue }
            for (x in x0..x1) for (y in y0..y1) gecici.getOrPut(hucreAnahtari(x, y)) { mutableListOf() } += n
        }
        return Izgara(hucre, gecici.mapValues { it.value.toIntArray() }, buyuk.toIntArray()).also { izgara = it }
    }

    /**
     * Kutuyla (ölçekli tamsayı) kesişebilecek nesneler, artan sırada ve tekrarsız. Kesin denetim
     * çağırandadır. [hucre] ölçekli birimde ızgara kenarı.
     */
    fun adaylar(b: Int, g: Int, d: Int, k: Int, hucre: Int): IntArray {
        val iz = izgara(hucre)
        val liste = ArrayList<Int>()
        for (x in Math.floorDiv(b, hucre)..Math.floorDiv(d, hucre)) {
            for (y in Math.floorDiv(g, hucre)..Math.floorDiv(k, hucre)) {
                iz.hucreler[hucreAnahtari(x, y)]?.forEach { liste += it }
            }
        }
        iz.buyukler.forEach { liste += it }
        return liste.toIntArray().apply { sort() }.distinct().toIntArray()
    }

    companion object {
        val BOS = KodluKatman(IntArray(0), IntArray(0))
        private const val EN_COK_HUCRE = 16
        private fun hucreAnahtari(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
    }
}

/** Ardışık farkı açar (yerinde değil, kopya döner). */
fun deltaAc(fark: IntArray): IntArray {
    val out = IntArray(fark.size)
    var x = 0; var y = 0
    var i = 0
    while (i + 1 < fark.size) {
        x += fark[i]; y += fark[i + 1]
        out[i] = x; out[i + 1] = y
        i += 2
    }
    return out
}

class AltlikBolgesi(
    val id: String,
    val olcek: Int,
    /** bati, guney, dogu, kuzey (derece). */
    val kutu: DoubleArray,
    /** Sınıf 0 otoyol … 4 patika. */
    val yollar: List<Pair<Int, KodluKatman>>,
    val nehirler: KodluKatman,
    val su: KodluKatman,
    val yapilar: KodluKatman,
)

/** Katalogdaki bölge (`GET /api/altlik`). */
data class AltlikKatalogBolgesi(val id: String, val tur: String, val kutu: DoubleArray, val boyutBayt: Long) {
    fun icinde(lat: Double, lon: Double) = lon >= kutu[0] && lat >= kutu[1] && lon <= kutu[2] && lat <= kutu[3]
}

/**
 * Konum için indirilecek paketler: ülke iskeleti (varsa) ve konumu içeren bölge; operasyon bölgesi
 * il altlığından önce gelir (daha ayrıntılı: sokak ve yapı).
 */
fun gerekenBolgeler(katalog: List<AltlikKatalogBolgesi>, lat: Double?, lon: Double?): List<AltlikKatalogBolgesi> {
    val ulke = katalog.filter { it.tur == "ulke" }
    if (lat == null || lon == null) return ulke
    val icinde = katalog.filter { it.tur != "ulke" && it.icinde(lat, lon) }
        .sortedBy { if (it.tur == "operasyon") 0 else 1 }
        .take(1)
    return ulke + icinde
}

/** Yakınlaştırmaya göre ne çizilir (web'de yapılar yalnız yakında çizilir; aynı mantık). */
object Gorunurluk {
    fun yol(sinif: Int, z: Int): Boolean = when (sinif) {
        0, 1 -> true
        2 -> z >= 10
        3 -> z >= 13
        else -> z >= 14
    }
    fun yapi(z: Int) = z >= 15
    fun nehir(z: Int) = z >= 10

    /** Yol genişliği (m), web `YOL_GENISLIGI_M`. */
    val YOL_GENISLIGI_M = floatArrayOf(7f, 5f, 3.4f, 2f, 1.4f)
}

/** Web Mercator, karo başına [KARO] piksel. */
object Mercator {
    const val KARO = 256

    fun dunyaX(lon: Double, z: Int): Double = (lon + 180.0) / 360.0 * (1 shl z) * KARO

    fun dunyaY(lat: Double, z: Int): Double {
        val r = Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878))
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * (1 shl z) * KARO
    }

    fun boylam(dunyaX: Double, z: Int): Double = dunyaX / ((1 shl z) * KARO) * 360.0 - 180.0

    fun enlem(dunyaY: Double, z: Int): Double {
        val n = PI - 2.0 * PI * dunyaY / ((1 shl z) * KARO)
        return Math.toDegrees(atan(sinh(n)))
    }

    /** Pikselin yerdeki karşılığı (m), enleme göre. */
    fun metrePiksel(lat: Double, z: Int): Double = 156_543.033_92 * cos(Math.toRadians(lat)) / (1 shl z)

    /** Karo sınırı (derece): bati, guney, dogu, kuzey; [payPiksel] kadar genişletilmiş. */
    fun karoKutusu(x: Int, y: Int, z: Int, payPiksel: Int = 0): DoubleArray {
        val x0 = (x * KARO - payPiksel).toDouble(); val x1 = ((x + 1) * KARO + payPiksel).toDouble()
        val y0 = (y * KARO - payPiksel).toDouble(); val y1 = ((y + 1) * KARO + payPiksel).toDouble()
        return doubleArrayOf(boylam(x0, z), enlem(y1, z), boylam(x1, z), enlem(y0, z))
    }
}
