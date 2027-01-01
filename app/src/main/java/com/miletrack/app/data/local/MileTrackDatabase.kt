package com.miletrack.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DriveEntity::class,
        PlaceEntity::class,
        RuleEntity::class,
        DrivePointEntity::class,
        OdometerReadingEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class MileTrackDatabase : RoomDatabase() {
    abstract fun driveDao(): DriveDao
    abstract fun placeDao(): PlaceDao
    abstract fun ruleDao(): RuleDao
    abstract fun drivePointDao(): DrivePointDao
    abstract fun odometerDao(): OdometerDao

    companion object {
        @Volatile
        private var instance: MileTrackDatabase? = null

        fun get(context: Context): MileTrackDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context, "miletrack.db").also { instance = it }
            }

        internal fun open(context: Context, name: String): MileTrackDatabase =
            Room.databaseBuilder(context.applicationContext, MileTrackDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .fallbackToDestructiveMigration()
                .build()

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

        /** v22: organization on trips and places, plus the odometer log. Keeps all existing data. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drives ADD COLUMN organization TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE places ADD COLUMN organization TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `odometer_readings` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`timestampMillis` INTEGER NOT NULL, " +
                        "`reading` REAL NOT NULL, " +
                        "`note` TEXT NOT NULL)",
                )
            }
        }

        /** Remembers which trips were edited and what they recorded first. Keeps all existing data. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drives ADD COLUMN edited INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE drives ADD COLUMN recordedMiles REAL")
            }
        }

        /** Places can say what trips there usually are. Keeps all existing data; none start marked. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE places ADD COLUMN category TEXT NOT NULL DEFAULT 'UNCLASSIFIED'")
            }
        }
    }
}
