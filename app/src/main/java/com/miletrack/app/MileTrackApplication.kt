package com.miletrack.app

import android.app.Application
import com.miletrack.app.BuildConfig
import com.miletrack.app.data.DriveRepository
import com.miletrack.app.data.geocode.AddressSearchService
import com.miletrack.app.data.geocode.AddressGeocoder
import com.miletrack.app.data.local.MileTrackDatabase
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.health.PermissionHealthMonitor
import com.miletrack.app.health.PermissionHealthWorker
import com.miletrack.app.tracking.PermissionHealthAlert
import com.miletrack.app.tracking.TrackingNotificationHelper

class MileTrackApplication : Application() {
    val database by lazy { MileTrackDatabase.get(this) }
    val settingsRepository by lazy { UserSettingsRepository(this) }
    val permissionHealthMonitor by lazy {
        PermissionHealthMonitor(applicationContext, settingsRepository)
    }
    val addressSearchService by lazy { AddressSearchService(this) }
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
        org.osmdroid.config.Configuration.getInstance().userAgentValue =
            "MileTrack/${BuildConfig.VERSION_NAME} (com.miletrack.app; on-device mileage tracker)"
        org.osmdroid.config.Configuration.getInstance().load(
            this,
            getSharedPreferences("osmdroid", MODE_PRIVATE),
        )
        TrackingNotificationHelper.ensureChannels(this)
        PermissionHealthAlert.ensureChannel(this)
        PermissionHealthWorker.schedule(this)
    }
}