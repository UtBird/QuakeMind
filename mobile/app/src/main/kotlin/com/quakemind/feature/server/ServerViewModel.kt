package com.quakemind.feature.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.network.real.BackendClient
import com.quakemind.core.network.sunucu.QrCozucu
import com.quakemind.core.network.sunucu.QrSonucu
import com.quakemind.core.network.sunucu.SunucuDeposu
import com.quakemind.core.network.sunucu.SunucuProfili
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ServerUiState(
    val active: SunucuProfili? = null,
    val servers: List<SunucuProfili> = emptyList(),
    val scanning: Boolean = false,
    val pasteText: String = "",
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    /** Bağlanılamayan ama eklenen sunucu: kullanıcı yine de seçebilir. */
    val unreachable: SunucuProfili? = null,
    /** Seçilen sunucuda oturum yok: giriş ekranına gidilir. */
    val needsLogin: Boolean = false,
)

private data class Local(
    val scanning: Boolean = false,
    val pasteText: String = "",
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val unreachable: SunucuProfili? = null,
    val needsLogin: Boolean = false,
)

/** Sunucu seçimi (A-1, A-3): QR ile yerel sunucu ekleme, yoklama, seçme, silme. */
@HiltViewModel
class ServerViewModel @Inject constructor(
    private val store: SunucuDeposu,
    private val client: BackendClient,
) : ViewModel() {
    private val local = MutableStateFlow(Local())

    val state: StateFlow<ServerUiState> = combine(store.aktif, store.yereller, local) { active, locals, l ->
        ServerUiState(
            active = active,
            servers = listOf(store.canli) + locals,
            scanning = l.scanning,
            pasteText = l.pasteText,
            busy = l.busy,
            message = l.message,
            error = l.error,
            unreachable = l.unreachable,
            needsLogin = l.needsLogin,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ServerUiState(active = store.aktif.value))

    fun startScan() = local.update { it.copy(scanning = true, error = null, message = null) }
    fun stopScan() = local.update { it.copy(scanning = false) }
    fun changePaste(text: String) = local.update { it.copy(pasteText = text.take(2_000), error = null) }
    fun loginHandled() = local.update { it.copy(needsLogin = false) }

    /** Yerel ağ izni verilmedi (Android 17): laptop sunucusuna bağlanılamaz. */
    fun localNetworkDenied() = local.update {
        it.copy(
            scanning = false, busy = false,
            error = "Yerel ağ izni verilmedi; laptop sunucusuna bağlanmak için gerekli. " +
                "Ayarlar › Uygulamalar › QuakeMind › İzinler › Yakındaki cihazlar'dan açabilirsiniz.",
        )
    }

    /** QR (kameradan ya da yapıştırılan metin) çözülür; geçerliyse eklenir ve yoklanır. */
    fun onQr(text: String) {
        local.update { it.copy(scanning = false) }
        when (val result = QrCozucu.coz(text)) {
            is QrSonucu.Gecersiz -> local.update { it.copy(error = result.neden, message = null) }
            is QrSonucu.Gecerli -> connect(result.profil, fresh = true)
        }
    }

    fun select(server: SunucuProfili) {
        if (!server.yerel) {
            store.sec(server.id)
            afterSwitch("Canlı sunucu seçildi.")
            return
        }
        connect(server, fresh = false)
    }

    /** Bağlanamasa da seç (ör. laptop birazdan açılacak). İstekler o zamana dek başarısız olur. */
    fun selectAnyway() {
        val server = state.value.unreachable ?: return
        store.sec(server.id)
        afterSwitch("${server.ad} seçildi; sunucuya henüz ulaşılamadı.")
    }

    fun remove(server: SunucuProfili) {
        client.clearSession(server)
        store.sil(server.id)
        local.update { it.copy(message = "${server.ad} kaldırıldı.", unreachable = null) }
    }

    private fun connect(server: SunucuProfili, fresh: Boolean) {
        viewModelScope.launch {
            local.update { it.copy(busy = true, error = null, message = null, unreachable = null) }
            if (fresh) store.ekle(server)
            val address = client.probe(server)
            if (address == null) {
                local.update {
                    it.copy(
                        busy = false,
                        unreachable = store.bul(server.id),
                        error = "Sunucunun adreslerinin hiçbirine ulaşılamadı. Telefon laptopun Wi-Fi'ına bağlı mı, " +
                            "laptopta sunucu açık mı? QR'i laptopta yenileyip yeniden okutabilirsiniz.",
                    )
                }
                return@launch
            }
            store.sec(server.id)
            local.update { it.copy(busy = false) }
            afterSwitch("Bağlandı: $address")
        }
    }

    private fun afterSwitch(message: String) {
        local.update { it.copy(message = message, error = null, unreachable = null, needsLogin = !client.isSignedIn) }
    }
}
