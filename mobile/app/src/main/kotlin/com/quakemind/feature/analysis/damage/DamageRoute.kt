package com.quakemind.feature.analysis.damage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.feature.damage.DamageLiveViewModel
import com.quakemind.feature.damage.DamageScreen
import com.quakemind.feature.location.rememberDeviceLocationRequest

@Composable
fun DamageRoute(onBack: () -> Unit, onReport: () -> Unit, viewModel: DamageLiveViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Fotoğraf ihbarı GPS konumu ister (G-01): izin verilince gönderilir.
    val sendWithLocation = rememberDeviceLocationRequest { granted ->
        if (granted) viewModel.sendReport() else viewModel.locationDenied()
    }
    DamageScreen(
        onBack = onBack,
        onReport = onReport,
        state = state,
        onPhotoSelected = viewModel::selectPhoto,
        onAnalyze = viewModel::analyzePhoto,
        onModel = viewModel::selectModel,
        onNote = viewModel::changeNote,
        onSendReport = sendWithLocation,
    )
}
