package com.quakemind.feature.p2p

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.p2p.P2pDeposu
import com.quakemind.sync.scheduler.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Uygulama düzeyi: taşımayı açık/kapalı yürütür ve ekranlara durumu verir. */
@HiltViewModel
class YakinViewModel @Inject constructor(
    private val ayar: P2pAyari,
    private val tasima: YakinTasima,
    depo: P2pDeposu,
    zamanlayici: SyncScheduler,
) : ViewModel() {
    val acik: StateFlow<Boolean> = ayar.acik
    val durum: StateFlow<YakinDurum> = tasima.durum
    val karsilasma: StateFlow<Int> = tasima.karsilasma
    val tasinan: StateFlow<Int> = depo.tasinanSayisi().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val duyurular = depo.duyurular().map { liste -> liste.mapNotNull { e -> duyuruOzeti(e.json) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // Açılışta: anahtar, cihaz kaydı, duyurular ve taşınan zarfların teslimi (bağlantı gelince).
        zamanlayici.scheduleP2pSync()
    }

    fun ayarla(acik: Boolean) = ayar.ayarla(acik)

    suspend fun calis() = tasima.calis()
}

data class DuyuruOzeti(val baslik: String, val metin: String, val son: Long)

internal fun duyuruOzeti(json: String): DuyuruOzeti? = runCatching {
    val o = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
    fun s(a: String) = (o[a] as kotlinx.serialization.json.JsonPrimitive).content
    DuyuruOzeti(s("baslik"), s("metin"), s("son").toLong())
}.getOrNull()
