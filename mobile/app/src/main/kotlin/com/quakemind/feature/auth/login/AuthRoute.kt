package com.quakemind.feature.auth.login

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.feature.auth.AuthScreen
import com.quakemind.feature.sunucu.YerelSunucuViewModel

@Composable
fun AuthRoute(
    onSuccess: () -> Unit,
    onYerelSunucu: (() -> Unit)? = null,
    viewModel: AuthViewModel = hiltViewModel(),
    sunucuViewModel: YerelSunucuViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sunucu by sunucuViewModel.sunucu.collectAsStateWithLifecycle()
    LaunchedEffect(state.isAuthenticated) {
        if (state.isAuthenticated) onSuccess()
    }
    AuthScreen(
        onLogin = viewModel::login,
        onRegister = viewModel::register,
        onGuest = viewModel::createGuestSession,
        isBusy = state.isBusy,
        error = state.error,
        onClearError = viewModel::clearError,
        yerelSunucu = sunucu?.adres,
        onYerelSunucu = onYerelSunucu,
    )
}
