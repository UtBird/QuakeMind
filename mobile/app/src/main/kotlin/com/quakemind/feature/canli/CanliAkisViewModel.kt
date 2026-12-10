package com.quakemind.feature.canli

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.repository.AlertRepository
import com.quakemind.core.network.canli.AkisDurumu
import com.quakemind.core.network.canli.CanliAkis
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Uygulama düzeyinde canlı akış (G-13). [calis] ön plandayken koşar (App.kt); duyuru gelince
 * duyuru listesi tazelenir. Diğer ekranlar akışı kendileri dinler (Bildirimlerim, Ekibim).
 */
@HiltViewModel
class CanliAkisViewModel @Inject constructor(
    private val akis: CanliAkis,
    alerts: AlertRepository,
) : ViewModel() {
    val durum: StateFlow<AkisDurumu> = akis.durum

    init {
        viewModelScope.launch {
            akis.olaylar.collect { olay ->
                if (olay.tur == "bildirim" || olay.tur == "yeniden-baglandi") alerts.refresh()
            }
        }
    }

    suspend fun calis() = akis.calis()
}
