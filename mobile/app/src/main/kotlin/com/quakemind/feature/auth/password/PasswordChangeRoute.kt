package com.quakemind.feature.auth.password

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PasswordChangeRoute(
    mandatory: Boolean,
    onDone: () -> Unit,
    onLoggedOut: () -> Unit,
    onBack: () -> Unit,
    viewModel: PasswordChangeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onDone() }
    LaunchedEffect(state.loggedOut) { if (state.loggedOut) onLoggedOut() }
    // Zorunluyken geri tuşu ana ekrana dönmez: sunucu orada her isteğe 403 verir.
    BackHandler(enabled = mandatory) {}
    PasswordChangeScreen(
        state = state,
        mandatory = mandatory,
        email = viewModel.email,
        actions = PasswordChangeActions(
            onCurrent = viewModel::changeCurrent,
            onNew = viewModel::changeNew,
            onRepeat = viewModel::changeRepeat,
            onSubmit = viewModel::submit,
            onLogout = viewModel::logout,
            onBack = onBack,
        ),
    )
}
