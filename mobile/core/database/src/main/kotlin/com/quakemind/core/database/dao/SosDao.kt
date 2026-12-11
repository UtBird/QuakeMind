package com.quakemind.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.quakemind.core.database.entity.SosEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SosDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun ekle(kayit: SosEntity)

    @Query("SELECT * FROM sos_queue WHERE kullaniciId = :kullaniciId AND sunucu = :sunucu ORDER BY olusturma DESC LIMIT 20")
    fun izle(sunucu: String, kullaniciId: String): Flow<List<SosEntity>>

    @Query("SELECT * FROM sos_queue WHERE durum = 'BEKLIYOR' ORDER BY olusturma ASC LIMIT :sinir")
    suspend fun bekleyenler(sinir: Int = 20): List<SosEntity>

    @Query("SELECT * FROM sos_queue WHERE yerelId = :yerelId LIMIT 1")
    suspend fun bul(yerelId: String): SosEntity?

    @Query(
        "UPDATE sos_queue SET durum = :durum, deneme = :deneme, sunucuId = :sunucuId, " +
            "guncellendi = :guncellendi, hata = :hata, guncelleme = :zaman WHERE yerelId = :yerelId",
    )
    suspend fun guncelle(
        yerelId: String,
        durum: String,
        deneme: Int,
        sunucuId: String?,
        guncellendi: Boolean,
        hata: String?,
        zaman: Long,
    )

    /** Yalnız BEKLIYOR olanı GONDERILIYOR yapar; iki gönderici aynı kaydı almaz. Dönen: değişen satır. */
    @Query("UPDATE sos_queue SET durum = 'GONDERILIYOR', guncelleme = :zaman WHERE yerelId = :yerelId AND durum = 'BEKLIYOR'")
    suspend fun sahiplen(yerelId: String, zaman: Long): Int

    /** Uygulama gönderirken kapandıysa kayıt yeniden kuyruğa döner. */
    @Query("UPDATE sos_queue SET durum = 'BEKLIYOR', guncelleme = :zaman WHERE durum = 'GONDERILIYOR' AND guncelleme < :esik")
    suspend fun takilanlariCoz(esik: Long, zaman: Long): Int

    @Query("UPDATE sos_queue SET durum = 'SURESI_DOLDU', guncelleme = :zaman WHERE durum = 'BEKLIYOR' AND olusturma < :esik")
    suspend fun eskileriKapat(esik: Long, zaman: Long): Int

    @Query("DELETE FROM sos_queue WHERE yerelId = :yerelId AND durum IN ('BEKLIYOR', 'REDDEDILDI', 'SURESI_DOLDU')")
    suspend fun sil(yerelId: String): Int

    /** Sonuçlanmış kayıtlar 30 gün sonra silinir (cihazda konum geçmişi birikmesin). */
    @Query("DELETE FROM sos_queue WHERE durum IN ('GONDERILDI', 'REDDEDILDI', 'SURESI_DOLDU') AND guncelleme < :esik")
    suspend fun buda(esik: Long): Int

    @Transaction
    suspend fun bekleyeniSahiplen(zaman: Long): SosEntity? {
        for (kayit in bekleyenler(sinir = 5)) {
            if (sahiplen(kayit.yerelId, zaman) == 1) return kayit.copy(durum = "GONDERILIYOR", guncelleme = zaman)
        }
        return null
    }
}
