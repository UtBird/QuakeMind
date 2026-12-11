package com.quakemind.feature.takip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.model.Bildirim
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.TakipService
import com.quakemind.core.network.real.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TakipUiState(
    val items: List<Bildirim> = emptyList(),
    val loading: Boolean = false,
    val loadedAt: Long? = null,
    val error: String? = null,
)

/**
 * Afetzedenin son 7 günde gönderdiği SOS ve ihbarlar (G-08). Yoklama yok: ekran açılınca bir kez,
 * elle "Yenile" ile ve canlı akıştan gelen olayla (G-13) tazelenir.
 */
@HiltViewModel
class TakipViewModel @Inject constructor(
    private val service: TakipService,
    live: com.quakemind.core.network.canli.CanliAkis,
) : ViewModel() {
    private val _state = MutableStateFlow(TakipUiState())
    val state: StateFlow<TakipUiState> = _state.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            live.olaylar.collect { olay -> if (olay.tur in TAZELEYEN) refresh() }
        }
    }

    fun refresh() {
        if (_state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val items = service.bildirimlerim()
                _state.update { it.copy(items = items, loading = false, loadedAt = System.currentTimeMillis()) }
            } catch (cancel: CancellationException) {
                _state.update { it.copy(loading = false) }
                throw cancel
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        error = when (e) {
                            is BackendException -> e.userMessage()
                            is java.io.IOException -> "Sunucuya ulaşılamadı; durumlar güncel olmayabilir."
                            else -> "Bildirimler alınamadı."
                        },
                    )
                }
            }
        }
    }

    private companion object {
        /** Bu olaylar afetzedenin kendi kaydını değiştirebilir (sunucu afetzedeye yalnız kendininkini yollar). */
        val TAZELEYEN = setOf("gorev", "sos-guncellendi", "yeni-sos", "ihbar", "ihbar-guncellendi", "ekip-konumu")
    }
}
