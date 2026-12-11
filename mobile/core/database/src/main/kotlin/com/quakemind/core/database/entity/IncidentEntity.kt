package com.quakemind.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.quakemind.core.model.SyncStatus

@Entity(
    tableName = "incident_queue",
    indices = [
        Index(value = ["syncStatus", "createdAt"], name = "index_incident_queue_syncStatus_createdAt"),
        Index(value = ["idempotencyKey"], unique = false, name = "index_incident_queue_idempotencyKey"),
    ],
)
data class IncidentEntity(
    @PrimaryKey val localId: String,
    val serverId: String?,
    val type: String,
    val description: String,
    val latitude: Double?,
    val longitude: Double?,
    val createdAt: Long,
    val updatedAt: Long,
    val syncStatus: SyncStatus,
    val retryCount: Int,
    val version: Long,
    val conflict: Boolean,
    val idempotencyKey: String,
    val urgency: String? = null,
    val peopleCount: Int? = null,
    val injuredCount: Int? = null,
    val locationSource: String? = null,
    val locationAccuracyMetres: Float? = null,
    /** Kaydın gideceği sunucu (A-4): canlı ya da QR ile eklenen yerel sunucu. Eski kayıtlar canlı. */
    @ColumnInfo(defaultValue = "'canli'") val sunucuId: String = "canli",
    /** "metin" | "ihtiyac" | "fotograf"; boşsa eski kayıt (G-01, G-02, G-12). */
    val tur: String? = null,
    /** Sunucudaki inceleme; süresi dolarsa (410) yazılı ihbar incelemesiz yeniden gönderilir. */
    val analizId: String? = null,
    /** İhtiyaç kimlikleri, virgülle. */
    val ihtiyaclar: String? = null,
)
