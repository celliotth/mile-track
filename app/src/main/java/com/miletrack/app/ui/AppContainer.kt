package com.miletrack.app.ui

import androidx.compose.runtime.compositionLocalOf
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.data.DriveRepository
import com.miletrack.app.data.backup.BackupManager
import com.miletrack.app.data.backup.SafTreeStorage
import com.miletrack.app.data.settings.BackupSettingsRepository
import com.miletrack.app.data.settings.MapCameraPreferencesRepository
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.domain.entitlements.EntitlementManager
import com.miletrack.app.data.geocode.AddressSearchService
import com.miletrack.app.health.PermissionHealthMonitor
import com.miletrack.app.tracking.DetectionLogRepository

data class AppContainer(
    val repository: DriveRepository,
    val settingsRepository: UserSettingsRepository,
    val mapCameraPreferencesRepository: MapCameraPreferencesRepository,
    val detectionLogRepository: DetectionLogRepository,
    val backupSettingsRepository: BackupSettingsRepository,
    val backupManager: BackupManager,
    val safTreeStorage: SafTreeStorage,
    val permissionHealthMonitor: PermissionHealthMonitor,
    val addressSearchService: AddressSearchService,
    val entitlements: EntitlementManager = EntitlementManager(),
    val safetyCopies: com.miletrack.app.data.backup.SafetyCopies? = null,
    val proStore: com.miletrack.app.billing.ProStore? = null,
    val restoreRunner: com.miletrack.app.data.backup.RestoreRunner? = null,
)

fun AppContainer(application: MileTrackApplication) = AppContainer(
    repository = application.repository,
    settingsRepository = application.settingsRepository,
    mapCameraPreferencesRepository = application.mapCameraPreferencesRepository,
    detectionLogRepository = application.detectionLogRepository,
    backupSettingsRepository = application.backupSettingsRepository,
    backupManager = application.backupManager,
    safTreeStorage = application.safTreeStorage,
    permissionHealthMonitor = application.permissionHealthMonitor,
    addressSearchService = application.addressSearchService,
    safetyCopies = application.safetyCopies,
    entitlements = application.entitlements,
    proStore = application.proStore,
    restoreRunner = application.restoreRunner,
)

val LocalAppContainer = compositionLocalOf<AppContainer> {
    error("AppContainer not provided")
}