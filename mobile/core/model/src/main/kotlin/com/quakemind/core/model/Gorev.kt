package com.quakemind.core.model

/**
 * Sevk görevi (sunucu: `backend/uclar/gorev_bicim.py`, `gorev_cikti`). Afetzede kendi olayına giden
 * ekibin adını, kişi sayısını ve görev açıkken konumunu görür; kimin atadığını ve iç notu görmez.
 * Zamanlar epoch ms.
 */
data class GorevEkip(val id: String, val ad: String?, val kurum: String? = null, val tur: String? = null)

data class GorevKonum(val lat: Double, val lon: Double, val yerAdi: String? = null, val zaman: Long? = null)

data class Gorev(
    val id: String,
    val hedefTur: String,
    val hedefId: String,
    /** atandi | yolda | olay-yerinde | tamamlandi | iptal */
    val durum: String,
    val kisiSayisi: Int,
    val atandi: Long?,
    val yolaCikti: Long? = null,
    val vardi: Long? = null,
    val bitti: Long? = null,
    val ekip: GorevEkip,
    /** Ekibin atandığı andaki konumu: "nereden geliyor". */
    val cikis: GorevKonum? = null,
    /** Yalnız görev açıkken. */
    val ekipKonumu: GorevKonum? = null,
    /** Kuş uçuşu kalan (m), yalnız görev açıkken ve ekip konum bildirmişse. */
    val kalanM: Int? = null,
    /** Araç yolundan tahmini süre (dk); ağ yoksa boş. */
    val yolSureDk: Int? = null,
    val yolMesafeM: Int? = null,
    /** Konsol ve ekip içindir; afetzede yanıtında gelmez. */
    val not: String? = null,
) {
    val acik: Boolean get() = durum in ACIK_GOREV_DURUMLARI
}

val ACIK_GOREV_DURUMLARI = setOf("atandi", "yolda", "olay-yerinde")

private val GOREV_SIRASI = mapOf("atandi" to 0, "yolda" to 1, "olay-yerinde" to 2, "tamamlandi" to 3)

/** Açık görevlerden en ileri olanı (olay yerinde > yolda > atandı). */
fun enIleriGorev(gorevler: List<Gorev>): Gorev? =
    gorevler.filter { it.acik }.maxByOrNull { GOREV_SIRASI[it.durum] ?: -1 }

/** Ekibin sıradaki adımı ve düğmedeki adı (web `SONRAKI_ADIM.ekipEylemi`). */
fun sonrakiAdim(durum: String): Pair<String, String>? = when (durum) {
    "atandi" -> "yolda" to "Yola çıktık"
    "yolda" -> "olay-yerinde" to "Vardık"
    "olay-yerinde" -> "tamamlandi" to "İşimiz bitti"
    else -> null
}

fun gorevDurumAdi(durum: String): String = when (durum) {
    "atandi" -> "Atandı, henüz yola çıkmadı"
    "yolda" -> "Yolda"
    "olay-yerinde" -> "Olay yerinde"
    "tamamlandi" -> "Tamamlandı"
    "iptal" -> "İptal edildi"
    else -> durum
}

/** Afetzedenin gönderdiği bir SOS ya da ihbar. */
data class Bildirim(
    /** "sos" | "metin" | "fotograf" | "ihtiyac" */
    val tur: String,
    val id: String,
    val zaman: Long,
    /** SOS: bekliyor | atandi | kapandi. İhbar: yeni | goruldu | kapandi. */
    val durum: String,
    /** Kısa başlık: SOS'ta durumu ("Mahsur kaldım"), ihbarda etiket ya da metnin başı. */
    val baslik: String,
    val mahalle: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val gorevler: List<Gorev> = emptyList(),
    /** SOS ekipten önce (J-54 öncesi) atanmış: ekip var, ayrıntısı yok. */
    val eskiAtama: Boolean = false,
    /** Açık SOS yeniden basıldıysa kaç kez (sunucu yeni kayıt açmaz, günceller). */
    val guncellemeSayisi: Int = 0,
) {
    val kapali: Boolean get() = durum == "kapandi"
}

enum class DurumTonu { BEKLIYOR, IYI, NOTR }

data class DurumOzeti(val baslik: String, val aciklama: String, val ton: DurumTonu)

/**
 * Afetzedeye gösterilecek durum (web `GelenEkip.afetzedeDurumu` ile aynı kurallar). Saatler
 * [saat] ile biçimlenir; atlanan adımın saati uydurulmaz.
 */
fun afetzedeDurumu(b: Bildirim, saat: (Long) -> String = { ZamanBicimi.goster(it) }): DurumOzeti {
    val liste = b.gorevler
    val acik = liste.filter { it.acik }
    val ileri = enIleriGorev(liste)
    if (b.kapali) {
        val biten = liste.firstOrNull { it.durum == "tamamlandi" }
        return DurumOzeti(
            "Kapandı",
            if (biten != null) "${ekipAdi(biten)} işini bitirdi" + (biten.bitti?.let { " · ${saat(it)}" } ?: "") + "." else "Kayıt kapatıldı.",
            DurumTonu.NOTR,
        )
    }
    if (ileri == null && b.eskiAtama) return DurumOzeti("Ekip görevlendirildi", "Çağrına bir ekip görevlendirildi.", DurumTonu.IYI)
    if (ileri == null) {
        val son = liste.firstOrNull() // sunucu: en yeniden eskiye
        val aciklama = when {
            son?.durum == "iptal" -> "Görevlendirilen ekip gelemedi; koordinasyon başka ekip gönderecek."
            son?.durum == "tamamlandi" -> "${ekipAdi(son)} işini bitirdi ama olay sürüyor; koordinasyon başka ekip gönderecek."
            b.tur == "sos" -> "Kaydın alındı, henüz ekip görevlendirilmedi. Ekip görevlendirilince adı ve nerede olduğu burada görünür."
            b.durum == "goruldu" -> "Koordinasyon ekibi ihbarı gördü."
            else -> "Koordinasyon ekibine ulaştı, henüz incelenmedi."
        }
        val baslik = when {
            b.tur != "sos" && b.durum == "goruldu" -> "Görüldü"
            b.tur != "sos" -> "Alındı"
            else -> "Bekliyor"
        }
        return DurumOzeti(baslik, aciklama, if (b.tur != "sos" && b.durum == "goruldu") DurumTonu.IYI else DurumTonu.BEKLIYOR)
    }
    val baska = if (acik.size > 1) " Toplam ${acik.size} ekip, ${acik.sumOf { it.kisiSayisi }} kişi geliyor." else ""
    return when (ileri.durum) {
        "olay-yerinde" -> DurumOzeti(
            "Ekip geldi",
            "${ekipKisi(ileri)}" + (ileri.vardi?.let { " ${saat(it)}'de" } ?: "") + " olay yerine vardı.$baska",
            DurumTonu.IYI,
        )
        "yolda" -> DurumOzeti(
            "Ekip yolda",
            "${ekipKisi(ileri)}" + (ileri.yolaCikti?.let { " ${saat(it)}'de" } ?: "") + " yola çıktı." +
                (ileri.yolSureDk?.let { " Tahmini varış ~$it dk." } ?: "") + baska,
            DurumTonu.IYI,
        )
        else -> DurumOzeti(
            "Ekip görevlendirildi",
            "${ekipKisi(ileri)}" + (ileri.atandi?.let { " ${saat(it)}'de" } ?: "") + " görevlendirildi; yola çıkınca burada görünür.$baska",
            DurumTonu.IYI,
        )
    }
}

private fun ekipAdi(g: Gorev) = g.ekip.ad?.takeIf { it.isNotBlank() } ?: "Ekip"

private fun ekipKisi(g: Gorev) = "${ekipAdi(g)} (${g.kisiSayisi} kişi)"
