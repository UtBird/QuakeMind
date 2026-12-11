package com.quakemind.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.quakemind.core.database.dao.IncidentDao
import com.quakemind.core.database.dao.SosDao
import com.quakemind.core.database.dao.P2pDao
import com.quakemind.core.database.entity.P2pDuyuruEntity
import com.quakemind.core.database.entity.P2pZarfEntity
import com.quakemind.core.database.entity.IncidentEntity
import com.quakemind.core.database.entity.SosEntity

@Database(entities = [IncidentEntity::class, SosEntity::class, P2pZarfEntity::class, P2pDuyuruEntity::class], version = 7, exportSchema = true)
abstract class QuakeMindDatabase : RoomDatabase() {
    abstract fun incidentDao(): IncidentDao
    abstract fun sosDao(): SosDao
    abstract fun p2pDao(): P2pDao
}
