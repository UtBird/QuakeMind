package com.quakemind.core.database.di

import android.content.Context
import androidx.room.Room
import com.quakemind.core.database.QuakeMindDatabase
import com.quakemind.core.database.dao.IncidentDao
import com.quakemind.core.database.dao.SosDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

import com.quakemind.core.database.migrations.DatabaseMigrations

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): QuakeMindDatabase =
        Room.databaseBuilder(context, QuakeMindDatabase::class.java, "quakemind.db")
            .addMigrations(DatabaseMigrations.MIGRATION_1_2, DatabaseMigrations.MIGRATION_2_3, DatabaseMigrations.MIGRATION_3_4, DatabaseMigrations.MIGRATION_4_5, DatabaseMigrations.MIGRATION_5_6, DatabaseMigrations.MIGRATION_6_7)
            .fallbackToDestructiveMigration(false)
            .build()

    @Provides
    fun provideIncidentDao(database: QuakeMindDatabase): IncidentDao = database.incidentDao()

    @Provides
    fun provideSosDao(database: QuakeMindDatabase): SosDao = database.sosDao()

    @Provides
    fun provideP2pDao(database: QuakeMindDatabase): com.quakemind.core.database.dao.P2pDao = database.p2pDao()
}
