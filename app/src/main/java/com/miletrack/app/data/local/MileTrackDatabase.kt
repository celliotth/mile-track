package com.miletrack.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DriveEntity::class, PlaceEntity::class, RuleEntity::class, DrivePointEntity::class],
    version = 3,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class MileTrackDatabase : RoomDatabase() {
    abstract fun driveDao(): DriveDao
    abstract fun placeDao(): PlaceDao
    abstract fun ruleDao(): RuleDao
    abstract fun drivePointDao(): DrivePointDao

    companion object {
        @Volatile
        private var instance: MileTrackDatabase? = null

        fun get(context: Context): MileTrackDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MileTrackDatabase::class.java,
                    "miletrack.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build().also { instance = it }
            }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE places ADD COLUMN formattedAddress TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        /** v19: adds the GPS breadcrumb table used to draw driven routes. Keeps all existing data. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `drive_points` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`driveId` INTEGER NOT NULL, " +
                        "`timestampMillis` INTEGER NOT NULL, " +
                        "`latitude` REAL NOT NULL, " +
                        "`longitude` REAL NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_drive_points_driveId_timestampMillis` " +
                        "ON `drive_points` (`driveId`, `timestampMillis`)",
                )
            }
        }
    }
}