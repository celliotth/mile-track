package com.miletrack.app.health

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.miletrack.app.domain.health.PermissionHealthSnapshot
import com.miletrack.app.tracking.DriveTrackingService

class PermissionHealthProbe(private val context: Context) {
    fun snapshot(trackingEnabledInSettings: Boolean): PermissionHealthSnapshot {
        val notificationsApplicable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val backgroundApplicable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        return PermissionHealthSnapshot(
            backgroundLocationGranted = has(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            preciseLocationGranted = has(Manifest.permission.ACCESS_FINE_LOCATION),
            activityRecognitionGranted = has(Manifest.permission.ACTIVITY_RECOGNITION),
            notificationsGranted = if (notificationsApplicable) {
                has(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                true
            },
            notificationsApplicable = notificationsApplicable,
            batteryOptimizationIgnored = isBatteryOptimizationIgnored(),
            trackingEnabledInSettings = trackingEnabledInSettings,
            trackingServiceRunning = DriveTrackingService.isRunning(),
            deviceLocationEnabled = isDeviceLocationOn(),
            backgroundLocationApplicable = backgroundApplicable,
        )
    }

    private fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun isBatteryOptimizationIgnored(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    private fun isDeviceLocationOn(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }
}