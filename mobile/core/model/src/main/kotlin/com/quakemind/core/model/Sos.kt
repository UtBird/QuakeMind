package com.quakemind.core.model

import kotlinx.serialization.Serializable

/**
 * Afetzedenin seçtiği durum → çağrının önceliği (web'deki `etiketler.ts` DURUMLAR ile aynı).
 * Durum seçilmeden basılan SOS "kritik" gider ve `durumSecildi = false` olur; ekip bunun
 * afetzedenin seçimi olmadığını görür (J-50).
 */
enum class SosDurumu(val oncelik: String, val etiket: String, val aciklama: String) {
    MAHSUR("kritik", "Mahsur kaldım", "Enkaz altındayım ya da bulunduğum yerden çıkamıyorum"),
    YARALI("yuksek", "Yaralı var", "Tıbbi yardım gerekiyor"),
    YARDIM("orta", "Yardım gerekli", "Güvendeyim ama su, barınma ya da ısınma gerekiyor"),
}

/** Sunucunun kabul ettiği ihtiyaç türleri (`backend/uclar/sozlesme.py` IHTIYACLAR). */
enum class Ihtiyac(val kod: String, val ad: String) {
    SU("su", "Su"),
    GIDA("gida", "Gıda"),
    BARINMA("barinma", "Barınma"),
    ISINMA("isinma", "Isınma"),
    ILAC("ilac", "İlaç, ilk yardım"),
    TUVALET("tuvalet", "Tuvalet, hijyen"),
    ;

    companion object {
        fun koddan(kod: String): Ihtiyac? = entries.firstOrNull { it.kod == kod }
    }
}

/** Konumun nereden geldiği: GPS ölçümü ya da afetzedenin seçtiği mahallenin merkezi. */
enum class SosKonumKaynagi(val kod: String) { GPS("gps"), MAHALLE("mahalle") }

/**
 * `POST /api/sos` gövdesi. Kuyrukta saklanır ve her denemede aynı gövde gönderilir:
 * sunucu `Idempotency-Key` ile birlikte gövdenin özetini de karşılaştırır (farklıysa 409).
 * Bu yüzden doğruluk metreye yuvarlanmış tam sayıdır.
 */
@Serializable
data class SosIstegi(
    val lat: Double,
    val lon: Double,
    val oncelik: String,
    val durumSecildi: Boolean,
    val konumKaynagi: String,
    val konumDogrulukM: Int? = null,
    val mahalle: String? = null,
    val kisiSayisi: Int? = null,
    val ihtiyaclar: List<String> = emptyList(),
    val metin: String? = null,
)

/** Sunucunun kabul yanıtı. `guncellendi`: açık çağrı güncellendi; `tekrar`: bu anahtar zaten kayıtlıydı. */
data class SosYaniti(
    val id: String,
    val durum: String,
    val guncellendi: Boolean = false,
    val tekrar: Boolean = false,
)

/** Kuyruktaki SOS'un durumu. */
enum class SosKuyrukDurumu {
    /** Henüz sunucuya ulaşmadı; bağlantı gelince gönderilecek. */
    BEKLIYOR,

    /** Şu an gönderiliyor (uygulama kapanırsa yeniden BEKLIYOR olur). */
    GONDERILIYOR,

    /** Sunucu kaydetti. */
    GONDERILDI,

    /** Sunucu kalıcı olarak reddetti (geçersiz alan, anahtar çakışması); yeniden denenmez. */
    REDDEDILDI,

    /** 72 saatte gönderilemedi; artık gönderilmez. */
    SURESI_DOLDU,
}

data class SosKaydi(
    val yerelId: String,
    val anahtar: String,
    val istek: SosIstegi,
    val durum: SosKuyrukDurumu,
    val olusturma: Long,
    val deneme: Int,
    val sunucuId: String? = null,
    val guncellendi: Boolean = false,
    val hata: String? = null,
)

/** Konum alınamazsa seçilen yer (sunucudaki `/api/altlik/yerler`). */
@Serializable
data class SecilebilirYer(
    val ad: String,
    val tur: String,
    val lat: Double,
    val lon: Double,
    val bolgeAd: String,
)
