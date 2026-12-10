package com.quakemind.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Sunucuya ulaşamayan SOS (A-6). Gövde [govde] olarak JSON saklanır ve her denemede aynen
 * gönderilir; [anahtar] SOS basışında bir kez üretilir (`Idempotency-Key`). Kayıt, basıldığı
 * hesaba aittir ([kullaniciId]); başka hesapla açılmış oturumdan gönderilmez.
 */
@Entity(
    tableName = "sos_queue",
    indices = [
        Index(value = ["durum", "olusturma"], name = "index_sos_queue_durum_olusturma"),
        Index(value = ["anahtar"], unique = true, name = "index_sos_queue_anahtar"),
    ],
)
data class SosEntity(
    @PrimaryKey val yerelId: String,
    val anahtar: String,
    val kullaniciId: String,
    val govde: String,
    val durum: String,
    val olusturma: Long,
    val guncelleme: Long,
    val deneme: Int,
    val sunucuId: String? = null,
    val guncellendi: Boolean = false,
    val hata: String? = null,
    /** Basıldığı sunucu (A-4); yalnız o sunucuya gönderilir. */
    @ColumnInfo(defaultValue = "'canli'") val sunucu: String = "canli",
)
