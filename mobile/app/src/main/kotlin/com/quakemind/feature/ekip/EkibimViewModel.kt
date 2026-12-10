package com.quakemind.feature.ekip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.network.canli.CanliAkis
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.Ekibim
import com.quakemind.core.network.real.EkipService
import com.quakemind.core.network.real.konumGonderilsinMi
import com.quakemind.core.network.real.userMessage
import com.quakemind.feature.location.DeviceLocationProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class EkibimUiState(
    val data: Ekibim? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** Konum paylaşımı: yalnız ekran açıkken ve görev açıkken (web `EkipEkrani` ile aynı). */
    val sharing: Boolean = false,
    val lastSentAt: Long? = null,
    val lastAccuracyM: Float? = null,
    val locationError: String? = null,
)

/**
 * Saha ekibinin görev ekranı (G-07). Görev listesi yoklanmaz: açılışta, elle ve canlı akışta
 * `gorev` olayı gelince alınır. Konum paylaşımı açıkken cihaz konumu 15 sn'de bir okunur; son
 * gönderimden 30 sn geçmediyse ve 25 m'den az kıpırdadıysa gönderilmez.
 */
@HiltViewModel
class EkibimViewModel @Inject constructor(
    private val service: EkipService,
    private val location: DeviceLocationProvider,
    live: CanliAkis,
) : ViewModel() {
    private val _state = MutableStateFlow(EkibimUiState())
    val state: StateFlow<EkibimUiState> = _state.asStateFlow()
    private var sharingJob: Job? = null
    private var lastSent: Triple<Double, Double, Long>? = null

    init {
        refresh()
        viewModelScope.launch {
            live.olaylar.collect { if (it.tur == "gorev" || it.tur == "yeniden-baglandi") refresh() }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val data = service.ekibim()
                _state.update { it.copy(data = data, loading = false) }
                if (data.gorev == null) stopSharing()
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = hata(e, "Ekip bilgisi alınamadı.")) }
            }
        }
    }

    /** İptalde not zorunlu (sunucu 422 verir); ekran bunu önceden ister. */
    fun advance(durum: String, not: String? = null, olaySuruyor: Boolean = false) {
        val gorev = _state.value.data?.gorev?.gorev ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            try {
                service.gorevDurumu(gorev.id, durum, not, olaySuruyor)
                _state.update { it.copy(busy = false, message = "Kaydedildi.") }
                refresh()
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, message = hata(e, "Adım kaydedilemedi.")) }
                refresh()
            }
        }
    }

    fun setSharing(on: Boolean) {
        if (!on) {
            stopSharing()
            return
        }
        val ekipId = _state.value.data?.ekip?.id ?: return
        if (sharingJob?.isActive == true) return
        _state.update { it.copy(sharing = true, locationError = null) }
        sharingJob = viewModelScope.launch {
            while (isActive) {
                try {
                    val fix = location.currentFix()
                    val now = System.currentTimeMillis()
                    if (konumGonderilsinMi(lastSent, fix.point.latitude, fix.point.longitude, now)) {
                        service.konumGonder(ekipId, fix.point.latitude, fix.point.longitude, fix.accuracyMetres)
                        lastSent = Triple(fix.point.latitude, fix.point.longitude, now)
                        _state.update { it.copy(lastSentAt = now, lastAccuracyM = fix.accuracyMetres, locationError = null) }
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: SecurityException) {
                    _state.update { it.copy(sharing = false, locationError = "Konum izni verilmedi.") }
                    return@launch
                } catch (e: Exception) {
                    _state.update { it.copy(locationError = hata(e, "Konum alınamadı.")) }
                }
                delay(15_000)
            }
        }
    }

    fun locationDenied() {
        stopSharing()
        _state.update { it.copy(locationError = "Konum izni verilmedi.") }
    }

    private fun stopSharing() {
        sharingJob?.cancel()
        sharingJob = null
        lastSent = null
        _state.update { it.copy(sharing = false) }
    }

    private fun hata(e: Exception, varsayilan: String) = when (e) {
        is BackendException -> e.userMessage().ifBlank { varsayilan }
        is java.io.IOException -> "Sunucuya ulaşılamadı."
        else -> e.message ?: varsayilan
    }
}
