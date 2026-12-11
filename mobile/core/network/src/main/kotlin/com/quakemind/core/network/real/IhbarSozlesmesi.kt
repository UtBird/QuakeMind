package com.quakemind.core.network.real

import com.quakemind.core.model.IncidentDraft
import com.quakemind.core.model.IncidentType
import com.quakemind.core.model.Urgency
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException

/**
 * `POST /api/ihbarlar` sözleşmesi (sunucu: `backend/uclar/ihbar.py`, `IhbarIstegi`).
 * Saf işlevler: gövde, metin modelinin kategori eşlemesi ve hata kararları; birim testleri
 * `SozlesmeTest`'te.
 */

/** Sunucunun ihtiyaç kimlikleri; sıra web'deki formla aynı. */
val IHTIYAC_KIMLIKLERI = listOf("su", "gida", "barinma", "isinma", "ilac", "tuvalet")

/** Eski (G-12 öncesi) kayıtların kategoriden türetilen ihtiyacı. */
private fun eskiIhtiyac(type: IncidentType): String? = when (type) {
    IncidentType.WATER -> "su"
    IncidentType.FOOD -> "gida"
    IncidentType.SHELTER -> "barinma"
    IncidentType.MEDICAL -> "ilac"
    else -> null
}

fun ihbarGovdesi(draft: IncidentDraft): JsonObject {
    if (draft.kind == null) return eskiGovde(draft)
    val tur = draft.kind
    val textLocation = draft.locationSource == "metin"
    return buildJsonObject {
        put("tur", tur)
        draft.description.trim().takeIf { it.isNotEmpty() }?.let { put("metin", it) }
        if (!textLocation) {
            val location = draft.location ?: throw IllegalArgumentException("İhbar konumu seçilmedi.")
            put("lon", location.longitude)
            put("lat", location.latitude)
        }
        put("konumKaynagi", draft.locationSource)
        if (draft.locationSource == "gps") draft.locationAccuracyMetres?.let { put("konumDogrulukM", it) }
        if (tur == "ihtiyac") {
            // İhtiyaç talebinde inceleme ve bildirilen kategori yok; konsol `kisiSayisi`'nı okur (G-12).
            put("ihtiyaclar", JsonArray(draft.needs.map(::JsonPrimitive)))
            if (draft.peopleCount > 0) put("kisiSayisi", draft.peopleCount.coerceAtMost(500))
            return@buildJsonObject
        }
        draft.analysisId?.let { put("analizId", it) }
        // Fotoğraf ihbarında kategori ve aciliyet modelin sonucundan gelir; kullanıcı bildirmedi,
        // uydurulmaz (web de göndermiyor).
        if (tur == "fotograf") return@buildJsonObject
        put("bildirilenKategori", draft.type.name)
        put("bildirilenAciliyet", draft.urgency.name)
        put("mahsurSayisi", draft.peopleCount)
        put("yaraliSayisi", draft.injuredCount)
    }
}

/**
 * G-12 öncesi kuyruğa girmiş kayıtların gövdesi, birebir eskisi gibi. Değişirse sunucu aynı
 * `Idempotency-Key` için farklı gövde görür ve 409 verir; kayıt kaybolur.
 */
private fun eskiGovde(draft: IncidentDraft): JsonObject {
    val location = draft.location ?: throw IllegalArgumentException("İhbar konumu seçilmedi.")
    val needs = eskiIhtiyac(draft.type)
    return buildJsonObject {
        put("tur", if (needs != null) "ihtiyac" else "metin")
        put("metin", draft.description)
        put("lon", location.longitude)
        put("lat", location.latitude)
        put("konumKaynagi", draft.locationSource)
        if (needs != null) {
            put("ihtiyaclar", JsonArray(listOf(JsonPrimitive(needs))))
            if (draft.legacyPayload && draft.peopleCount > 0) put("kisiSayisi", draft.peopleCount)
        }
        if (!draft.legacyPayload) {
            put("bildirilenKategori", draft.type.name)
            put("bildirilenAciliyet", draft.urgency.name)
            put("mahsurSayisi", draft.peopleCount)
            put("yaraliSayisi", draft.injuredCount)
            draft.locationAccuracyMetres?.let { put("konumDogrulukM", it) }
        }
    }
}

/**
 * Metin modelinin dört kategorisi (`backend/metin_analizi/__init__.py`, `ACILIYET`) için tam
 * eşleşme. Kelime araması yok: tanınmayan kategori null döner, form seçimi değişmez.
 */
fun metinKategorisi(kategori: String?): IncidentType? = when (kategori?.trim()) {
    "Enkaz Bildirimi" -> IncidentType.DEBRIS
    "Acil Yardım İhtiyacı" -> IncidentType.MEDICAL
    "Yol Kapanma Bilgisi / Lojistik" -> IncidentType.ROAD_CLOSURE
    "Lojistik İhtiyaç Bildirimi" -> IncidentType.OTHER
    else -> null
}

/** Sunucunun aciliyeti kategoriden türetilir: 5 enkaz, 4 acil yardım, 3 yol, 2 lojistik. */
fun metinAciliyeti(aciliyet: Double?): Urgency? = when {
    aciliyet == null -> null
    aciliyet >= 5 -> Urgency.CRITICAL
    aciliyet >= 4 -> Urgency.HIGH
    aciliyet >= 3 -> Urgency.MEDIUM
    else -> Urgency.LOW
}

enum class IhbarHataKarari {
    /** Ağ, 401, 408, 429, 5xx: aynı anahtarla sonra yeniden dene. */
    YENIDEN_DENE,

    /** 410: inceleme sunucuda yok. Yazılı ihbar incelemesiz ve yeni anahtarla gider. */
    INCELEMESIZ_GONDER,

    /** 409, inceleme zaten bir ihbara bağlanmış: ihbar sunucuda var, tekrar gönderilmez. */
    ZATEN_GONDERILDI,

    /** Diğer her şey (422, 403, 404, anahtar çakışması, fotoğraf incelemesinin süresi): kalıcı. */
    KALICI,
}

fun ihbarHatasi(hata: Exception, tur: String?, analizVar: Boolean): IhbarHataKarari {
    val backend = hata as? BackendException
        ?: return if (hata is IOException) IhbarHataKarari.YENIDEN_DENE else IhbarHataKarari.KALICI
    val kod = backend.statusCode
    return when {
        kod == 401 || kod == 408 || kod == 429 || kod in 500..599 -> IhbarHataKarari.YENIDEN_DENE
        kod == 410 && analizVar && tur == "metin" -> IhbarHataKarari.INCELEMESIZ_GONDER
        // Sunucu metni: "Bu inceleme için ihbar zaten gönderildi." Anahtar çakışması da 409'dur
        // ama "Idempotency-Key" diye başlar; o kalıcı hatadır.
        kod == 409 && analizVar && backend.message.orEmpty().contains("inceleme", ignoreCase = true) &&
            !backend.message.orEmpty().contains("değişti") -> IhbarHataKarari.ZATEN_GONDERILDI
        else -> IhbarHataKarari.KALICI
    }
}
