package com.miletrack.app

import android.app.Application
import com.miletrack.app.data.DriveRepository
import com.miletrack.app.data.geocode.AddressGeocoder
import com.miletrack.app.data.local.MileTrackDatabase
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.tracking.TrackingNotificationHelper

class MileTrackApplication : Application() {
    val database by lazy { MileTrackDatabase.get(this) }
    val settingsRepository by lazy { UserSettingsRepository(this) }
    val repository by lazy {
        DriveRepository(
            database.driveDao(),
            database.placeDao(),
            database.ruleDao(),
            AddressGeocoder(this),
            settingsRepository,
        )
    }

    override fun onCreate() {
        super.onCreate()
        TrackingNotificationHelper.ensureChannels(this)
    }
}