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

data class AppContainer(
    val repository: DriveRepository,
    val settingsRepository: UserSettingsRepository,
    val mapCameraPreferencesRepository: MapCameraPreferencesRepository,
    val backupSettingsRepository: BackupSettingsRepository,
    val backupManager: BackupManager,
    val safTreeStorage: SafTreeStorage,
    val permissionHealthMonitor: PermissionHealthMonitor,
    val addressSearchService: AddressSearchService,
    val entitlements: EntitlementManager = EntitlementManager(),
)

fun AppContainer(application: MileTrackApplication) = AppContainer(
    repository = application.repository,
    settingsRepository = application.settingsRepository,
    mapCameraPreferencesRepository = application.mapCameraPreferencesRepository,
    backupSettingsRepository = application.backupSettingsRepository,
    backupManager = application.backupManager,
    safTreeStorage = application.safTreeStorage,
    permissionHealthMonitor = application.permissionHealthMonitor,
    addressSearchService = application.addressSearchService,
)

val LocalAppContainer = compositionLocalOf<AppContainer> {
    error("AppContainer not provided")
}