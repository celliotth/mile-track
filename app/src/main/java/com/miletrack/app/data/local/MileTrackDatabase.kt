package com.miletrack.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DriveEntity::class, PlaceEntity::class, RuleEntity::class],
    version = 2,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class MileTrackDatabase : RoomDatabase() {
    abstract fun driveDao(): DriveDao
    abstract fun placeDao(): PlaceDao
    abstract fun ruleDao(): RuleDao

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
                    .addMigrations(MIGRATION_1_2)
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
    }
}