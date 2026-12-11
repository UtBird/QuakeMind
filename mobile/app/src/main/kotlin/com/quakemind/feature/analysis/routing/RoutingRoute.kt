package com.quakemind.feature.analysis.routing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.feature.location.rememberDeviceLocationRequest
import com.quakemind.feature.routing.RoutingRequestViewModel
import com.quakemind.feature.routing.RoutingScreen

@Composable
fun RoutingRoute(
    onBack: () -> Unit,
    viewModel: RoutingRequestViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val requestLocation = rememberDeviceLocationRequest { granted ->
        if (granted) viewModel.locate() else viewModel.locationDenied()
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked) {
            asked = true
            requestLocation()
        }
    }
    RoutingScreen(
        state = state,
        onBack = onBack,
        onLocate = requestLocation,
        onManualOrigin = viewModel::setManualOrigin,
        onSelectPlace = viewModel::selectPlace,
        onSelectOnMap = viewModel::selectOnMap,
        onRetry = viewModel::requestRoute,
        onStreetRoute = viewModel::requestStreetRoute,
    )
}
