package com.quakemind.feature.sunucu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.network.real.BackendClient
import com.quakemind.core.network.yerel.GecersizQrHatasi
import com.quakemind.core.network.yerel.QrSunucuCozucu
import com.quakemind.core.network.yerel.YerelSunucu
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface BaglantiDurumu {
    data object Bos : BaglantiDurumu
    data object Deneniyor : BaglantiDurumu
    data class Baglandi(val adres: String) : BaglantiDurumu
    data class Hata(val mesaj: String) : BaglantiDurumu
}

@HiltViewModel
class YerelSunucuViewModel @Inject constructor(
    private val backend: BackendClient,
) : ViewModel() {
    /** null = canlı sunucu. */
    val sunucu: StateFlow<YerelSunucu?> = backend.sunucu

    private val _durum = MutableStateFlow<BaglantiDurumu>(BaglantiDurumu.Bos)
    val durum: StateFlow<BaglantiDurumu> = _durum.asStateFlow()

    private var sonOkunan: String? = null

    /** Kameradan ya da yapıştırılan metinden. Aynı QR art arda okununca bir kez denenir. */
    fun qrOkundu(metin: String) {
        if (_durum.value == BaglantiDurumu.Deneniyor) return
        if (metin == sonOkunan && _durum.value is BaglantiDurumu.Baglandi) return
        sonOkunan = metin
        val bilgi = try {
            QrSunucuCozucu.coz(metin)
        } catch (e: GecersizQrHatasi) {
            _durum.value = BaglantiDurumu.Hata(e.message ?: "QR okunamadı.")
            return
        }
        _durum.value = BaglantiDurumu.Deneniyor
        viewModelScope.launch {
            _durum.value = try {
                BaglantiDurumu.Baglandi(backend.yerelSunucuyaBaglan(bilgi).adres)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sonOkunan = null
                BaglantiDurumu.Hata(e.message ?: "Sunucuya bağlanılamadı.")
            }
        }
    }

    fun canliyaDon() {
        backend.canliSunucuyaDon()
        sonOkunan = null
        _durum.value = BaglantiDurumu.Bos
    }
}
