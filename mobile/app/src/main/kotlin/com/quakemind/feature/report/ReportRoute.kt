package com.quakemind.feature.report

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.feature.location.rememberDeviceLocationRequest

@Composable
fun ReportRoute(
    onBack: () -> Unit,
    onPhoto: (() -> Unit)? = null,
    viewModel: ReportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val requestLocation = rememberDeviceLocationRequest { granted ->
        if (granted) viewModel.locate() else viewModel.locationPermissionDenied()
    }
    LaunchedEffect(Unit) {
        if (state.lastTrackingCode == null && state.locationFix == null && state.locationError == null) {
            requestLocation()
        }
    }
    ReportScreen(
        trackingCode = state.lastTrackingCode,
        isSubmitting = state.isSubmitting,
        submissionError = state.submissionError,
        syncWarning = state.syncWarning,
        locationFix = state.locationFix,
        isLocating = state.isLocating,
        locationError = state.locationError,
        onRequestLocation = requestLocation,
        onSubmit = { desc, type, urg, people, injured, location, fix ->
            viewModel.submitIncident(
                description = desc,
                type = type,
                urgency = urg,
                peopleCount = people,
                injuredCount = injured,
                location = location,
                locationSource = if (fix == null) "manuel" else "gps",
                locationAccuracyMetres = fix?.accuracyMetres,
            )
        },
        onBack = onBack,
        analysis = state.analysis,
        analysisFresh = state.analysisFresh,
        isAnalyzing = state.isAnalyzing,
        analysisError = state.analysisError,
        onAnalyze = viewModel::analyze,
        onDescriptionChange = viewModel::changeText,
        onSubmitTextLocation = { desc, type, urg, people, injured ->
            viewModel.submitIncident(
                description = desc,
                type = type,
                urgency = urg,
                peopleCount = people,
                injuredCount = injured,
                locationSource = "metin",
            )
        },
        onSubmitNeed = { needs, people, note, location, fix ->
            viewModel.submitNeed(
                needs = needs,
                peopleCount = people,
                note = note,
                location = location,
                locationSource = if (fix == null) "manuel" else "gps",
                locationAccuracyMetres = fix?.accuracyMetres,
            )
        },
        onPhoto = onPhoto,
        successNote = state.lastTrackingCode?.let {
            val what = when {
                state.sentKind == "ihtiyac" -> "Talebin cihaza kaydedildi."
                state.sentWithAnalysis -> "İhbar metin incelemesiyle birlikte kaydedildi."
                else -> "İhbar cihaza kaydedildi; metin incelenemedi, incelemesiz gidiyor."
            }
            // Telefon testi (10 Aralık): metin ihbar ulaştıktan sonra da "henüz doğrulanmadı" diyordu.
            val where = when (state.delivery) {
                com.quakemind.core.model.SyncStatus.SYNCED -> "Sunucuya ulaştı; durumunu Bildirimlerim'den izleyebilirsin."
                com.quakemind.core.model.SyncStatus.UPLOADING -> "Sunucuya gönderiliyor…"
                com.quakemind.core.model.SyncStatus.FAILED,
                com.quakemind.core.model.SyncStatus.CONFLICT -> "Henüz gönderilemedi; bağlantı gelince yeniden denenecek."
                else -> "Sunucuya ulaşması bekleniyor; bağlantı yoksa bağlantı gelince gider."
            }
            "$what $where"
        },
    )
}
