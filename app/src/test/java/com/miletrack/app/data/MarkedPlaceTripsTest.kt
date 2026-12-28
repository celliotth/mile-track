package com.miletrack.app.data

import androidx.test.core.app.ApplicationProvider
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.detection.CompletedDrive
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.screenshots.ScreenshotApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Trips at a marked place are saved waiting for the user, never as already sorted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = ScreenshotApp::class)
class MarkedPlaceTripsTest {
    private val app get() = ApplicationProvider.getApplicationContext<ScreenshotApp>()
    private val hall = PlaceEntity(name = "Hall", latitude = 41.0, longitude = -90.0, category = DriveCategory.VOLUNTEER)

    @Before
    fun empty() = runBlocking {
        withContext(Dispatchers.IO) { app.database.clearAllTables() }
        settings { UserSettings() }
    }

    @After
    fun resetSettings() = runBlocking { settings { UserSettings() } }

    private suspend fun settings(change: (UserSettings) -> UserSettings) = app.settingsRepository.update(change)

    /** A 30-minute trip; [startMinute] places trips one after another. */
    private fun trip(startMinute: Int, fromLat: Double, toLat: Double) = CompletedDrive(
        startTimeMillis = BASE + startMinute * 60_000L,
        endTimeMillis = BASE + (startMinute + 30) * 60_000L,
        startLatitude = fromLat,
        startLongitude = -90.0,
        endLatitude = toLat,
        endLongitude = -90.0,
        distanceMiles = 20.0,
    )

    @Test
    fun staysUnclassifiedAndCarriesTheSuggestion() = runBlocking {
        app.database.placeDao().insert(hall)
        val saved = app.repository.saveCompletedDrive(trip(0, 40.7, 41.0))
        assertEquals(DriveCategory.UNCLASSIFIED, saved.category)
        assertEquals(DriveCategory.VOLUNTEER, saved.suggestion?.category)
        assertEquals(DriveCategory.UNCLASSIFIED, app.repository.getDrive(saved.id)!!.category)
        assertEquals(1, app.repository.unclassifiedCount())
        app.repository.updateCategory(saved.id, DriveCategory.VOLUNTEER)
        assertEquals(0, app.repository.unclassifiedCount())
    }

    @Test
    fun aRuleWins() = runBlocking {
        val id = app.database.placeDao().insert(hall)
        app.database.ruleDao().insert(RuleEntity(placeId = id, anchor = RuleAnchor.END, category = DriveCategory.BUSINESS, radiusMeters = 200.0))
        val saved = app.repository.saveCompletedDrive(trip(0, 40.7, 41.0))
        assertEquals(DriveCategory.BUSINESS, saved.category)
        assertNull(saved.suggestion)
    }

    @Test
    fun workHoursLeaveMarkedPlacesToTheUser() = runBlocking {
        settings { it.copy(workHoursEnabled = true) }
        app.database.placeDao().insert(hall)
        assertEquals(DriveCategory.UNCLASSIFIED, app.repository.saveCompletedDrive(trip(0, 40.7, 41.0)).category)
        // Nowhere near a marked place: sorted by the clock as before.
        val other = app.repository.saveCompletedDrive(trip(120, 45.0, 45.3))
        assertEquals(DriveCategory.BUSINESS, other.category)
        assertNull(other.suggestion)
    }

    @Test
    fun joinedTripsStillWaitWhenTheFirstLegLeftAMarkedPlace() = runBlocking {
        settings { it.copy(workHoursEnabled = true) }
        app.database.placeDao().insert(hall)
        val first = app.repository.saveCompletedDrive(trip(0, 41.0, 41.3))
        val joined = app.repository.saveCompletedDrive(trip(33, 41.3, 41.6))
        assertEquals(true, joined.joinedPrevious)
        assertEquals(first.id, joined.id)
        assertEquals(DriveCategory.UNCLASSIFIED, joined.category)
        assertEquals(DriveCategory.VOLUNTEER, joined.suggestion?.category)
    }

    @Test
    fun marksDoNothingWithoutPro() = runBlocking {
        app.database.placeDao().insert(hall)
        val free = DriveRepository(
            app.database.driveDao(), app.database.placeDao(), app.database.ruleDao(),
            com.miletrack.app.data.geocode.AddressGeocoder(app), app.settingsRepository,
            app.database.drivePointDao(), app.database.odometerDao(),
            entitlements = com.miletrack.app.domain.entitlements.EntitlementManager(unlockAll = false),
        )
        val saved = free.saveCompletedDrive(trip(0, 40.7, 41.0))
        assertEquals(DriveCategory.UNCLASSIFIED, saved.category)
        assertNull(saved.suggestion)
    }

    private companion object {
        /** A Monday at noon, inside the default work hours wherever the test runs. */
        val BASE: Long = java.time.LocalDateTime.of(2026, 1, 5, 12, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}
