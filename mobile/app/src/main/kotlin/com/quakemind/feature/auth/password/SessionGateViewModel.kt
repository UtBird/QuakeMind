package com.quakemind.feature.auth.password

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.repository.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Oturumdaki hesabın şifresi değişmeli mi. Profil yanıtındaki `sifreDegismeli` ya da herhangi bir
 * istekte gelen 403 `SIFRE_DEGISMELI` bunu açar (`BackendClient`); uygulama şifre ekranına gider.
 */
@HiltViewModel
class SessionGateViewModel @Inject constructor(private val sessions: SessionRepository) : ViewModel() {
    /**
     * Seçili sunucuda kayıtlı oturum var mı (J-201). Açılışta giriş ekranı yerine ana ekrana
     * geçilir; jetonun geçerliliğine ilk istek ve yenileme karar verir. Yenileme 401 alırsa
     * istemci oturumu siler, bu akış false olur ve uygulama giriş ekranına döner.
     */
    val signedIn: StateFlow<Boolean> = sessions.session()
        .map { it.userId.isNotBlank() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, sessions.currentSession()?.userId.orEmpty().isNotBlank())

    fun signedInNow(): Boolean = sessions.currentSession()?.userId.orEmpty().isNotBlank()

    val mustChangePassword: StateFlow<Boolean> = sessions.session()
        .map { it.mustChangePassword }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, sessions.currentSession()?.mustChangePassword == true)
}
