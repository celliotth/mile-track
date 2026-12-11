package com.miletrack.app.screenshots

import com.miletrack.app.MileTrackApplication

/** The real app minus notification channels and WorkManager jobs, which Robolectric can't run. */
class ScreenshotApp : MileTrackApplication() {
    override fun startBackgroundWork() = Unit
}
