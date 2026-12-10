package com.quakemind.core.database.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {
    /** İhbarın türü, bağlı incelemesi ve ihtiyaçları (G-01, G-02, G-12). Eski kayıtlarda boş. */
    /** P2P zarf ve duyuru tabloları (A-P2, A-P8). */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `p2p_zarf` (`mid` TEXT NOT NULL, `kid` TEXT NOT NULL, `tur` TEXT NOT NULL, " +
                    "`json` TEXT NOT NULL, `ttl` INTEGER NOT NULL, `ilkGorulme` INTEGER NOT NULL, `kendi` INTEGER NOT NULL, " +
                    "`durum` TEXT NOT NULL, `sunucuKaydi` TEXT, `iletilen` INTEGER NOT NULL, `sonDeneme` INTEGER, " +
                    "`sosYerelId` TEXT, PRIMARY KEY(`mid`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_p2p_zarf_kid_ilkGorulme` ON `p2p_zarf` (`kid`, `ilkGorulme`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_p2p_zarf_durum` ON `p2p_zarf` (`durum`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `p2p_duyuru` (`did` TEXT NOT NULL, `json` TEXT NOT NULL, `olusma` INTEGER NOT NULL, " +
                    "`son` INTEGER NOT NULL, `alinma` INTEGER NOT NULL, `kaynak` TEXT NOT NULL, PRIMARY KEY(`did`))",
            )
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN tur TEXT")
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN analizId TEXT")
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN ihtiyaclar TEXT")
        }
    }

    /** Kuyruk kaydının sunucusu (A-4). Var olan kayıtlar canlı sunucuya aittir. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN sunucuId TEXT NOT NULL DEFAULT 'canli'")
            db.execSQL("ALTER TABLE sos_queue ADD COLUMN sunucu TEXT NOT NULL DEFAULT 'canli'")
        }
    }

    /** SOS kuyruğu (A-6). Sütunlar `SosEntity` ile birebir; Room şeması `schemas/4.json`. */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sos_queue` (`yerelId` TEXT NOT NULL, `anahtar` TEXT NOT NULL, " +
                    "`kullaniciId` TEXT NOT NULL, `govde` TEXT NOT NULL, `durum` TEXT NOT NULL, " +
                    "`olusturma` INTEGER NOT NULL, `guncelleme` INTEGER NOT NULL, `deneme` INTEGER NOT NULL, " +
                    "`sunucuId` TEXT, `guncellendi` INTEGER NOT NULL, `hata` TEXT, PRIMARY KEY(`yerelId`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sos_queue_durum_olusturma` ON `sos_queue` (`durum`, `olusturma`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sos_queue_anahtar` ON `sos_queue` (`anahtar`)")
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN urgency TEXT")
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN peopleCount INTEGER")
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN injuredCount INTEGER")
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN locationSource TEXT")
            db.execSQL("ALTER TABLE incident_queue ADD COLUMN locationAccuracyMetres REAL")
        }
    }

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_incident_queue_syncStatus_createdAt` ON `incident_queue` (`syncStatus`, `createdAt`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_incident_queue_idempotencyKey` ON `incident_queue` (`idempotencyKey`)"
            )
        }
    }
}
