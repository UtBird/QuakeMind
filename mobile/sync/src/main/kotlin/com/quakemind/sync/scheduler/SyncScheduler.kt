package com.quakemind.sync.scheduler

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.quakemind.sync.worker.IncidentSyncWorker
import com.quakemind.sync.worker.SosSyncWorker
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

interface SyncScheduler {
    fun scheduleIncidentSync()

    /** SOS kuyruğu (A-6). Varsayılan boş: testlerdeki sahte zamanlayıcılar değişmesin. */
    fun scheduleSosSync() {}

    /** P2P teslimi ve duyurular (A-P5, A-P8). */
    fun scheduleP2pSync() {}
}

@Singleton
class WorkManagerSyncScheduler @Inject constructor(
    private val workManager: WorkManager,
) : SyncScheduler {
    override fun scheduleIncidentSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<IncidentSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
            .build()
        workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        // J-205: NetworkType.CONNECTED, telefonun kendisi etkin nokta olduğunda (Wi-Fi istemcisi ya da
        // mobil veri yokken) hiç sağlanmıyor; yerel sunucu yine de etkin nokta ağından erişilebilir.
        // Bu yüzden ağ şartsız bir deneme hemen yapılır; başarısızsa yukarıdaki iş bekler.
        val hemen = OneTimeWorkRequestBuilder<IncidentSyncWorker>()
            .setInputData(androidx.work.workDataOf(IncidentSyncWorker.HEMEN to true))
            .build()
        workManager.enqueueUniqueWork(HEMEN_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, hemen)
    }

    override fun scheduleSosSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        // SOS'ta üstel bekleme saatlere çıkar; doğrusal 30 sn ile aralık yavaş büyür.
        val request = OneTimeWorkRequestBuilder<SosSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.LINEAR, Duration.ofSeconds(30))
            .build()
        workManager.enqueueUniqueWork(SOS_WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    override fun scheduleP2pSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<com.quakemind.sync.worker.P2pTeslimWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.LINEAR, Duration.ofSeconds(60))
            .build()
        workManager.enqueueUniqueWork(P2P_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val P2P_WORK_NAME = "p2p-sync"
        const val WORK_NAME = "incident-sync"
        const val HEMEN_WORK_NAME = "incident-sync-hemen"
        const val SOS_WORK_NAME = "sos-sync"
    }
}
