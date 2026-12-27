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

/**
 * Continuous location updates for the tracking service.
 *
 * Google's fused location decides for itself whether to switch satellite GPS on, and on some phones
 * it doesn't (Dec 25 2026: a whole drive on Wi-Fi and cell guesses, with Starlink Wi-Fi in the car).
 * So while driving is likely this asks Android's GPS directly, which every phone with GPS must
 * honor, and keeps the combined location beside it as a backup.
 */
class LocationFeed(
    private val context: Context,
    /** Told when Android turns a request down, which otherwise looks just like a weak signal. */
    private val onProblem: (String) -> Unit = {},
    private val onLocation: (location: Location, satellite: Boolean) -> Unit,
) {
    private companion object {
        /** Often enough for turns and short stops; the time between lets some GPS chips rest. */
        const val DRIVING_INTERVAL_MILLIS = 5_000L
    }

    private val usePlay = DeviceLocation.hasPlayServices(context)
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(context) }
    private val lm by lazy { context.getSystemService(LocationManager::class.java) }
    private var active = false

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { onLocation(it, false) }
        }
    }
    private val gpsListener = LocationListenerCompat { onLocation(it, true) }
    private val networkListener = LocationListenerCompat { onLocation(it, false) }

    val sourceName: String get() = if (usePlay) "Google fused location" else "Android GPS (no Google Play services)"

    /**
     * GPS every 5 seconds plus the backup source: for driving, or finding out whether we are.
     * This is the only time satellite GPS is on (except on phones without Google Play services).
     */
    fun startDriving() {
        stop()
        active = true
        requestProvider(LocationManager.GPS_PROVIDER, DRIVING_INTERVAL_MILLIS, 0f, gpsListener)
        // No minimum distance: a parked car must look parked, not like lost GPS.
        requestBackup(Priority.PRIORITY_HIGH_ACCURACY, 10_000L, 0f)
    }

    /** Asks for satellite GPS afresh, for when it was asked for and never answered. */
    fun askSatellitesAgain() {
        if (!active) return
        lm?.let { runCatching { LocationManagerCompat.removeUpdates(it, gpsListener) } }
        requestProvider(LocationManager.GPS_PROVIDER, DRIVING_INTERVAL_MILLIS, 0f, gpsListener)
    }

    /**
     * Occasional low-power updates while nothing is happening, which is most of the day: they only
     * keep the likely start of the next trip fresh. Phones with a motion sensor need them less.
     */
    fun startIdle(hasMotionSensor: Boolean) {
        val intervalMs = if (hasMotionSensor) 60_000L else 20_000L
        stop()
        active = true
        if (!usePlay) requestProvider(LocationManager.GPS_PROVIDER, intervalMs, 15f, gpsListener)
        requestBackup(Priority.PRIORITY_BALANCED_POWER_ACCURACY, intervalMs, 15f)
    }

    @SuppressLint("MissingPermission")
    private fun requestBackup(priority: Int, intervalMs: Long, minDistanceM: Float) {
        if (!usePlay) {
            requestProvider(LocationManager.NETWORK_PROVIDER, intervalMs, minDistanceM, networkListener)
            return
        }
        val request = LocationRequest.Builder(priority, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .setMinUpdateDistanceMeters(minDistanceM)
            .build()
        runCatching { fused.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper()) }
    }

    /** Skips a provider the phone doesn't have; one that is switched off starts once it's on. */
    @SuppressLint("MissingPermission")
    private fun requestProvider(provider: String, intervalMs: Long, minDistanceM: Float, listener: LocationListenerCompat) {
        val manager = lm ?: return onProblem("no location manager")
        if (!runCatching { manager.allProviders.contains(provider) }.getOrDefault(false)) {
            return onProblem("this phone has no \"$provider\" source")
        }
        val request = LocationRequestCompat.Builder(intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .setMinUpdateDistanceMeters(minDistanceM)
            .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .build()
        runCatching {
            LocationManagerCompat.requestLocationUpdates(manager, provider, request, listener, Looper.getMainLooper())
        }.onFailure { onProblem("\"$provider\" request refused: ${it.javaClass.simpleName} ${it.message.orEmpty().take(120)}") }
    }

    fun stop() {
        if (!active) return
        if (usePlay) fused.removeLocationUpdates(fusedCallback)
        lm?.let { manager ->
            listOf(gpsListener, networkListener).forEach { listener ->
                runCatching { LocationManagerCompat.removeUpdates(manager, listener) }
            }
        }
        active = false
    }

    /** Asks for one fresh fix right now. */
    @SuppressLint("MissingPermission")
    fun freshFix() {
        if (usePlay) {
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc -> loc?.let { onLocation(it, false) } }
        } else {
            val manager = lm ?: return
            val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) } ?: return
            LocationManagerCompat.getCurrentLocation(
                manager,
                provider,
                android.os.CancellationSignal(),
                ContextCompat.getMainExecutor(context),
            ) { loc -> loc?.let { onLocation(it, provider == LocationManager.GPS_PROVIDER) } }
        }
    }
}
