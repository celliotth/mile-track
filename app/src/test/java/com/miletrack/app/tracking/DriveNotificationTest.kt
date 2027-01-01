package com.miletrack.app.tracking

import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import com.miletrack.app.screenshots.ScreenshotApp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = ScreenshotApp::class)
class DriveNotificationTest {
    private fun buttons(passenger: Boolean): List<String> {
        val n: Notification = TrackingNotificationHelper.buildDriveInProgressNotification(
            ApplicationProvider.getApplicationContext(), 1.1, false, 0L, 480_000L, passenger,
        )
        return n.actions.map { it.title.toString() }
    }

    /** Android gives three buttons a third of the row each and cuts off longer names. */
    @Test
    fun buttonsAreShortEnoughForOneRow() {
        assertEquals(listOf("🆘 Emergency", "End drive", "Passenger"), buttons(passenger = false))
        assertEquals(listOf("🆘 Emergency", "End drive", "Driver"), buttons(passenger = true))
    }
}
