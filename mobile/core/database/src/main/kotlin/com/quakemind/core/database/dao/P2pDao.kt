package com.quakemind.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.quakemind.core.database.entity.P2pDuyuruEntity
import com.quakemind.core.database.entity.P2pZarfEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface P2pDao {
    @Query("SELECT * FROM p2p_zarf WHERE mid = :mid")
    suspend fun zarf(mid: String): P2pZarfEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun zarfEkle(z: P2pZarfEntity): Long

    @Query("UPDATE p2p_zarf SET json = :json, ttl = :ttl WHERE mid = :mid AND ttl < :ttl")
    suspend fun ttlYukselt(mid: String, json: String, ttl: Int): Int

    /** Sel koruması: bu cihazın son bir saatte alınan (kendi olmayan) zarf sayısı. */
    @Query("SELECT COUNT(*) FROM p2p_zarf WHERE kid = :kid AND kendi = 0 AND ilkGorulme >= :esik")
    suspend fun kidSayisi(kid: String, esik: Long): Int

    /** Yayılabilecekler: reddedilmemiş, ttl kalan, ilk görülmeden 24 saat geçmemiş. */
    @Query("SELECT * FROM p2p_zarf WHERE durum != 'red' AND ttl > 0 AND ilkGorulme >= :esik AND (:yalnizKendi = 0 OR kendi = 1) ORDER BY kendi DESC, ilkGorulme DESC LIMIT :sinir")
    suspend fun yayilacaklar(esik: Long, yalnizKendi: Boolean, sinir: Int): List<P2pZarfEntity>

    @Query("SELECT mid FROM p2p_zarf ORDER BY ilkGorulme DESC LIMIT :sinir")
    suspend fun midler(sinir: Int): List<String>

    /** Kendi SOS'unun zarfı hariç: o, SOS kuyruğundan doğrudan gider (iki kayıt açılmasın). */
    @Query("SELECT * FROM p2p_zarf WHERE durum IN ('tasiniyor', 'tekrar') AND NOT (kendi = 1 AND sosYerelId IS NOT NULL) ORDER BY kendi DESC, ilkGorulme ASC LIMIT :sinir")
    suspend fun teslimEdilecekler(sinir: Int): List<P2pZarfEntity>

    @Query("UPDATE p2p_zarf SET durum = :durum, sunucuKaydi = COALESCE(:kayit, sunucuKaydi), sonDeneme = :zaman WHERE mid = :mid")
    suspend fun teslimSonucu(mid: String, durum: String, kayit: String?, zaman: Long): Int

    @Query("UPDATE p2p_zarf SET iletilen = iletilen + 1 WHERE mid = :mid")
    suspend fun iletildi(mid: String): Int

    @Query("UPDATE p2p_zarf SET durum = 'kabul' WHERE sosYerelId = :sosYerelId AND durum != 'red'")
    suspend fun sosDogrudanGitti(sosYerelId: String): Int

    @Query("SELECT * FROM p2p_zarf WHERE kendi = 1 ORDER BY ilkGorulme DESC LIMIT 20")
    fun kendiZarflari(): Flow<List<P2pZarfEntity>>

    @Query("SELECT COUNT(*) FROM p2p_zarf WHERE kendi = 0 AND durum IN ('tasiniyor', 'tekrar')")
    fun tasinanSayisi(): Flow<Int>


    @Query("SELECT * FROM p2p_zarf WHERE sosYerelId = :sosYerelId LIMIT 1")
    suspend fun sosunZarfi(sosYerelId: String): P2pZarfEntity?

    @Query("DELETE FROM p2p_zarf WHERE ilkGorulme < :esik")
    suspend fun buda(esik: Long): Int

    // ---- duyuru ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun duyuruEkle(d: P2pDuyuruEntity): Long

    @Query("SELECT * FROM p2p_duyuru WHERE son > :simdi ORDER BY olusma DESC")
    fun duyurular(simdi: Long): Flow<List<P2pDuyuruEntity>>

    @Query("SELECT * FROM p2p_duyuru WHERE son > :simdi ORDER BY olusma DESC LIMIT :sinir")
    suspend fun gecerliDuyurular(simdi: Long, sinir: Int): List<P2pDuyuruEntity>

    @Query("SELECT MAX(olusma) FROM p2p_duyuru WHERE kaynak = 'sunucu'")
    suspend fun sonSunucuDuyurusu(): Long?

    @Query("DELETE FROM p2p_duyuru WHERE son <= :simdi")
    suspend fun duyuruBuda(simdi: Long): Int
}
