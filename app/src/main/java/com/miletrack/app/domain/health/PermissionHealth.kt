package com.miletrack.app.domain.health

enum class HealthCheckId {
    BACKGROUND_LOCATION,
    PRECISE_LOCATION,
    ACTIVITY_RECOGNITION,
    NOTIFICATIONS,
    BATTERY_OPTIMIZATION,
    TRACKING_ENABLED,
    TRACKING_SERVICE,
    DEVICE_LOCATION,
    BACKUP_FOLDER,
}

enum class FixActionKind {
    OPEN_APP_SETTINGS,
    OPEN_LOCATION_SETTINGS,
    OPEN_NOTIFICATION_SETTINGS,
    REQUEST_BATTERY_EXEMPTION,
    REQUEST_RUNTIME_PERMISSIONS,
    ENABLE_TRACKING_IN_APP,
    START_TRACKING_SERVICE,
    CHOOSE_BACKUP_FOLDER,
    NONE,
}

data class PermissionHealthSnapshot(
    val backgroundLocationGranted: Boolean,
    val preciseLocationGranted: Boolean,
    val activityRecognitionGranted: Boolean,
    val notificationsGranted: Boolean,
    val notificationsApplicable: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val trackingEnabledInSettings: Boolean,
    val trackingServiceRunning: Boolean,
    val deviceLocationEnabled: Boolean,
    val backgroundLocationApplicable: Boolean = true,
    val backupFolderConfigured: Boolean = false,
    val backupFolderWritable: Boolean = true,
)

data class HealthCheckRow(
    val id: HealthCheckId,
    val title: String,
    val subtitle: String,
    val ok: Boolean,
    val fixLabel: String,
    val fixAction: FixActionKind,
)

data class PermissionHealthReport(
    val rows: List<HealthCheckRow>,
) {
    val allOk: Boolean get() = rows.all { it.ok }
    val failingCount: Int get() = rows.count { !it.ok }
}

object PermissionHealthEvaluator {
    fun evaluate(snapshot: PermissionHealthSnapshot): PermissionHealthReport {
        val rows = buildList {
            add(
                row(
                    id = HealthCheckId.BACKGROUND_LOCATION,
                    title = "Location: Allow all the time",
                    subtitle = if (snapshot.backgroundLocationApplicable) {
                        "Needed for automatic trips after you leave the app"
                    } else {
                        "Not required on this Android version"
                    },
                    ok = if (snapshot.backgroundLocationApplicable) {
                        snapshot.backgroundLocationGranted
                    } else {
                        snapshot.preciseLocationGranted
                    },
                    fixLabel = "Fix",
                    fix = FixActionKind.OPEN_APP_SETTINGS,
                ),
            )
            add(
                row(
                    HealthCheckId.PRECISE_LOCATION,
                    "Precise location",
                    "Required for accurate mileage",
                    snapshot.preciseLocationGranted,
                    "Fix",
                    FixActionKind.REQUEST_RUNTIME_PERMISSIONS,
                ),
            )
            add(
                row(
                    HealthCheckId.ACTIVITY_RECOGNITION,
                    "Physical activity",
                    "Detects when you enter a vehicle",
                    snapshot.activityRecognitionGranted,
                    "Fix",
                    FixActionKind.REQUEST_RUNTIME_PERMISSIONS,
                ),
            )
            add(
                row(
                    HealthCheckId.NOTIFICATIONS,
                    "Notifications",
                    if (snapshot.notificationsApplicable) {
                        "Trip classification prompts after each drive"
                    } else {
                        "Not required on this Android version"
                    },
                    ok = if (snapshot.notificationsApplicable) snapshot.notificationsGranted else true,
                    fixLabel = "Fix",
                    fix = FixActionKind.OPEN_NOTIFICATION_SETTINGS,
                ),
            )
            add(
                row(
                    HealthCheckId.BATTERY_OPTIMIZATION,
                    "Battery optimization off",
                    "Prevents the OS from stopping GPS tracking",
                    snapshot.batteryOptimizationIgnored,
                    "Fix",
                    FixActionKind.REQUEST_BATTERY_EXEMPTION,
                ),
            )
            add(
                row(
                    HealthCheckId.TRACKING_ENABLED,
                    "Background tracking enabled",
                    "LocalMiles records drives while you are not in the app",
                    snapshot.trackingEnabledInSettings,
                    "Enable",
                    FixActionKind.ENABLE_TRACKING_IN_APP,
                ),
            )
            add(
                row(
                    HealthCheckId.TRACKING_SERVICE,
                    "Tracking service running",
                    if (snapshot.trackingEnabledInSettings) {
                        "Foreground GPS service should stay active"
                    } else {
                        "Enable tracking first"
                    },
                    ok = if (snapshot.trackingEnabledInSettings) {
                        snapshot.trackingServiceRunning
                    } else {
                        true
                    },
                    fixLabel = "Start",
                    fix = FixActionKind.START_TRACKING_SERVICE,
                ),
            )
            add(
                row(
                    HealthCheckId.DEVICE_LOCATION,
                    "Device location on",
                    "Phone GPS / location master switch",
                    snapshot.deviceLocationEnabled,
                    "Fix",
                    FixActionKind.OPEN_LOCATION_SETTINGS,
                ),
            )
            if (snapshot.backupFolderConfigured) {
                add(
                    row(
                        HealthCheckId.BACKUP_FOLDER,
                        "Google Drive backup folder",
                        "Write access to your LocalMiles folder on Google Drive",
                        snapshot.backupFolderWritable,
                        "Re-select",
                        FixActionKind.CHOOSE_BACKUP_FOLDER,
                    ),
                )
            }
        }
        return PermissionHealthReport(rows)
    }

    fun regressions(
        previous: PermissionHealthSnapshot?,
        current: PermissionHealthSnapshot,
    ): List<HealthCheckId> {
        if (previous == null) return emptyList()
        val prev = evaluate(previous)
        val now = evaluate(current)
        return prev.rows.zip(now.rows)
            .filter { (old, new) -> old.id == new.id && old.ok && !new.ok }
            .map { it.second.id }
    }

    private fun row(
        id: HealthCheckId,
        title: String,
        subtitle: String,
        ok: Boolean,
        fixLabel: String,
        fix: FixActionKind,
    ) = HealthCheckRow(id, title, subtitle, ok, fixLabel, fix)
}