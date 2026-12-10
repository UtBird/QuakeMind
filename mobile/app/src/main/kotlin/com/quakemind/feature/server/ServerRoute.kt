package com.quakemind.feature.server

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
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
    // Android 17: yerel sunucuya bağlanmadan önce yerel ağ izni. İzin sonucu gelince bekleyen iş sürer.
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<() -> Unit>(1) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val next = pending[0]; pending[0] = null
        if (granted) next?.invoke() else viewModel.localNetworkDenied()
    }
    fun withLocalNetwork(action: () -> Unit) {
        if (yerelAgIzniGerekli(context)) { pending[0] = action; permission.launch(YEREL_AG_IZNI) } else action()
    }
    val actions = remember(viewModel, onBack) {
        ServerActions(
            onBack = onBack,
            onStartScan = viewModel::startScan,
            onStopScan = viewModel::stopScan,
            onQr = { text -> withLocalNetwork { viewModel.onQr(text) } },
            onPaste = viewModel::changePaste,
            onSelect = { server -> if (server.yerel) withLocalNetwork { viewModel.select(server) } else viewModel.select(server) },
            onSelectAnyway = viewModel::selectAnyway,
            onRemove = viewModel::remove,
        )
    }
    ServerScreen(state, actions)
}
