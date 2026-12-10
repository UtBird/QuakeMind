package com.quakemind.feature.auth.password

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.repository.SessionRepository
import com.quakemind.core.network.api.AuthService
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

data class PasswordChangeUiState(
    val current: String = "",
    val new: String = "",
    val repeat: String = "",
    val isBusy: Boolean = false,
    val error: String? = null,
    val done: Boolean = false,
    val loggedOut: Boolean = false,
)

/** Kurallar sunucuyla aynı (`backend/uclar/oturum.py` sifre_degistir); sunucu yine denetler. */
internal fun passwordProblem(current: String, new: String, repeat: String): String? = when {
    current.isEmpty() -> "Şu anki (geçici) şifreni yaz."
    new.length < 8 -> "Yeni şifre en az 8 karakter olmalı."
    new == current -> "Yeni şifre eskisiyle aynı olamaz."
    new != repeat -> "Yeni şifre ile tekrarı aynı değil."
    else -> null
}

/** G-03: geçici şifreyle açılan hesap şifresini değiştirmeden hiçbir şey yapamaz (J-157). */
@HiltViewModel
class PasswordChangeViewModel @Inject constructor(
    private val auth: AuthService,
    sessions: SessionRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(PasswordChangeUiState())
    val state = _state.asStateFlow()
    val email: String = sessions.currentSession()?.email.orEmpty()

    fun changeCurrent(value: String) = _state.update { it.copy(current = value, error = null) }
    fun changeNew(value: String) = _state.update { it.copy(new = value, error = null) }
    fun changeRepeat(value: String) = _state.update { it.copy(repeat = value, error = null) }

    fun submit() {
        val s = _state.value
        if (s.isBusy) return
        passwordProblem(s.current, s.new, s.repeat)?.let { problem ->
            _state.update { it.copy(error = problem) }
            return
        }
        _state.update { it.copy(isBusy = true, error = null) }
        viewModelScope.launch {
            try {
                auth.changePassword(s.current, s.new)
                _state.update { PasswordChangeUiState(done = true) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: BackendException) {
                // 400 eski şifre hatalı, 403 ortak örnek hesap (J-183), 422 kural; metin sunucudan.
                _state.update { it.copy(isBusy = false, error = e.userMessage().ifBlank { "Şifre değiştirilemedi." }) }
            } catch (_: IOException) {
                _state.update { it.copy(isBusy = false, error = "Sunucuya ulaşılamadı; bağlantını kontrol edip yeniden dene.") }
            } catch (e: Exception) {
                _state.update { it.copy(isBusy = false, error = e.message ?: "Şifre değiştirilemedi.") }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            try {
                auth.logout()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // sunucuya ulaşılamasa da cihazdaki oturum silindi (BackendClient.closeSession)
            }
            _state.update { it.copy(loggedOut = true) }
        }
    }
}
