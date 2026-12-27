package com.miletrack.app

import android.app.Application
import com.miletrack.app.BuildConfig
import com.miletrack.app.backup.AutoBackupWorker
import com.miletrack.app.backup.MonthlyReportWorker
import com.miletrack.app.data.DriveRepository
import com.miletrack.app.data.backup.BackupManager
import com.miletrack.app.data.backup.SafTreeStorage
import com.miletrack.app.data.geocode.AddressSearchService
import com.miletrack.app.data.geocode.AddressGeocoder
import com.miletrack.app.data.local.MileTrackDatabase
import com.miletrack.app.data.settings.BackupSettingsRepository
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.health.PermissionHealthMonitor
import com.miletrack.app.health.PermissionHealthWorker
import com.miletrack.app.tracking.PermissionHealthAlert
import com.miletrack.app.tracking.TrackingNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

open class MileTrackApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val database by lazy { MileTrackDatabase.get(this) }
    val settingsRepository by lazy { UserSettingsRepository(this) }
    val mapCameraPreferencesRepository by lazy { com.miletrack.app.data.settings.MapCameraPreferencesRepository(this) }
    val detectionLogRepository by lazy { com.miletrack.app.tracking.DetectionLogRepository(this) }
    val backupSettingsRepository by lazy { BackupSettingsRepository(this) }
    val safTreeStorage by lazy { SafTreeStorage(this) }
    val permissionHealthMonitor by lazy {
        PermissionHealthMonitor(
            applicationContext,
            settingsRepository,
            backupSettingsRepository,
            safTreeStorage,
        )
    }
    val addressSearchService by lazy { AddressSearchService(this) }
    val proStore by lazy { com.miletrack.app.billing.ProStore(this) }
    val entitlements by lazy {
        com.miletrack.app.domain.entitlements.EntitlementManager(
            unlockAll = com.miletrack.app.billing.ProStore.allUnlockedForTesting,
            isPro = { proStore.isOwned() },
        )
    }
    val repository by lazy {
        DriveRepository(
            database.driveDao(),
            database.placeDao(),
            database.ruleDao(),
            AddressGeocoder(this),
            settingsRepository,
            database.drivePointDao(),
            database.odometerDao(),
            entitlements = entitlements,
        )
    }
    val safetyCopies by lazy { com.miletrack.app.data.backup.SafetyCopies(this, backupManager) }

    val backupManager by lazy {
        BackupManager(
            this,
            database,
            userSettings = settingsRepository,
            backupSettings = backupSettingsRepository,
            saf = safTreeStorage,
            repository = repository,
        )
    }

    val restoreRunner by lazy {
        com.miletrack.app.data.backup.RestoreRunner(appScope, onFinished = { permissionHealthMonitor.refresh() })
    }

    override fun onCreate() {
        super.onCreate()
        startBackgroundWork()
    }

    /** Notification channels and scheduled workers. Screenshot tests skip this (no WorkManager there). */
    protected open fun startBackgroundWork() {
        TrackingNotificationHelper.ensureChannels(this)
        PermissionHealthAlert.ensureChannel(this)
        PermissionHealthWorker.schedule(this)
        MonthlyReportWorker.schedule(this)
        com.miletrack.app.backup.UnclassifiedReminderWorker.schedule(this)
        appScope.launch {
            AutoBackupWorker.reschedule(this@MileTrackApplication)
        }
        appScope.launch { safetyCopies.takeIfDue() }
        com.miletrack.app.widget.MilesWidget.watch(this, appScope)
        proStore.connect()
    }
}