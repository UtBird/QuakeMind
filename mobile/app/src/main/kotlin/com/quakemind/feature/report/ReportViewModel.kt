package com.quakemind.feature.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.repository.AiAnalysisRepository
import com.quakemind.core.data.repository.IncidentRepository
import com.quakemind.core.model.NlpAnalysis
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.userMessage
import kotlinx.coroutines.withTimeoutOrNull
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.IncidentDraft
import com.quakemind.core.model.IncidentType
import com.quakemind.core.model.Urgency
import com.quakemind.feature.location.DeviceLocationProvider
import com.quakemind.sync.scheduler.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class ReportViewModel @Inject constructor(
    private val incidentRepository: IncidentRepository,
    private val syncScheduler: SyncScheduler,
    private val deviceLocationProvider: DeviceLocationProvider,
    private val analysisRepository: AiAnalysisRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ReportUiState())
    val state: StateFlow<ReportUiState> = _state.asStateFlow()

    fun locate() {
        if (_state.value.isLocating) return
        viewModelScope.launch {
            _state.update { it.copy(isLocating = true, locationError = null, locationFix = null) }
            try {
                val fix = deviceLocationProvider.currentFix()
                _state.update { it.copy(locationFix = fix) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _state.update { it.copy(locationError = error.message ?: "Cihaz konumu alınamadı.") }
            } finally {
                _state.update { it.copy(isLocating = false) }
            }
        }
    }

    fun changeText(text: String) {
        _state.update { it.copy(currentText = text, analysisError = null) }
    }

    /** Metni sunucudaki modele inceletir (G-02). Kayıt açmaz; sonuç 30 dk ihbara bağlanabilir. */
    fun analyze(text: String) {
        val trimmed = text.trim()
        if (trimmed.length < 5) {
            _state.update { it.copy(analysisError = "İncelemek için en az 5 karakter yazın.") }
            return
        }
        if (_state.value.isAnalyzing) return
        viewModelScope.launch {
            _state.update { it.copy(isAnalyzing = true, analysisError = null, currentText = text) }
            try {
                val result = analysisRepository.analyzeText(trimmed)
                _state.update { it.copy(isAnalyzing = false, analysis = result, analyzedText = trimmed) }
            } catch (cancel: CancellationException) {
                _state.update { it.copy(isAnalyzing = false) }
                throw cancel
            } catch (error: Exception) {
                _state.update { it.copy(isAnalyzing = false, analysisError = analysisFailure(error)) }
            }
        }
    }

    private fun analysisFailure(error: Exception): String = when {
        error is BackendException && error.offlineFeature -> error.userMessage()
        error is BackendException && error.statusCode == 503 ->
            "Metin modeli sunucuda şu an çalışmıyor. İhbarı yine gönderebilirsiniz; incelemesiz gider."
        error is BackendException -> error.userMessage()
        error is java.io.IOException ->
            "Sunucuya ulaşılamadı. İhbarı yine kaydedebilirsiniz; bağlantı gelince incelemesiz gider."
        else -> "Metin incelenemedi."
    }

    /**
     * Gönderimde metin incelenmemişse bir kez inceletilir; olmazsa ihbar incelemesiz gider
     * (bağlantısız ihbar bugünkü gibi kuyruğa girer). Kullanıcı bekletilmez: en çok 12 sn.
     */
    private suspend fun analysisFor(text: String): NlpAnalysis? {
        val current = _state.value
        if (current.analysis?.analysisId != null && current.analyzedText == text) return current.analysis
        val result = withTimeoutOrNull(12_000) { runCatching { analysisRepository.analyzeText(text) }.getOrNull() }
        if (result != null) _state.update { it.copy(analysis = result, analyzedText = text) }
        return result
    }

    fun locationPermissionDenied() {
        _state.update { it.copy(locationFix = null, locationError = "Konum izni verilmedi.") }
    }

    fun submitIncident(
        description: String,
        type: IncidentType = IncidentType.BUILDING_DAMAGE,
        urgency: Urgency = Urgency.HIGH,
        location: GeoPoint? = null,
        peopleCount: Int = 0,
        injuredCount: Int = 0,
        locationSource: String = "manuel",
        locationAccuracyMetres: Float? = null,
    ) {
        if (locationSource == "metin" && !_state.value.analysisFresh) {
            _state.update { it.copy(submissionError = "Metindeki adres için metni yeniden inceletin ya da konumu seçin.") }
            return
        }
        if (description.isBlank()) {
            _state.update { it.copy(submissionError = "Durumu açıklayan bir metin girin.") }
            return
        }
        if (_state.value.isSubmitting || _state.value.lastTrackingCode != null) return
        viewModelScope.launch {
            _state.update { it.copy(isSubmitting = true, submissionError = null) }
            val id = "QM-${UUID.randomUUID().toString().take(8).uppercase()}"
            try {
                val text = description.trim()
                val analysis = analysisFor(text)
                val savedId = incidentRepository.saveIncident(
                    IncidentDraft(
                        localId = id,
                        type = type,
                        description = text,
                        location = if (locationSource == "metin") null else location,
                        peopleCount = peopleCount,
                        injuredCount = injuredCount,
                        urgency = urgency,
                        idempotencyKey = "ihbar-" + UUID.randomUUID(),
                        locationSource = locationSource,
                        locationAccuracyMetres = locationAccuracyMetres,
                        kind = "metin",
                        analysisId = analysis?.analysisId,
                    ),
                )
                _state.update {
                    it.copy(isSubmitting = false, lastTrackingCode = savedId, sentWithAnalysis = analysis?.analysisId != null, sentKind = "metin")
                }
                watchDelivery(savedId)
                try {
                    syncScheduler.scheduleIncidentSync()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    _state.update { it.copy(syncWarning = "İhbar cihazda kayıtlı, otomatik gönderim başlatılamadı. Bağlantıyı kontrol edin.") }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _state.update { it.copy(isSubmitting = false, submissionError = "İhbar kaydedilemedi. Tekrar deneyin.") }
            }
        }
    }

    private var deliveryJob: kotlinx.coroutines.Job? = null

    /** Kuyruk durumunu izler; ekran sunucuya ulaşınca bunu yazar. */
    private fun watchDelivery(localId: String) {
        deliveryJob?.cancel()
        deliveryJob = viewModelScope.launch {
            runCatching {
                incidentRepository.syncStatusOf(localId).collect { status ->
                    _state.update { if (it.lastTrackingCode == localId) it.copy(delivery = status) else it }
                }
            }
        }
    }

    /** İhtiyaç talebi (G-12): birden çok ihtiyaç ve kişi sayısı; inceleme yok. */
    fun submitNeed(
        needs: List<String>,
        peopleCount: Int,
        note: String,
        location: GeoPoint,
        locationSource: String,
        locationAccuracyMetres: Float?,
    ) {
        if (needs.isEmpty()) {
            _state.update { it.copy(submissionError = "En az bir ihtiyaç seçin.") }
            return
        }
        if (_state.value.isSubmitting || _state.value.lastTrackingCode != null) return
        viewModelScope.launch {
            _state.update { it.copy(isSubmitting = true, submissionError = null) }
            try {
                val savedId = incidentRepository.saveIncident(
                    IncidentDraft(
                        localId = "QM-${UUID.randomUUID().toString().take(8).uppercase()}",
                        type = IncidentType.OTHER,
                        description = note.trim(),
                        location = location,
                        peopleCount = peopleCount.coerceIn(1, 500),
                        idempotencyKey = "ihbar-" + UUID.randomUUID(),
                        locationSource = locationSource,
                        locationAccuracyMetres = locationAccuracyMetres,
                        kind = "ihtiyac",
                        needs = needs.distinct(),
                    ),
                )
                _state.update { it.copy(isSubmitting = false, lastTrackingCode = savedId, sentKind = "ihtiyac") }
                watchDelivery(savedId)
                runCatching { syncScheduler.scheduleIncidentSync() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _state.update { it.copy(isSubmitting = false, submissionError = "Talep kaydedilemedi. Tekrar deneyin.") }
            }
        }
    }
}
