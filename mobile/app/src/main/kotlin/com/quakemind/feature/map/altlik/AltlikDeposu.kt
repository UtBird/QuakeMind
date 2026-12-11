package com.quakemind.feature.map.altlik

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.network.real.BackendClient
import com.quakemind.core.network.sunucu.SunucuDeposu
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import de.afarber.openmapview.TileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * İnternetsiz harita zemini (A-10). Yerel (laptop) sunucudayken konumun bölge paketi ve ülke iskeleti
 * bir kez indirilip diskte tutulur; zemin karoları bundan çizilir. Canlı sunucuda internet var
 * sayılır, kütüphanenin OSM karoları kullanılır. Paketler sunucudan bağımsızdır (aynı OSM üretimi).
 */
@Singleton
class AltlikDeposu @Inject constructor(
    @ApplicationContext context: Context,
    private val client: BackendClient,
    private val sunucular: SunucuDeposu,
) {
    private val dizin = File(context.filesDir, "altlik").apply { mkdirs() }
    private val katalogDosyasi = File(dizin, "_katalog.json")
    private val tercih = context.getSharedPreferences("altlik", Context.MODE_PRIVATE)
    private val kilit = Mutex()
    private val yuklu = mutableMapOf<String, AltlikBolgesi>()

    private val _bolgeler = MutableStateFlow<List<AltlikBolgesi>>(emptyList())
    val bolgeler: StateFlow<List<AltlikBolgesi>> = _bolgeler.asStateFlow()

    private val _durum = MutableStateFlow<String?>(null)
    /** Ekranda yazılacak kısa durum ("Zemin indiriliyor…"); sorun yoksa null. */
    val durum: StateFlow<String?> = _durum.asStateFlow()

    /** Konum bilinmiyorsa son bilinen konum kullanılır. */
    suspend fun hazirla(lat: Double?, lon: Double?) {
        if (!sunucular.aktif.value.yerel) return
        if (lat != null && lon != null) {
            tercih.edit().putString("son", "$lat,$lon").apply()
        }
        val (kLat, kLon) = if (lat != null && lon != null) lat to lon
            else tercih.getString("son", null)?.split(",")?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] } ?: (null to null)
        kilit.withLock {
            withContext(Dispatchers.IO) {
                val katalog = katalog()
                val gerekli = if (katalog.isEmpty()) {
                    // Katalog alınamadı (sunucuya ulaşılamıyor): diskte ne varsa, en çok iki paket.
                    dizin.listFiles { f -> f.name.endsWith(".json") && !f.name.startsWith("_") }.orEmpty()
                        .sortedBy { if (it.name == "ulke.json") 0 else 1 }.take(2).map { it.nameWithoutExtension }
                } else gerekenBolgeler(katalog, kLat, kLon).map { it.id }
                for (id in gerekli) {
                    val dosya = File(dizin, "$id.json")
                    if (!dosya.exists()) {
                        _durum.value = "Harita zemini indiriliyor…"
                        runCatching { client.downloadToFile("api/altlik/$id", dosya) }
                            .onFailure { _durum.value = "Harita zemini indirilemedi; zemin boş görünebilir." }
                    }
                }
                val yeni = gerekli.mapNotNull { id ->
                    yuklu[id] ?: File(dizin, "$id.json").takeIf { it.exists() }?.let { f ->
                        runCatching { withContext(Dispatchers.Default) { AltlikOkuyucu.oku(f, id) } }
                            .onFailure { f.delete() } // bozuk dosya: bir dahakine yeniden iner
                            .getOrNull()
                    }
                }
                yuklu.keys.retainAll(gerekli.toSet())
                yeni.forEach { yuklu[it.id] = it }
                _bolgeler.value = yeni
                if (_durum.value == "Harita zemini indiriliyor…") _durum.value = null
                if (yeni.none { it.id != "ulke" } && kLat != null) _durum.value = "Bu konum için harita altlığı üretilmemiş; yalnız ana yollar çizilir."
            }
        }
    }

    private suspend fun katalog(): List<AltlikKatalogBolgesi> {
        val canli = runCatching { client.request("GET", "api/altlik") as? JsonObject }.getOrNull()
        val metin = if (canli != null) canli.toString().also { katalogDosyasi.writeText(it) }
            else katalogDosyasi.takeIf { it.exists() }?.readText() ?: return emptyList()
        return katalogOku(metin)
    }
}

internal fun katalogOku(metin: String): List<AltlikKatalogBolgesi> {
    val o = runCatching { Json.parseToJsonElement(metin) as? JsonObject }.getOrNull() ?: return emptyList()
    return (o["bolgeler"] as? JsonArray).orEmpty().mapNotNull { e ->
        val b = e as? JsonObject ?: return@mapNotNull null
        val id = (b["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
        if (!id.all { it.isLetterOrDigit() }) return@mapNotNull null
        val kutu = (b["kutu"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull() }
        if (kutu?.size != 4) return@mapNotNull null
        AltlikKatalogBolgesi(
            id = id,
            tur = (b["tur"] as? JsonPrimitive)?.content ?: "operasyon",
            kutu = kutu.toDoubleArray(),
            boyutBayt = (b["boyutBayt"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0,
        )
    }
}

/** Haritaların zemini: yerel sunucuda ve paket yüklüyse altlık, değilse null (OSM karoları). */
val LocalAltlikZemini = staticCompositionLocalOf<TileProvider?> { null }

@HiltViewModel
class AltlikViewModel @Inject constructor(private val depo: AltlikDeposu, sunucular: SunucuDeposu) : ViewModel() {
    val bolgeler: StateFlow<List<AltlikBolgesi>> = combine(depo.bolgeler, sunucular.aktif) { b, s -> if (s.yerel) b else emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val durum: StateFlow<String?> = depo.durum

    init {
        // Açılışta diskteki paketler (son konumla); ağ yoksa da çalışır.
        viewModelScope.launch {
            sunucular.aktif.collect { if (it.yerel) runCatching { depo.hazirla(null, null) } }
        }
    }
}
