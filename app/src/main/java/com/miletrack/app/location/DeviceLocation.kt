package com.miletrack.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Location for phones with or without Google Play services. With Play services (most phones, and
 * GrapheneOS with sandboxed Google Play) it uses Google's fused location; without them (GrapheneOS
 * and other de-Googled phones) it uses Android's own GPS and network location directly.
 */
object DeviceLocation {
    @Volatile private var cachedPlay: Boolean? = null

    fun hasPlayServices(context: Context): Boolean = cachedPlay ?: runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context.applicationContext) == ConnectionResult.SUCCESS
    }.getOrDefault(false).also { cachedPlay = it }

    private fun granted(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun platformProviders(lm: LocationManager): List<String> =
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
            runCatching { lm.allProviders.contains(it) && lm.isProviderEnabled(it) }.getOrDefault(false)
        }

    /** A fresh fix within [timeoutMs], or null. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context, timeoutMs: Long = 8_000): Location? {
        if (!granted(context)) return null
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                if (hasPlayServices(context)) {
                    LocationServices.getFusedLocationProviderClient(context)
                        .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                        .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                } else {
                    val lm = context.getSystemService(LocationManager::class.java)
                    val provider = lm?.let { platformProviders(it).firstOrNull() }
                    if (lm == null || provider == null) {
                        cont.resume(null)
                    } else {
                        val cancel = android.os.CancellationSignal()
                        cont.invokeOnCancellation { cancel.cancel() }
                        LocationManagerCompat.getCurrentLocation(lm, provider, cancel, ContextCompat.getMainExecutor(context)) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    }
                }
            }
        }
    }

    /** The last location the phone knew, or null. */
    @SuppressLint("MissingPermission")
    suspend fun last(context: Context): Location? {
        if (!granted(context)) return null
        if (hasPlayServices(context)) {
            return withTimeoutOrNull(2_000) {
                suspendCancellableCoroutine { cont ->
                    LocationServices.getFusedLocationProviderClient(context).lastLocation
                        .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                }
            }
        }
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return platformProviders(lm).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** Current fix, else the last known one. */
    suspend fun best(context: Context): Location? = current(context) ?: last(context)
}

/** Continuous location updates for the tracking service, from fused location or Android's own GPS. */
class LocationFeed(private val context: Context, private val onLocation: (Location) -> Unit) {
    private val usePlay = DeviceLocation.hasPlayServices(context)
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(context) }
    private val lm by lazy { context.getSystemService(LocationManager::class.java) }
    private var active = false

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach(onLocation)
        }
    }
    private val platformListener = LocationListenerCompat { onLocation(it) }

    val sourceName: String get() = if (usePlay) "Google fused location" else "Android GPS (no Google Play services)"

    @SuppressLint("MissingPermission")
    fun start(intervalMs: Long, minIntervalMs: Long, minDistanceM: Float) {
        stop()
        if (usePlay) {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
                .setMinUpdateIntervalMillis(minIntervalMs)
                .setMinUpdateDistanceMeters(minDistanceM)
                .build()
            fused.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
        } else {
            val manager = lm ?: return
            val request = LocationRequestCompat.Builder(intervalMs)
                .setMinUpdateIntervalMillis(minIntervalMs)
                .setMinUpdateDistanceMeters(minDistanceM)
                .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
                .build()
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { runCatching { manager.allProviders.contains(it) }.getOrDefault(false) }
                .forEach { provider ->
                    runCatching {
                        LocationManagerCompat.requestLocationUpdates(manager, provider, request, platformListener, Looper.getMainLooper())
                    }
                }
        }
        active = true
    }

    fun stop() {
        if (!active) return
        if (usePlay) {
            fused.removeLocationUpdates(fusedCallback)
        } else {
            lm?.let { runCatching { LocationManagerCompat.removeUpdates(it, platformListener) } }
        }
        active = false
    }

    /** Asks for one fresh fix right now. */
    @SuppressLint("MissingPermission")
    fun freshFix() {
        if (usePlay) {
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc -> loc?.let(onLocation) }
        } else {
            val manager = lm ?: return
            val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) } ?: return
            LocationManagerCompat.getCurrentLocation(
                manager,
                provider,
                android.os.CancellationSignal(),
                ContextCompat.getMainExecutor(context),
            ) { loc -> loc?.let(onLocation) }
        }
    }
}
