package com.quakemind.feature.server

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ServerRoute(onBack: () -> Unit, onNeedsLogin: () -> Unit, viewModel: ServerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.needsLogin) {
        if (state.needsLogin) {
            viewModel.loginHandled()
            onNeedsLogin()
        }
    }
    val actions = remember(viewModel, onBack) {
        ServerActions(
            onBack = onBack,
            onStartScan = viewModel::startScan,
            onStopScan = viewModel::stopScan,
            onQr = viewModel::onQr,
            onPaste = viewModel::changePaste,
            onSelect = viewModel::select,
            onSelectAnyway = viewModel::selectAnyway,
            onRemove = viewModel::remove,
        )
    }
    ServerScreen(state, actions)
}
