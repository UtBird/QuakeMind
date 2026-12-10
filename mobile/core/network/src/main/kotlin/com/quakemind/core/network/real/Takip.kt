package com.quakemind.core.network.real

import com.quakemind.core.model.Bildirim
import com.quakemind.core.model.Gorev
import com.quakemind.core.model.GorevEkip
import com.quakemind.core.model.GorevKonum
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/*
 * Afetzedenin kendi bildirimleri (G-08) ve saha ekibinin görev ekranı (G-07).
 * Sunucu biçimleri: `backend/uclar/gorev_bicim.py`, `uclar/gorev.py` (`/api/ekibim`),
 * `uclar/sozlesme.py` (`/api/sos`, `/api/ekipler/{id}/konum`), `uclar/ihbar.py`.
 */

// ---- sözleşme --------------------------------------------------------------------------

interface TakipService {
    /** Son [gunSayisi] günde gönderilen SOS ve ihbarlar, yeniden eskiye. Afetzede yalnız kendisininkini alır. */
    suspend fun bildirimlerim(gunSayisi: Int = 7): List<Bildirim>
}

data class HedefOzeti(
    val tur: String?,
    val id: String,
    val lat: Double?,
    val lon: Double?,
    val mahalle: String?,
    val oncelik: String?,
    val etiket: String?,
    val durum: String?,
)

/** Ekibin gittiği olayın ekibe gösterilen bilgisi (notu, kişi sayısı, ihtiyaçlar, konum doğruluğu). */
data class OlayAyrintisi(
    val metin: String?,
    val kisiSayisi: Int?,
    val ihtiyaclar: List<String>,
    val konumKaynagi: String?,
    val konumDogrulukM: Int?,
    val etiket: String?,
    val mahalle: String?,
)

data class EkipGorevi(
    val gorev: Gorev,
    val hedef: HedefOzeti?,
    val olay: OlayAyrintisi?,
    /** Ekipten olaya araç rotası, kapanmalardan kaçınarak sunucuda hesaplanır (J-162, J-202); `[lon, lat]`. */
    val rota: List<com.quakemind.core.model.GeoPoint> = emptyList(),
    /** Başka yol olmadığı için rotanın geçtiği bilinen kapanma sayısı. */
    val kapanmadanGecer: Int = 0,
)

data class EkipBilgisi(
    val id: String,
    val ad: String,
    val kurum: String?,
    val kisiSayisi: Int?,
    val durum: String,
    val uyeler: List<String>,
)

data class Ekibim(val ekip: EkipBilgisi?, val gorev: EkipGorevi?, val gecmis: List<EkipGorevi>)

interface EkipService {
    suspend fun ekibim(): Ekibim

    /** `olaySuruyor`: iş bitti ama olay sürüyor; olay kapanmaz, sıraya döner. İptalde not zorunlu. */
    suspend fun gorevDurumu(gorevId: String, durum: String, not: String? = null, olaySuruyor: Boolean = false): EkipGorevi

    suspend fun konumGonder(ekipId: String, lat: Double, lon: Double, dogrulukM: Float?)
}

// ---- yanıt okuyucular (saf; birim testleri TakipTest'te) --------------------------------

private fun JsonElement?.sayi(): Double? = (this as? JsonPrimitive)?.content?.toDoubleOrNull()
private fun JsonElement?.metin(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonElement?.nesne(): JsonObject? = this as? JsonObject
private fun JsonElement?.mantik(): Boolean = (this as? JsonPrimitive)?.content == "true"
private fun JsonObject.liste(ad: String): List<JsonObject> =
    (this[ad] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

fun konumOku(o: JsonObject?): GorevKonum? {
    if (o == null) return null
    val lat = o["lat"].sayi() ?: return null
    val lon = o["lon"].sayi() ?: return null
    return GorevKonum(lat, lon, o["yerAdi"].metin(), o["zaman"].sayi()?.toLong())
}

fun gorevOku(o: JsonObject): Gorev {
    val ekip = o["ekip"].nesne()
    val yol = o["yol"].nesne()
    return Gorev(
        id = o["id"].metin() ?: throw IOException("Görev kimliği eksik."),
        hedefTur = o["hedefTur"].metin().orEmpty(),
        hedefId = o["hedefId"].metin().orEmpty(),
        durum = o["durum"].metin().orEmpty(),
        kisiSayisi = o["kisiSayisi"].sayi()?.toInt() ?: 0,
        atandi = o["atandi"].sayi()?.toLong(),
        yolaCikti = o["yolaCikti"].sayi()?.toLong(),
        vardi = o["vardi"].sayi()?.toLong(),
        bitti = o["bitti"].sayi()?.toLong(),
        ekip = GorevEkip(
            id = ekip?.get("id").metin().orEmpty(),
            ad = ekip?.get("ad").metin(),
            kurum = ekip?.get("kurum").metin(),
            tur = ekip?.get("tur").metin(),
        ),
        cikis = konumOku(o["cikis"].nesne()),
        ekipKonumu = konumOku(o["ekipKonumu"].nesne()),
        kalanM = o["kalanM"].sayi()?.toInt(),
        yolSureDk = yol?.get("sureDk").sayi()?.toInt(),
        yolMesafeM = yol?.get("mesafeM").sayi()?.toInt(),
        not = o["not"].metin(),
    )
}

private val SOS_DURUM_ETIKETI = mapOf("kritik" to "Mahsur kaldım", "yuksek" to "Yaralı var", "orta" to "Yardım gerekli")
private val IHTIYAC_ADI = mapOf(
    "su" to "Su", "gida" to "Gıda", "barinma" to "Barınma", "isinma" to "Isınma",
    "ilac" to "İlaç, ilk yardım", "tuvalet" to "Tuvalet, hijyen",
)

fun sosBildirimi(o: JsonObject): Bildirim {
    val secildi = o["durumSecildi"]
    val baslik = if (secildi is JsonPrimitive && secildi.content == "false") {
        "SOS (durum seçilmedi)"
    } else {
        SOS_DURUM_ETIKETI[o["oncelik"].metin()] ?: "SOS"
    }
    val gorevler = o.liste("gorevler").map(::gorevOku)
    return Bildirim(
        tur = "sos",
        id = o["id"].metin() ?: throw IOException("SOS kimliği eksik."),
        zaman = o["zaman"].sayi()?.toLong() ?: 0L,
        durum = o["durum"].metin().orEmpty(),
        baslik = baslik,
        mahalle = o["mahalle"].metin(),
        lat = o["lat"].sayi(),
        lon = o["lon"].sayi(),
        gorevler = gorevler,
        eskiAtama = gorevler.isEmpty() && o["ekipId"].metin() != null,
        guncellemeSayisi = o["guncellemeSayisi"].sayi()?.toInt() ?: 0,
    )
}

fun ihbarBildirimi(o: JsonObject): Bildirim {
    val tur = o["tur"].metin() ?: "metin"
    val ihtiyaclar = (o["ihtiyaclar"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.metin() }.orEmpty()
    val baslik = when {
        tur == "ihtiyac" && ihtiyaclar.isNotEmpty() -> "İhtiyaç: " + ihtiyaclar.joinToString(", ") { IHTIYAC_ADI[it] ?: it }
        else -> o["bildirilenKategoriAdi"].metin()?.takeIf { it.isNotBlank() }
            ?: o["etiket"].metin()?.takeIf { it.isNotBlank() }
            ?: o["metin"].metin()?.take(60)?.takeIf { it.isNotBlank() }
            ?: if (tur == "fotograf") "Fotoğraf ihbarı" else "İhbar"
    }
    return Bildirim(
        tur = tur,
        id = o["id"].metin() ?: throw IOException("İhbar kimliği eksik."),
        zaman = o["zaman"].sayi()?.toLong() ?: 0L,
        durum = o["durum"].metin().orEmpty(),
        baslik = baslik,
        mahalle = o["mahalle"].metin(),
        lat = o["lat"].sayi(),
        lon = o["lon"].sayi(),
        gorevler = o.liste("gorevler").map(::gorevOku),
    )
}

fun ekipGoreviOku(o: JsonObject): EkipGorevi {
    val h = o["hedef"].nesne()
    val olay = o["olay"].nesne()
    return EkipGorevi(
        rota = (o["rota"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { n ->
            val c = n as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
            val lon = c.getOrNull(0).sayi() ?: return@mapNotNull null
            val lat = c.getOrNull(1).sayi() ?: return@mapNotNull null
            com.quakemind.core.model.GeoPoint(lat, lon)
        }.orEmpty(),
        kapanmadanGecer = o["yol"].nesne()?.get("kapanmadanGecer").sayi()?.toInt() ?: 0,
        gorev = gorevOku(o),
        hedef = h?.let {
            HedefOzeti(
                tur = it["tur"].metin(), id = it["id"].metin().orEmpty(), lat = it["lat"].sayi(), lon = it["lon"].sayi(),
                mahalle = it["mahalle"].metin(), oncelik = it["oncelik"].metin(), etiket = it["etiket"].metin(), durum = it["durum"].metin(),
            )
        },
        olay = olay?.let {
            OlayAyrintisi(
                metin = it["metin"].metin(),
                kisiSayisi = it["kisiSayisi"].sayi()?.toInt(),
                ihtiyaclar = (it["ihtiyaclar"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { x -> x.metin() }.orEmpty(),
                konumKaynagi = it["konumKaynagi"].metin(),
                konumDogrulukM = it["konumDogrulukM"].sayi()?.toInt(),
                etiket = it["etiket"].metin() ?: it["bildirilenKategoriAdi"].metin(),
                mahalle = it["mahalle"].metin(),
            )
        },
    )
}

fun ekibimOku(o: JsonObject): Ekibim {
    val e = o["ekip"].nesne()
    return Ekibim(
        ekip = e?.let {
            EkipBilgisi(
                id = it["id"].metin().orEmpty(),
                ad = it["ad"].metin().orEmpty(),
                kurum = it["kurum"].metin(),
                kisiSayisi = it["kisiSayisi"].sayi()?.toInt(),
                durum = it["durum"].metin().orEmpty(),
                uyeler = it.liste("uyeler").mapNotNull { u -> u["adSoyad"].metin() },
            )
        },
        gorev = o["gorev"].nesne()?.let(::ekipGoreviOku),
        gecmis = o.liste("gecmis").map(::ekipGoreviOku),
    )
}

/** Web'deki gibi (`EkipEkrani.tsx`): 30 sn geçmediyse ve 25 m'den az kıpırdadıysa gönderilmez. */
fun konumGonderilsinMi(onceki: Triple<Double, Double, Long>?, lat: Double, lon: Double, simdi: Long): Boolean {
    if (onceki == null) return true
    val (oLat, oLon, oT) = onceki
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat - oLat)
    val dLon = Math.toRadians(lon - oLon)
    val h = kotlin.math.sin(dLat / 2).let { it * it } +
        kotlin.math.cos(Math.toRadians(oLat)) * kotlin.math.cos(Math.toRadians(lat)) * kotlin.math.sin(dLon / 2).let { it * it }
    val m = 2 * r * kotlin.math.asin(kotlin.math.sqrt(h.coerceIn(0.0, 1.0)))
    return simdi - oT >= 30_000 || m >= 25.0
}

// ---- uygulama ---------------------------------------------------------------------------

@Singleton
class BackendTakipService @Inject constructor(private val client: BackendClient) : TakipService {
    override suspend fun bildirimlerim(gunSayisi: Int): List<Bildirim> {
        val baslangic = (System.currentTimeMillis() - gunSayisi * 86_400_000L).toString()
        val sos = client.request("GET", "api/sos", params = mapOf("baslangic" to baslangic)).obj()
            ?.liste("_items").orEmpty().map(::sosBildirimi)
        val ihbar = client.request("GET", "api/ihbarlar", params = mapOf("baslangic" to baslangic, "sinir" to "200")).obj()
            ?.liste("_items").orEmpty().map(::ihbarBildirimi)
        return (sos + ihbar).sortedByDescending { it.zaman }
    }
}

@Singleton
class BackendEkipService @Inject constructor(private val client: BackendClient) : EkipService {
    override suspend fun ekibim(): Ekibim =
        ekibimOku(client.request("GET", "api/ekibim").obj() ?: throw IOException("Ekip yanıtı boş."))

    override suspend fun gorevDurumu(gorevId: String, durum: String, not: String?, olaySuruyor: Boolean): EkipGorevi {
        require(gorevId.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "Geçersiz görev kimliği." }
        val body = buildJsonObject {
            put("durum", durum)
            not?.trim()?.takeIf { it.isNotEmpty() }?.let { put("not", it) }
            if (olaySuruyor) put("olaySuruyor", true)
        }
        return ekipGoreviOku(client.request("POST", "api/gorevler/$gorevId/durum", body).obj() ?: throw IOException("Görev yanıtı boş."))
    }

    override suspend fun konumGonder(ekipId: String, lat: Double, lon: Double, dogrulukM: Float?) {
        require(ekipId.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "Geçersiz ekip kimliği." }
        client.request("POST", "api/ekipler/$ekipId/konum", buildJsonObject {
            put("lat", lat)
            put("lon", lon)
            dogrulukM?.let { put("dogrulukM", it) }
        })
    }
}
