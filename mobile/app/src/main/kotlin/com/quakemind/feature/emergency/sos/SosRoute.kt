package com.quakemind.feature.emergency.sos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.feature.sos.SosActions
import com.quakemind.feature.sos.SosScreen
import com.quakemind.feature.sos.SosViewModel

@Composable
fun SosRoute(onBack: () -> Unit, viewModel: SosViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = remember(viewModel, onBack) {
        SosActions(
            onBack = onBack,
            onRequestLocation = viewModel::requestCurrentLocation,
            onSend = viewModel::sendSos,
            onStatus = viewModel::selectStatus,
            onPeople = viewModel::changePeople,
            onNeed = viewModel::toggleNeed,
            onNote = viewModel::changeNote,
            onLoadPlaces = viewModel::loadPlaces,
            onPlaceQuery = viewModel::changePlaceQuery,
            onSelectPlace = viewModel::selectPlace,
            onRetry = viewModel::retryNow,
            onCancelPending = viewModel::cancelPending,
            nearbyPanel = { com.quakemind.feature.p2p.YakinPaneli() },
        )
    }
    SosScreen(state, actions)
}
