package com.quakemind.core.data.ilpaketi

import android.content.Context
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.MapPoint
import com.quakemind.core.model.MapPointType
import com.quakemind.core.model.ZamanBicimi
import com.quakemind.core.network.real.BackendClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
data class IlOzeti(val kod: String, val ad: String, val toplanmaSayisi: Int = 0)

@Serializable
data class PaketYeri(
    val id: String,
    val ad: String? = null,
    val adres: String? = null,
    val tur: String? = null,
    val lat: Double,
    val lon: Double,
)

@Serializable
data class HizmetKapsami(val bolgeler: List<String> = emptyList(), val not: String? = null)

/** `GET /api/il-paketi/{kod}` yanıtı (sunucu: `backend/uclar/il_paketi.py`). */
@Serializable
data class IlPaketi(
    val kod: String,
    val il: String,
    val surum: String,
    val uretildi: Long? = null,
    val toplanma: List<PaketYeri> = emptyList(),
    val hizmetler: List<PaketYeri> = emptyList(),
    val hizmetKapsami: HizmetKapsami = HizmetKapsami(),
    val uyari: String? = null,
    /** Telefona indirildiği an (ms); sunucu göndermez, telefon yazar. */
    val indirildi: Long = 0,
)

/** İnternet yokken yakın yerlerin yedeği (harita deposu bunu bilir, paket ayrıntısını bilmez). */
fun interface YedekYerKaynagi {
    fun yakin(konum: GeoPoint, yaricapKm: Double): List<MapPoint>
}

sealed interface IndirmeSonucu {
    data class Indi(val paket: IlPaketi) : IndirmeSonucu
    data class Guncel(val paket: IlPaketi) : IndirmeSonucu
}

/**
 * İl paketi (A-8, G-22): telefon bağlantı varken ilini indirir; sonra internetsiz de toplanma
 * alanlarını ve yakın hizmetleri gösterir. Paket değişmediyse sunucu 304 döner, yeniden inmez.
 * Paket bir kayıttır: yerin şu an açık ya da güvenli olduğunu söylemez (`uyari`).
 */
@Singleton
class IlPaketiDeposu @Inject constructor(
    @ApplicationContext context: Context,
    private val client: BackendClient,
) : YedekYerKaynagi {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val dizin = File(context.filesDir, "il_paketi").apply { mkdirs() }
    private val illerDosyasi = File(dizin, "_iller.json")
    private val _paketler = MutableStateFlow(oku())
    val paketler: StateFlow<List<IlPaketi>> = _paketler.asStateFlow()

    /** İl listesi: sunucudan; bağlantı yoksa son alınan liste. */
    suspend fun iller(): List<IlOzeti> = withContext(Dispatchers.IO) {
        val seri = ListSerializer(IlOzeti.serializer())
        try {
            val yanit = client.request("GET", "api/il-paketi/iller") as? kotlinx.serialization.json.JsonObject
            val liste = json.decodeFromJsonElement(seri, yanit?.get("iller") ?: kotlinx.serialization.json.JsonArray(emptyList()))
            if (liste.isNotEmpty()) illerDosyasi.writeText(json.encodeToString(seri, liste))
            liste
        } catch (e: Exception) {
            runCatching { json.decodeFromString(seri, illerDosyasi.readText()) }.getOrNull() ?: throw e
        }
    }

    /** İndirir ya da günceller. Elde aynı sürüm varsa sunucu 304 der, dosya değişmez. */
    suspend fun indir(kod: String): IndirmeSonucu = withContext(Dispatchers.IO) {
        require(kod.matches(Regex("[a-z0-9_-]{1,40}"))) { "Geçersiz il kodu." }
        val eldeki = _paketler.value.firstOrNull { it.kod == kod }
        val etag = eldeki?.let { "\"${it.surum}\"" }
        val sonuc = client.conditionalGet("api/il-paketi/$kod", etag)
        if (sonuc == null && eldeki != null) return@withContext IndirmeSonucu.Guncel(eldeki)
        val govde = sonuc?.first ?: throw IllegalStateException("Sunucu paket göndermedi.")
        val paket = json.decodeFromJsonElement(IlPaketi.serializer(), govde).copy(indirildi = System.currentTimeMillis())
        File(dizin, "$kod.json").writeText(json.encodeToString(IlPaketi.serializer(), paket))
        _paketler.value = oku()
        IndirmeSonucu.Indi(paket)
    }

    fun sil(kod: String) {
        File(dizin, "$kod.json").delete()
        _paketler.value = oku()
    }

    override fun yakin(konum: GeoPoint, yaricapKm: Double): List<MapPoint> =
        yakindakiler(_paketler.value, konum, yaricapKm)

    private fun oku(): List<IlPaketi> =
        dizin.listFiles { f -> f.name.endsWith(".json") && !f.name.startsWith("_") }.orEmpty()
            .mapNotNull { runCatching { json.decodeFromString(IlPaketi.serializer(), it.readText()) }.getOrNull() }
            .sortedBy { it.il }
}

/** Paketlerdeki yerlerden yarıçap içindekiler, yakından uzağa; tür başına en çok 10. Saf işlev. */
fun yakindakiler(paketler: List<IlPaketi>, konum: GeoPoint, yaricapKm: Double, turBasina: Int = 10): List<MapPoint> {
    val noktalar = paketler.flatMap { paket ->
        val kaynak = "Telefondaki il paketi (${paket.il}, ${ZamanBicimi.goster(paket.indirildi)} indirildi)"
        paket.toplanma.map { it to (MapPointType.ASSEMBLY_AREA to "AFAD toplanma alanı · $kaynak") } +
            paket.hizmetler.mapNotNull { yer ->
                val tur = when (yer.tur) {
                    "hastane", "saglik" -> MapPointType.HEALTH_FACILITY
                    "eczane" -> MapPointType.PHARMACY
                    "itfaiye" -> MapPointType.FIRE_STATION
                    "polis" -> MapPointType.POLICE_STATION
                    else -> null
                } ?: return@mapNotNull null
                yer to (tur to "OSM kaydı · $kaynak")
            }
    }
    return noktalar
        .map { (yer, bilgi) -> Triple(yer, bilgi, mesafeM(konum, GeoPoint(yer.lat, yer.lon))) }
        .filter { it.third <= yaricapKm * 1000 }
        .distinctBy { it.first.id }
        .groupBy { it.second.first }
        .flatMap { (_, liste) -> liste.sortedBy { it.third }.take(turBasina) }
        .sortedBy { it.third }
        .map { (yer, bilgi, m) ->
            MapPoint(
                id = yer.id,
                title = yer.ad?.takeIf { it.isNotBlank() } ?: "Adı kayıtlı değil",
                type = bilgi.first,
                latitude = yer.lat,
                longitude = yer.lon,
                distanceMeters = m.toInt(),
                address = yer.adres.orEmpty(),
                statusText = bilgi.second,
            )
        }
}

private fun mesafeM(a: GeoPoint, b: GeoPoint): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2).let { it * it } +
        cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).let { it * it }
    return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
}
