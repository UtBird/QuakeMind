package com.quakemind.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Telefonda taşınan P2P zarfı (A-P2/A-P4, sözleşme §4). Kendi zarfları ve başkasından alınanlar aynı
 * tabloda; satır en az 72 saat tutulur ki aynı `mid` ikinci kez yayılmasın. [json] en büyük `ttl`
 * ile görülmüş hâli. İçerik şifrelidir, telefonda açılmaz.
 */
@Entity(
    tableName = "p2p_zarf",
    indices = [
        Index(value = ["kid", "ilkGorulme"], name = "index_p2p_zarf_kid_ilkGorulme"),
        Index(value = ["durum"], name = "index_p2p_zarf_durum"),
    ],
)
data class P2pZarfEntity(
    @PrimaryKey val mid: String,
    val kid: String,
    val tur: String,
    val json: String,
    val ttl: Int,
    val ilkGorulme: Long,
    /** Bu telefonun ürettiği zarf. */
    val kendi: Boolean,
    /** tasiniyor | tekrar | kabul | red */
    val durum: String,
    val sunucuKaydi: String? = null,
    /** Zarfın verildiği farklı telefon sayısı (A-P11). */
    val iletilen: Int = 0,
    val sonDeneme: Long? = null,
    /** Kendi SOS'unun kuyruktaki kaydı (sos_queue.yerelId). */
    val sosYerelId: String? = null,
)

/** Sunucunun imzalı duyurusu (A-P8). Gömülü/güvenilen duyuru anahtarıyla doğrulanmadan yazılmaz. */
@Entity(tableName = "p2p_duyuru")
data class P2pDuyuruEntity(
    @PrimaryKey val did: String,
    val json: String,
    val olusma: Long,
    val son: Long,
    val alinma: Long,
    /** sunucu | p2p */
    val kaynak: String,
)
