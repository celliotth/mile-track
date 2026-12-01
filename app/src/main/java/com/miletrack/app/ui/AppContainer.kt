package com.miletrack.app.ui

import androidx.compose.runtime.compositionLocalOf
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.data.DriveRepository
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.domain.entitlements.EntitlementManager

data class AppContainer(
    val repository: DriveRepository,
    val settingsRepository: UserSettingsRepository,
    val entitlements: EntitlementManager = EntitlementManager(),
)

fun AppContainer(application: MileTrackApplication) = AppContainer(
    repository = application.repository,
    settingsRepository = application.settingsRepository,
)

val LocalAppContainer = compositionLocalOf<AppContainer> {
    error("AppContainer not provided")
}