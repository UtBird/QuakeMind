package com.quakemind.sync.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.quakemind.core.database.dao.IncidentDao
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.IncidentDraft
import com.quakemind.core.model.IncidentType
import com.quakemind.core.model.SyncStatus
import com.quakemind.core.network.api.IncidentService
import com.quakemind.core.model.Urgency
import com.quakemind.core.network.real.BackendException
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import java.util.UUID
import com.quakemind.core.network.real.IhbarHataKarari
import com.quakemind.core.network.real.ihbarHatasi
import kotlinx.coroutines.CancellationException

@HiltWorker
class IncidentSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val incidentDao: IncidentDao,
    private val incidentService: IncidentService,
    private val activeServer: com.quakemind.core.network.sunucu.AktifSunucu,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Ağ şartsız tek deneme (J-205): yerel sunucuya etkin nokta üzerinden de gider; başarısızsa
        // yeniden denemeyi ağ şartlı iş üstlenir. Aynı anda çalışabildiği için takılı kayıtlara dokunmaz.
        val hemen = inputData.getBoolean(HEMEN, false)
        // 1. Crash recovery: Reset any records stuck in UPLOADING from previous worker kill
        if (!hemen) incidentDao.resetStaleUploading()

        val batchSize = 50

        while (true) {
            // 2. Atomically claim up to 50 pending/failed items and mark as UPLOADING
            // Yalnız seçili sunucunun kayıtları; diğerleri o sunucu seçilince gider (A-4).
            val batch = incidentDao.claimPendingBatchForServer(activeServer.aktifId(), limit = batchSize)
            if (batch.isEmpty()) break

            for ((index, item) in batch.withIndex()) {
                try {
                    val draft = IncidentDraft(
                        localId = item.localId,
                        type = try {
                            IncidentType.valueOf(item.type)
                        } catch (e: Exception) {
                            IncidentType.OTHER
                        },
                        description = item.description,
                        location = run {
                            val lat = item.latitude
                            val lng = item.longitude
                            if (lat != null && lng != null) GeoPoint(lat, lng) else null
                        },
                        idempotencyKey = item.idempotencyKey,
                        urgency = item.urgency?.let(Urgency::valueOf) ?: Urgency.HIGH,
                        peopleCount = item.peopleCount ?: 0,
                        injuredCount = item.injuredCount ?: 0,
                        locationSource = item.locationSource ?: "manuel",
                        locationAccuracyMetres = item.locationAccuracyMetres,
                        legacyPayload = item.urgency == null,
                        kind = item.tur,
                        analysisId = item.analizId,
                        needs = item.ihtiyaclar?.split(',')?.filter { it.isNotBlank() }.orEmpty(),
                    )

                    // 3. Call remote service with unchanging idempotencyKey
                    try {
                        incidentService.create(draft, item.idempotencyKey)
                    } catch (e: BackendException) {
                        when (ihbarHatasi(e, item.tur, item.analizId != null)) {
                            // G-02: inceleme sunucuda yok (30 dk geçti ya da sunucu yeniden başladı).
                            // İhbar kaybolmasın: incelemesiz ve yeni anahtarla hemen yeniden gönderilir.
                            IhbarHataKarari.INCELEMESIZ_GONDER -> {
                                val newKey = "ihbar-" + UUID.randomUUID()
                                incidentDao.dropAnalysis(item.localId, newKey)
                                incidentService.create(draft.copy(analysisId = null, idempotencyKey = newKey), newKey)
                            }
                            // İnceleme başka bir denemede ihbara bağlanmış: ihbar sunucuda var.
                            IhbarHataKarari.ZATEN_GONDERILDI -> Unit
                            else -> throw e
                        }
                    }

                    // 4. Update to SYNCED
                    incidentDao.updateSync(
                        localId = item.localId,
                        status = SyncStatus.SYNCED,
                        retryCount = item.retryCount,
                        updatedAt = System.currentTimeMillis(),
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    val isRecoverable = isRecoverableError(e)
                    val newStatus = if (isRecoverable) SyncStatus.FAILED else SyncStatus.CONFLICT
                    val newRetryCount = item.retryCount + 1

                    incidentDao.updateSync(
                        localId = item.localId,
                        status = newStatus,
                        retryCount = newRetryCount,
                        updatedAt = System.currentTimeMillis(),
                    )

                    if (isRecoverable) {
                        val remaining = batch.drop(index + 1).map { it.localId }
                        if (remaining.isNotEmpty()) {
                            incidentDao.updateStatusBatch(remaining, SyncStatus.PENDING, System.currentTimeMillis())
                        }
                        return if (hemen) Result.success() else Result.retry()
                    }
                }
            }
        }

        return Result.success()
    }

    companion object {
        /** Giriş verisi: ağ şartı aranmadan hemen bir kez dene, yeniden deneme isteme. */
        const val HEMEN = "hemen"
    }

    private fun isRecoverableError(e: Exception): Boolean {
        return when (e) {
            is BackendException -> e.statusCode == 401 || e.statusCode == 408 ||
                e.statusCode == 429 || e.statusCode in 500..599
            is IOException -> true
            else -> false
        }
    }
}
