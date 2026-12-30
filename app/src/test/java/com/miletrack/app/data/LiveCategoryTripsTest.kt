package com.miletrack.app.data

import androidx.test.core.app.ApplicationProvider
import com.miletrack.app.data.geocode.AddressGeocoder
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.detection.CompletedDrive
import com.miletrack.app.domain.entitlements.EntitlementManager
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.LiveCategory
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.screenshots.ScreenshotApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A category picked while the drive is still going is what the trip is saved as. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = ScreenshotApp::class)
class LiveCategoryTripsTest {
    private val app get() = ApplicationProvider.getApplicationContext<ScreenshotApp>()
    private val settings get() = app.settingsRepository

    @Before
    fun empty() = runBlocking {
        withContext(Dispatchers.IO) { app.database.clearAllTables() }
        settings.update { UserSettings() }
        settings.setLiveCategory(0, null)
    }

    private fun repository() = DriveRepository(
        app.database.driveDao(), app.database.placeDao(), app.database.ruleDao(),
        AddressGeocoder(app), settings,
        app.database.drivePointDao(), app.database.odometerDao(),
        entitlements = EntitlementManager(unlockAll = true),
    )

    /** A 30-minute trip starting [startMinute] minutes in. */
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
    fun beatsRulesAndMarkedPlaces() = runBlocking {
        val hall = PlaceEntity(name = "Hall", latitude = 41.0, longitude = -90.0, category = DriveCategory.VOLUNTEER)
        val id = app.database.placeDao().insert(hall)
        app.database.ruleDao().insert(RuleEntity(placeId = id, anchor = RuleAnchor.END, category = DriveCategory.BUSINESS, radiusMeters = 200.0))
        val saved = repository().saveCompletedDrive(trip(0, 40.7, 41.0), DriveCategory.PERSONAL)
        assertEquals(DriveCategory.PERSONAL, saved.category)
        assertNull(saved.suggestion)
        assertNull(repository().getDrive(saved.id)!!.appliedRuleId)
    }

    @Test
    fun sortsTheWholeTripWhenJoinedOntoAnUnsortedOne() = runBlocking {
        app.database.placeDao().insert(
            PlaceEntity(name = "Hall", latitude = 41.0, longitude = -90.0, category = DriveCategory.VOLUNTEER),
        )
        val first = repository().saveCompletedDrive(trip(0, 41.0, 41.3))
        val joined = repository().saveCompletedDrive(trip(33, 41.3, 41.6), DriveCategory.BUSINESS)
        assertEquals(first.id, joined.id)
        assertEquals(DriveCategory.BUSINESS, repository().getDrive(joined.id)!!.category)
        assertNull(joined.suggestion)
    }

    @Test
    fun staysApartFromATripSortedDifferently() = runBlocking {
        val first = repository().saveCompletedDrive(trip(0, 41.0, 41.3), DriveCategory.PERSONAL)
        val second = repository().saveCompletedDrive(trip(33, 41.3, 41.6), DriveCategory.BUSINESS)
        assertNotEquals(first.id, second.id)
        assertEquals(DriveCategory.PERSONAL, repository().getDrive(first.id)!!.category)
        assertEquals(DriveCategory.BUSINESS, repository().getDrive(second.id)!!.category)
        // The same category still joins across a short stop.
        assertEquals(second.id, repository().saveCompletedDrive(trip(66, 41.6, 41.9), DriveCategory.BUSINESS).id)
    }

    @Test
    fun isRememberedForThatDriveOnlyAndSurvivesOtherSettings() = runBlocking {
        settings.setLiveCategory(BASE, DriveCategory.VOLUNTEER)
        settings.update { it.copy(useMetric = true) }
        val picked = settings.liveCategory.first()
        assertEquals(DriveCategory.VOLUNTEER, LiveCategory.forDrive(picked, BASE))
        assertNull(LiveCategory.forDrive(picked, BASE + 1))
        settings.setLiveCategory(BASE, null)
        assertNull(settings.liveCategory.first())
    }

    private companion object {
        const val BASE = 1_767_600_000_000L
    }
}
