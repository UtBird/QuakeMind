package com.quakemind.feature.ilpaketi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.ilpaketi.IlOzeti
import com.quakemind.core.data.ilpaketi.IlPaketi
import com.quakemind.core.data.ilpaketi.IlPaketiDeposu
import com.quakemind.core.data.ilpaketi.IndirmeSonucu
import com.quakemind.core.data.sos.aramaAnahtariGenel
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class IlPaketiUiState(
    val downloaded: List<IlPaketi> = emptyList(),
    val provinces: List<IlOzeti> = emptyList(),
    val query: String = "",
    val loadingList: Boolean = false,
    val busyCode: String? = null,
    val message: String? = null,
    val error: String? = null,
) {
    val results: List<IlOzeti>
        get() {
            val q = aramaAnahtariGenel(query)
            val have = downloaded.map { it.kod }.toSet()
            return provinces.filter { it.kod !in have && (q.isEmpty() || aramaAnahtariGenel(it.ad).startsWith(q)) }
        }
}

private data class Local(
    val provinces: List<IlOzeti> = emptyList(),
    val query: String = "",
    val loadingList: Boolean = false,
    val busyCode: String? = null,
    val message: String? = null,
    val error: String? = null,
)

@HiltViewModel
class IlPaketiViewModel @Inject constructor(private val store: IlPaketiDeposu) : ViewModel() {
    private val local = MutableStateFlow(Local())

    val state: StateFlow<IlPaketiUiState> = combine(store.paketler, local) { pkgs, l ->
        IlPaketiUiState(pkgs, l.provinces, l.query, l.loadingList, l.busyCode, l.message, l.error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), IlPaketiUiState(downloaded = store.paketler.value))

    init { loadProvinces() }

    fun changeQuery(text: String) = local.update { it.copy(query = text.take(40)) }

    fun loadProvinces() {
        viewModelScope.launch {
            local.update { it.copy(loadingList = true, error = null) }
            try {
                val list = store.iller()
                local.update { it.copy(provinces = list, loadingList = false) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                local.update { it.copy(loadingList = false, error = "İl listesi alınamadı: ${reason(e)}") }
            }
        }
    }

    fun download(code: String) {
        if (local.value.busyCode != null) return
        viewModelScope.launch {
            local.update { it.copy(busyCode = code, error = null, message = null) }
            try {
                val message = when (val r = store.indir(code)) {
                    is IndirmeSonucu.Indi -> "${r.paket.il} indirildi: ${r.paket.toplanma.size} toplanma alanı, ${r.paket.hizmetler.size} hizmet noktası."
                    is IndirmeSonucu.Guncel -> "${r.paket.il} paketi zaten güncel."
                }
                local.update { it.copy(busyCode = null, message = message, query = "") }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                local.update { it.copy(busyCode = null, error = "Paket indirilemedi: ${reason(e)}") }
            }
        }
    }

    fun remove(code: String) {
        store.sil(code)
        local.update { it.copy(message = "Paket silindi.") }
    }

    private fun reason(e: Exception): String = when (e) {
        is BackendException -> e.userMessage()
        is java.io.IOException -> "sunucuya ulaşılamadı"
        else -> e.message ?: "bilinmeyen hata"
    }
}
