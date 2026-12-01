package com.miletrack.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [DriveEntity::class, PlaceEntity::class, RuleEntity::class],
    version = 1,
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
                ).build().also { instance = it }
            }
    }
}