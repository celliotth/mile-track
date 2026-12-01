package com.miletrack.app.map

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.suspendCancellableCoroutine
import org.osmdroid.util.GeoPoint
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

object MapLocationHelper {
    fun lastKnownGeoPointBlocking(context: Context): GeoPoint? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val fused = LocationServices.getFusedLocationProviderClient(context)
        return try {
            val loc = Tasks.await(fused.lastLocation, 2, TimeUnit.SECONDS)
            loc?.let { GeoPoint(it.latitude, it.longitude) }
        } catch (_: Exception) {
            null
        }
    }
    suspend fun lastKnownGeoPoint(context: Context): GeoPoint? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val fused = LocationServices.getFusedLocationProviderClient(context)
        return suspendCancellableCoroutine { cont ->
            fused.lastLocation
                .addOnSuccessListener { loc ->
                    cont.resume(
                        loc?.let { GeoPoint(it.latitude, it.longitude) },
                    )
                }
                .addOnFailureListener { cont.resume(null) }
        }
    }
}