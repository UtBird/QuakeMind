package com.quakemind.feature.auth.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.network.api.AuthService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.quakemind.core.network.real.userMessage
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val isBusy: Boolean = false,
    val isAuthenticated: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authService: AuthService,
) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun login(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _state.update { it.copy(error = "E-posta adresi ve şifre gerekli.") }
            return
        }
        authenticate { authService.login(email.trim(), password) }
    }

    fun register(email: String, fullName: String, password: String) {
        if (email.isBlank() || fullName.isBlank() || password.isBlank()) {
            _state.update { it.copy(error = "Ad soyad, e-posta ve şifre gerekli.") }
            return
        }
        // Sunucu kuralı (`kimlik.kullanici_kaydet`): en az 8 karakter. Göndermeden söyle.
        if (password.length < 8) {
            _state.update { it.copy(error = "Şifre en az 8 karakter olmalı.") }
            return
        }
        authenticate { authService.register(email.trim(), fullName.trim(), password) }
    }

    fun createGuestSession() = authenticate { authService.createGuestSession() }

    fun clearError() {
        _state.update { if (it.error == null) it else it.copy(error = null) }
    }

    private fun authenticate(action: suspend () -> com.quakemind.core.model.UserSession) {
        if (_state.value.isBusy || _state.value.isAuthenticated) return
        _state.update { it.copy(isBusy = true, error = null) }
        viewModelScope.launch {
            try {
                action()
                _state.update { it.copy(isBusy = false, isAuthenticated = true) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: com.quakemind.core.network.real.BackendException) {
                // Telefon testi (10 Aralık): sunucu kısa şifreye 422 ve açıklama dönüyordu, ekranda
                // "internet bağlantınızı kontrol edin" yazıyordu. Sunucu yanıt verdiyse onun sözü gösterilir.
                val message = e.userMessage().takeIf { e.statusCode in 400..499 && it.isNotBlank() }
                    ?: "Oturum açılamadı. Bilgilerinizi ve bağlantınızı kontrol edin."
                _state.update { it.copy(isBusy = false, error = message) }
            } catch (_: Exception) {
                _state.update { it.copy(isBusy = false, error = "Sunucuya ulaşılamadı. Bağlantınızı kontrol edin.") }
            }
        }
    }
}
