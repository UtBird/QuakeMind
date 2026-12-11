package com.quakemind.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.repository.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    servers: com.quakemind.core.network.sunucu.SunucuDeposu,
    private val auth: com.quakemind.core.network.api.AuthService,
) : ViewModel() {

    /** Oturum kalıcı olduğu için (J-201) çıkış gerekli. Sunucuya ulaşılamasa da cihazdaki oturum silinir. */
    fun logout() {
        viewModelScope.launch { runCatching { auth.logout() } }
    }

    val serverName: StateFlow<String> = servers.aktif.map { it.ad + if (it.yerel) " · " + it.tabanUrl.removePrefix("https://").trimEnd('/') else "" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), servers.aktif.value.ad)

    val state: StateFlow<ProfileUiState> = sessionRepository.session().map { userSession ->
        ProfileUiState(session = userSession)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ProfileUiState(session = sessionRepository.currentSession()),
    )
}
