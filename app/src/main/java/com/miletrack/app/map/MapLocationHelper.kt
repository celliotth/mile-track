package com.miletrack.app.map

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.miletrack.app.location.DeviceLocation
import org.osmdroid.util.GeoPoint

object MapLocationHelper {
    /**
     * The phone's last known spot, straight from Android's location providers. Returns at once,
     * so it is safe while drawing a screen. (Waiting on Google's fused location here froze the
     * Places tab: its answer is delivered on the main thread, which the wait itself was blocking.)
     */
    fun lastKnownGeoPointNow(context: Context): GeoPoint? = runCatching {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return@runCatching null
        val lm = context.getSystemService(LocationManager::class.java) ?: return@runCatching null
        @Suppress("MissingPermission")
        lm.getProviders(true)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
            ?.let { GeoPoint(it.latitude, it.longitude) }
    }.getOrNull()

    suspend fun lastKnownGeoPoint(context: Context): GeoPoint? =
        DeviceLocation.last(context)?.let { GeoPoint(it.latitude, it.longitude) }
}
