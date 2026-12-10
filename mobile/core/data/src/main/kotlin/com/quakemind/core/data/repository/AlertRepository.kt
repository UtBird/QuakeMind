package com.quakemind.core.data.repository

import com.quakemind.core.model.Alert
import kotlinx.coroutines.flow.Flow

interface AlertRepository {
    fun alerts(): Flow<List<Alert>>
    fun currentAlerts(): List<Alert> = emptyList()
    suspend fun markAllAlertsRead()

    /** Sunucudan yeniden al (canlı akışta `bildirim` gelince, G-13). Ağ hatası sessizce yutulur. */
    suspend fun refresh() {}
}
