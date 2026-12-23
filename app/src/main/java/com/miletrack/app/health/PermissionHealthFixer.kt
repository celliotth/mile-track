package com.miletrack.app.health

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.miletrack.app.BuildConfig
import com.miletrack.app.domain.health.FixActionKind
import com.miletrack.app.tracking.DriveTrackingService

object PermissionHealthFixer {
    fun apply(context: Context, action: FixActionKind, requestPermissions: () -> Unit) {
        when (action) {
            FixActionKind.OPEN_APP_SETTINGS -> openAppSettings(context)
            FixActionKind.OPEN_LOCATION_SETTINGS -> {
                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            FixActionKind.OPEN_NOTIFICATION_SETTINGS -> openNotificationSettings(context)
            FixActionKind.REQUEST_BATTERY_EXEMPTION -> {
                // The Play build has no REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, so it opens Android's
                // battery optimization list, where the user picks MileTrack > Don't optimize.
                val intent = if (BuildConfig.SIDELOAD) {
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                } else {
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                }
                context.startActivity(intent)
            }
            FixActionKind.REQUEST_RUNTIME_PERMISSIONS -> requestPermissions()
            FixActionKind.ENABLE_TRACKING_IN_APP -> {
                /* handled by caller with settings toggle */
            }
            FixActionKind.START_TRACKING_SERVICE -> DriveTrackingService.start(context)
            FixActionKind.CHOOSE_BACKUP_FOLDER -> {
                /* launched from MainActivity */
            }
            FixActionKind.NONE -> Unit
        }
    }

    fun openAppSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }

    private fun openNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        }
        context.startActivity(intent)
    }

    /**
     * Foreground permissions, asked for together. Background location is asked for separately
     * afterwards ([needsBackgroundLocation]): Android 11+ ignores a request that mixes the two, and
     * Google Play wants its own disclosure shown first.
     */
    fun runtimePermissionBatch(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACTIVITY_RECOGNITION,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list.toTypedArray()
    }

    fun hasForegroundLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** True when physical activity (Android 10+) still needs asking for. */
    fun needsActivityRecognition(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) !=
            PackageManager.PERMISSION_GRANTED

    /** True when foreground location is granted but "Allow all the time" is not (Android 10+). */
    fun needsBackgroundLocation(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            hasForegroundLocation(context) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
}
