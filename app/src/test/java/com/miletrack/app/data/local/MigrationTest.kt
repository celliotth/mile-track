package com.miletrack.app.data.local

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.miletrack.app.domain.model.DriveCategory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Updating the app must keep every trip: a migration that doesn't fit would wipe the database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationTest {
    @Test
    fun tripsFromVersion4AreKept() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file = context.getDatabasePath(NAME)
        file.parentFile!!.mkdirs()
        // The database exactly as versions up to 1.9.133 created it.
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE `drives` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `startTimeMillis` INTEGER NOT NULL, " +
                    "`endTimeMillis` INTEGER NOT NULL, `startLatitude` REAL NOT NULL, `startLongitude` REAL NOT NULL, " +
                    "`endLatitude` REAL NOT NULL, `endLongitude` REAL NOT NULL, `startAddress` TEXT NOT NULL, " +
                    "`endAddress` TEXT NOT NULL, `distanceMiles` REAL NOT NULL, `category` TEXT NOT NULL, " +
                    "`purposeNotes` TEXT NOT NULL, `isManual` INTEGER NOT NULL, `appliedRuleId` INTEGER, `organization` TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE `places` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                    "`formattedAddress` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, " +
                    "`radiusMeters` REAL NOT NULL, `organization` TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE `rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `placeId` INTEGER NOT NULL, " +
                    "`anchor` TEXT NOT NULL, `category` TEXT NOT NULL, `radiusMeters` REAL NOT NULL, " +
                    "`enabled` INTEGER NOT NULL, `suggested` INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE `drive_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `driveId` INTEGER NOT NULL, " +
                    "`timestampMillis` INTEGER NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL)",
            )
            db.execSQL("CREATE INDEX `index_drive_points_driveId_timestampMillis` ON `drive_points` (`driveId`, `timestampMillis`)")
            db.execSQL(
                "CREATE TABLE `odometer_readings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`timestampMillis` INTEGER NOT NULL, `reading` REAL NOT NULL, `note` TEXT NOT NULL)",
            )
            db.execSQL("INSERT INTO drives VALUES (7, 1, 2, 35.0, -95.0, 35.1, -95.0, 'A', 'B', 12.5, 'BUSINESS', 'n', 0, NULL, 'Acme')")
            db.version = 4
        }

        val database = MileTrackDatabase.open(context, NAME)
        try {
            val trip = runBlocking { database.driveDao().getById(7) }!!
            assertEquals(12.5, trip.distanceMiles, 0.0)
            assertEquals(DriveCategory.BUSINESS, trip.category)
            assertEquals("Acme", trip.organization)
            assertEquals(false, trip.edited)
            assertNull(trip.recordedMiles)
        } finally {
            database.close()
        }
    }

    private companion object {
        /** Its own file: the app's database is shared by every test in the run. */
        const val NAME = "migration-test.db"
    }
}
