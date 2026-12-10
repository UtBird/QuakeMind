package com.quakemind.sync.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.quakemind.core.data.p2p.P2pEsitleme
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * P2P ile taşınan zarfları sunucuya teslim eder, anahtar ve duyuruları alır (A-P5, A-P8).
 * Bağlantı varken çalışır; teslim edilemeyen kalırsa yeniden dener.
 */
@HiltWorker
class P2pTeslimWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val esitleme: P2pEsitleme,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sonuc = esitleme.calis()
        return if (sonuc.kalan > 0 && sonuc.hata != null) Result.retry() else Result.success()
    }
}
