package com.quakemind.feature.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ProfileRoute(
    onOperations: () -> Unit,
    onBack: () -> Unit,
    onChangePassword: () -> Unit = {},
    onServer: () -> Unit = {},
    onProvincePackage: () -> Unit = {},
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val serverName by viewModel.serverName.collectAsStateWithLifecycle()
    ProfileScreen(
        state = state,
        onOperations = onOperations,
        onBack = onBack,
        onChangePassword = onChangePassword,
        onServer = onServer,
        onProvincePackage = onProvincePackage,
        onLogout = viewModel::logout,
        serverName = serverName,
        darkTheme = darkTheme,
        onDarkThemeChange = onDarkThemeChange,
    )
}
