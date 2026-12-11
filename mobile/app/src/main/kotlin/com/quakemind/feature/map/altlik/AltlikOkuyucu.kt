package com.quakemind.feature.map.altlik

import android.util.JsonReader
import android.util.JsonToken
import java.io.File
import java.io.InputStreamReader

/**
 * Altlık paketini akışla okur (JSON ağacı kurmaz: Antep paketinde 172 bin yapı var). Yer ve sokak
 * adları okunmaz; karo kenarında kesilen yazı okunmaz olurdu (bilinen eksik).
 */
object AltlikOkuyucu {
    fun oku(dosya: File, id: String): AltlikBolgesi =
        JsonReader(InputStreamReader(dosya.inputStream().buffered(1 shl 16), Charsets.UTF_8)).use { r ->
            var olcek = 100_000
            var kutu = DoubleArray(4)
            val yollar = mutableListOf<Pair<Int, KodluKatman>>()
            var nehirler = KodluKatman.BOS
            var su = KodluKatman.BOS
            var yapilar = KodluKatman.BOS
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "olcek" -> olcek = r.nextInt()
                    "kutu" -> {
                        val liste = mutableListOf<Double>()
                        r.beginArray(); while (r.hasNext()) liste += r.nextDouble(); r.endArray()
                        if (liste.size == 4) kutu = liste.toDoubleArray()
                    }
                    "yollar" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            var sinif = 3
                            val k = katman(r) { ad -> if (ad == "sinif") { sinif = r.nextInt(); true } else false }
                            yollar += sinif to k
                        }
                        r.endArray()
                    }
                    "nehirler" -> nehirler = katman(r)
                    "su" -> su = katman(r)
                    "yapilar" -> yapilar = katman(r)
                    else -> r.skipValue()
                }
            }
            r.endObject()
            // Çizim sırası: patikadan otoyola (büyük yol üstte kalsın).
            AltlikBolgesi(id, olcek, kutu, yollar.sortedByDescending { it.first }, nehirler, su, yapilar)
        }

    private fun katman(r: JsonReader, ek: (String) -> Boolean = { false }): KodluKatman {
        if (r.peek() == JsonToken.NULL) { r.nextNull(); return KodluKatman.BOS }
        var baslangic = IntArray(0)
        var koord = IntArray(0)
        r.beginObject()
        while (r.hasNext()) {
            val ad = r.nextName()
            when {
                ad == "baslangic" -> baslangic = tamsayilar(r)
                ad == "koord" -> koord = deltaAc(tamsayilar(r))
                ek(ad) -> Unit
                else -> r.skipValue()
            }
        }
        r.endObject()
        return KodluKatman(baslangic, koord)
    }

    private fun tamsayilar(r: JsonReader): IntArray {
        var a = IntArray(1024)
        var n = 0
        r.beginArray()
        while (r.hasNext()) {
            if (n == a.size) a = a.copyOf(a.size * 2)
            a[n++] = r.nextInt()
        }
        r.endArray()
        return a.copyOf(n)
    }
}
