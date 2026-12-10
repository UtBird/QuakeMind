package com.quakemind.feature.damage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quakemind.core.data.repository.IncidentRepository
import com.quakemind.core.model.IncidentDraft
import com.quakemind.core.model.IncidentType
import com.quakemind.core.network.api.DamageDetectionService
import com.quakemind.core.network.api.DamageResult
import com.quakemind.core.network.api.IncidentService
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.IhbarHataKarari
import com.quakemind.core.network.real.ihbarHatasi
import com.quakemind.core.network.real.userMessage
import com.quakemind.feature.location.DeviceLocationProvider
import com.quakemind.sync.scheduler.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

data class DamageLiveUiState(
    val imageSelected: Boolean = false,
    /** catlak | bina | ikisi (G-01). */
    val model: String = "ikisi",
    val isAnalyzing: Boolean = false,
    val result: DamageResult? = null,
    val error: String? = null,
    val note: String = "",
    val isSending: Boolean = false,
    /** Sunucudaki ihbar kimliği ya da kuyruktaki yerel kod. */
    val sentId: String? = null,
    val sentQueued: Boolean = false,
    val sendError: String? = null,
)

/**
 * Fotoğraf ön incelemesi ve fotoğraf ihbarı (G-01). İnceleme sunucuda yapılır; sonucun
 * `analizId`'si 30 dakika ihbara bağlanabilir. İhbar önce doğrudan gönderilir (410/409 kullanıcıya
 * hemen söylenebilsin); ağ hatasında kuyruğa girer ve bağlantı gelince gider.
 */
@HiltViewModel
class DamageLiveViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val damageService: DamageDetectionService,
    private val incidentService: IncidentService,
    private val incidentRepository: IncidentRepository,
    private val syncScheduler: SyncScheduler,
    private val deviceLocationProvider: DeviceLocationProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(DamageLiveUiState())
    val state = _state.asStateFlow()
    private var imageUri: Uri? = null

    fun selectPhoto(uri: Uri?) {
        imageUri = uri
        _state.update { DamageLiveUiState(imageSelected = uri != null, model = it.model) }
    }

    fun selectModel(model: String) {
        if (model !in MODELS) return
        // Başka modelle yeniden incelemek gerekir; eski sonuç ihbara bağlanmaz.
        _state.update { if (it.model == model) it else it.copy(model = model, result = null, sendError = null) }
    }

    fun changeNote(text: String) = _state.update { it.copy(note = text.take(1000)) }

    fun analyzePhoto() {
        val selected = imageUri ?: return
        if (_state.value.isAnalyzing) return
        viewModelScope.launch {
            _state.update { it.copy(isAnalyzing = true, result = null, error = null, sendError = null, sentId = null) }
            try {
                val encoded = withContext(Dispatchers.IO) { encodePhoto(selected) }
                val result = damageService.analyze(encoded, _state.value.model)
                _state.update { it.copy(isAnalyzing = false, result = result) }
            } catch (cancel: CancellationException) {
                _state.update { it.copy(isAnalyzing = false) }
                throw cancel
            } catch (e: Exception) {
                _state.update { it.copy(isAnalyzing = false, result = null, error = analysisError(e)) }
            }
        }
    }

    private fun analysisError(e: Exception): String = when {
        e is BackendException -> e.userMessage()
        e is IOException -> "Fotoğraf incelemesi sunucuda yapılır; bağlantı yokken fotoğraf ihbarı açılamaz. " +
            "Yazılı ihbar ya da SOS gönderebilirsin, ikisi de bağlantı gelince gider."
        e is IllegalArgumentException -> e.message ?: "Görsel okunamadı."
        else -> "Fotoğraf analizi tamamlanamadı."
    }

    /** Konum izni verildikten sonra çağrılır. */
    fun sendReport() {
        val current = _state.value
        val analysisId = current.result?.analysisId ?: return
        if (current.isSending || current.sentId != null) return
        viewModelScope.launch {
            _state.update { it.copy(isSending = true, sendError = null) }
            val fix = try {
                deviceLocationProvider.currentFix()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                _state.update { it.copy(isSending = false, sendError = e.message ?: "Cihaz konumu alınamadı; fotoğraf ihbarı GPS konumu ister.") }
                return@launch
            }
            val key = "ihbar-" + UUID.randomUUID()
            val draft = IncidentDraft(
                localId = "QM-${UUID.randomUUID().toString().take(8).uppercase()}",
                type = IncidentType.BUILDING_DAMAGE,
                description = current.note.trim(),
                location = fix.point,
                idempotencyKey = key,
                locationSource = "gps",
                locationAccuracyMetres = fix.accuracyMetres,
                kind = "fotograf",
                analysisId = analysisId,
            )
            try {
                val incident = incidentService.create(draft, key)
                _state.update { it.copy(isSending = false, sentId = incident.id) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                when (ihbarHatasi(e, "fotograf", true)) {
                    IhbarHataKarari.YENIDEN_DENE -> queue(draft)
                    IhbarHataKarari.ZATEN_GONDERILDI ->
                        _state.update { it.copy(isSending = false, sendError = "Bu inceleme zaten ihbar olarak gönderildi; konsolda görünüyor.") }
                    else -> _state.update {
                        val gone = (e as? BackendException)?.statusCode == 410
                        it.copy(
                            isSending = false,
                            result = if (gone) null else it.result,
                            sendError = if (gone) {
                                "İnceleme sonucu artık sunucuda yok (30 dakika geçti ya da sunucu yeniden başladı). Fotoğrafı yeniden inceletip gönder."
                            } else {
                                (e as? BackendException)?.userMessage() ?: "İhbar gönderilemedi."
                            },
                        )
                    }
                }
            }
        }
    }

    fun locationDenied() =
        _state.update { it.copy(sendError = "Konum izni verilmedi; fotoğraf ihbarı GPS konumu ister.") }

    private suspend fun queue(draft: IncidentDraft) {
        try {
            val id = incidentRepository.saveIncident(draft)
            runCatching { syncScheduler.scheduleIncidentSync() }
            _state.update { it.copy(isSending = false, sentId = id, sentQueued = true) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            _state.update { it.copy(isSending = false, sendError = "İhbar kaydedilemedi. Tekrar deneyin.") }
        }
    }

    private fun encodePhoto(uri: Uri): String {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
            true
        } ?: throw IllegalArgumentException("Görsele erişilemiyor.")
        if (bounds.outWidth < 1 || bounds.outHeight < 1) {
            throw IllegalArgumentException("Görsel okunamadı.")
        }
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IllegalArgumentException("Görsel okunamadı.")
        return try {
            ByteArrayOutputStream().use { bytes ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes)) {
                    throw IllegalStateException("Görsel JPEG olarak hazırlanamadı.")
                }
                if (bytes.size() > 5_500_000) throw IllegalArgumentException("Görsel çok büyük.")
                Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
            }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        val MODELS = setOf("catlak", "bina", "ikisi")
    }
}
