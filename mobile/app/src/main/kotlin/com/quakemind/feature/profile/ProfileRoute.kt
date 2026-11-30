package com.quakemind.feature.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ProfileRoute(
    onOperations: () -> Unit,
    onYerelSunucu: () -> Unit,
    onBack: () -> Unit,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ProfileScreen(
        state = state,
        onOperations = onOperations,
        onYerelSunucu = onYerelSunucu,
        onBack = onBack,
        darkTheme = darkTheme,
        onDarkThemeChange = onDarkThemeChange,
    )
}
