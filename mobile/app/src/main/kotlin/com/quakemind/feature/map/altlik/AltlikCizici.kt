package com.quakemind.feature.map.altlik

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import de.afarber.openmapview.Tile
import de.afarber.openmapview.TileProvider
import java.io.ByteArrayOutputStream

/** Zemin renkleri. Koyu tema konsolun harita token'larıyla aynı (`konsol/src/stil`); açık tema ona denk. */
data class AltlikRenkleri(
    val zemin: Int,
    val su: Int,
    val yapi: Int,
    /** Sınıf 0 otoyol … 4 patika. Kırmızı/turuncu/sarı yok: onlar hasar ve aciliyet için (CLAUDE.md §6). */
    val yollar: IntArray,
) {
    companion object {
        val ACIK = AltlikRenkleri(
            zemin = 0xFFECEAE4.toInt(), su = 0xFFAAD3DF.toInt(), yapi = 0xFFD8D3C8.toInt(),
            yollar = intArrayOf(0xFF8C96A8.toInt(), 0xFFA9B1BF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFDCD7CC.toInt()),
        )
        val KOYU = AltlikRenkleri(
            zemin = 0xFF0F131A.toInt(), su = 0xFF123641.toInt(), yapi = 0xFF1A202A.toInt(),
            yollar = intArrayOf(0xFF5C687E.toInt(), 0xFF465165.toInt(), 0xFF343E4E.toInt(), 0xFF28303D.toInt(), 0xFF222934.toInt()),
        )
    }
}

/**
 * Harita kütüphanesine karo veren sağlayıcı (A-10): internetsiz laptop sunucusunda zemin karoları
 * internetten gelemez; bölge paketinden telefonda çizilir. Kütüphane [getTile]'ı arka planda çağırır.
 */
class AltlikCizici(private val bolgeler: List<AltlikBolgesi>, private val renk: AltlikRenkleri) : TileProvider {
    /** Kalem ve yol nesneleri iş parçacığı başına: kütüphane karoları paralel ister. */
    private class Araclar {
        val dolgu = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
        val cizgi = Paint().apply {
            style = Paint.Style.STROKE; isAntiAlias = true
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val yol = Path()
    }
    private val araclar = ThreadLocal.withInitial { Araclar() }

    override fun getTile(x: Int, y: Int, zoom: Int): Tile = try {
        ciz(x, y, zoom)
    } catch (e: Throwable) {
        android.util.Log.w("AltlikCizici", "karo $zoom/$x/$y çizilemedi", e)
        throw e
    }

    private fun ciz(x: Int, y: Int, zoom: Int): Tile {
        val a = araclar.get()!!
        val dolgu = a.dolgu; val cizgi = a.cizgi
        val bmp = Bitmap.createBitmap(Mercator.KARO, Mercator.KARO, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(renk.zemin)
        val kutu = Mercator.karoKutusu(x, y, zoom, payPiksel = 8)
        val ox = x.toDouble() * Mercator.KARO
        val oy = y.toDouble() * Mercator.KARO
        val mp = Mercator.metrePiksel((kutu[1] + kutu[3]) / 2, zoom)
        for (b in bolgeler) {
            if (b.kutu[2] < kutu[0] || b.kutu[0] > kutu[2] || b.kutu[3] < kutu[1] || b.kutu[1] > kutu[3]) continue
            val p = Pencere(b.olcek, kutu, ox, oy, zoom)
            dolgu.color = renk.su; cokgenler(c, b.su, p, a)
            if (Gorunurluk.yapi(zoom)) { dolgu.color = renk.yapi; cokgenler(c, b.yapilar, p, a) }
            if (Gorunurluk.nehir(zoom)) {
                cizgi.color = renk.su; cizgi.strokeWidth = (8.0 / mp).toFloat().coerceIn(1.4f, 10f)
                cizgiler(c, b.nehirler, p, a)
            }
            for ((sinif, k) in b.yollar) {
                if (!Gorunurluk.yol(sinif, zoom)) continue
                cizgi.color = renk.yollar[sinif.coerceIn(0, 4)]
                cizgi.strokeWidth = (Gorunurluk.YOL_GENISLIGI_M[sinif.coerceIn(0, 4)] / mp).toFloat().coerceIn(0.8f, 14f)
                cizgiler(c, k, p, a)
            }
        }
        val out = ByteArrayOutputStream(16 * 1024)
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return Tile(Mercator.KARO, Mercator.KARO, out.toByteArray())
    }

    /** Ölçekli tamsayı → karo pikseli. */
    private class Pencere(val olcek: Int, kutu: DoubleArray, val ox: Double, val oy: Double, val z: Int) {
        val b = (kutu[0] * olcek).toInt(); val g = (kutu[1] * olcek).toInt()
        val d = (kutu[2] * olcek).toInt(); val k = (kutu[3] * olcek).toInt()
        /** Izgara hücresi: 0,01° (ölçek 100 000'de 1 000). */
        val hucre = (olcek / 100).coerceAtLeast(1)
        fun kesisir(kt: IntArray, n: Int) = !(kt[4 * n + 2] < b || kt[4 * n] > d || kt[4 * n + 3] < g || kt[4 * n + 1] > k)
        fun px(x: Int) = (Mercator.dunyaX(x.toDouble() / olcek, z) - ox).toFloat()
        fun py(y: Int) = (Mercator.dunyaY(y.toDouble() / olcek, z) - oy).toFloat()
    }

    private fun cizgiler(c: Canvas, k: KodluKatman, p: Pencere, a: Araclar) {
        for (n in k.adaylar(p.b, p.g, p.d, p.k, p.hucre)) {
            if (!p.kesisir(k.kutu, n)) continue
            yolKur(k, n, p, kapali = false, a.yol)
            c.drawPath(a.yol, a.cizgi)
        }
    }

    private fun cokgenler(c: Canvas, k: KodluKatman, p: Pencere, a: Araclar) {
        for (n in k.adaylar(p.b, p.g, p.d, p.k, p.hucre)) {
            if (!p.kesisir(k.kutu, n)) continue
            yolKur(k, n, p, kapali = true, a.yol)
            c.drawPath(a.yol, a.dolgu)
        }
    }

    private fun yolKur(k: KodluKatman, n: Int, p: Pencere, kapali: Boolean, yol: Path) {
        yol.rewind()
        val bas = k.baslangic[n]
        val son = k.son(n)
        for (i in bas until son) {
            val x = p.px(k.koord[2 * i]); val y = p.py(k.koord[2 * i + 1])
            if (i == bas) yol.moveTo(x, y) else yol.lineTo(x, y)
        }
        if (kapali) yol.close()
    }
}
