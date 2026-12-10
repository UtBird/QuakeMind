package com.quakemind.sync.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.quakemind.core.data.sos.SosKuyrugu
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Kuyruktaki SOS'ları gönderir (A-6). Bağlantı varken çalışır; gönderilemeyen kalırsa
 * WorkManager doğrusal bekleme ile yeniden dener. Uygulama açıkken ekran da bağlantı gelince
 * aynı kuyruğu boşaltır; iki gönderici aynı kaydı almaz.
 */
@HiltWorker
class SosSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val kuyruk: SosKuyrugu,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (kuyruk.bekleyenleriGonder()) Result.retry() else Result.success()
}
