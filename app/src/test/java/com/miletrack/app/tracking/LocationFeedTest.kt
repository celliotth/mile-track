package com.miletrack.app.tracking

import android.content.Context
import android.location.LocationManager
import android.os.Build
import com.miletrack.app.location.LocationFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LocationFeedTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(context.getSystemService(LocationManager::class.java))

    /** On Dec 25 2026 the phone never turned GPS on, because the app only asked Google's service. */
    @Test
    fun drivingAsksForSatelliteGpsItselfAndStopReleasesIt() {
        val feed = LocationFeed(context) { _, _ -> }
        feed.startDriving()
        val request = manager.getLocationRequests(LocationManager.GPS_PROVIDER).single()
        assertTrue("every ${request.intervalMillis} ms", request.intervalMillis <= 5_000)
        assertEquals(0f, request.minUpdateDistanceMeters)
        feed.askSatellitesAgain()
        assertEquals(1, manager.getLocationRequests(LocationManager.GPS_PROVIDER).size)
        feed.stop()
        feed.askSatellitesAgain()
        assertTrue(manager.getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
    }

    @Test
    fun vehicleSignalCanCarryItsResult() {
        val pending = shadowOf(ActivityTransitionReceiver.pendingIntent(context))
        assertTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        assertFalse(pending.isImmutable)
    }
}
