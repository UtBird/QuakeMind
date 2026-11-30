package com.quakemind.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.repository.SessionRepository
import com.quakemind.core.network.real.BackendClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    backend: BackendClient,
) : ViewModel() {

    val state: StateFlow<ProfileUiState> = combine(sessionRepository.session(), backend.sunucu) { userSession, sunucu ->
        ProfileUiState(session = userSession, yerelSunucu = sunucu?.adres)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ProfileUiState(session = sessionRepository.currentSession(), yerelSunucu = backend.sunucu.value?.adres),
    )
}
