package com.miletrack.app.tracking

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ActivityCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.detection.CompletedDrive
import com.miletrack.app.domain.detection.DriveDetectionEngine
import com.miletrack.app.domain.detection.GpsSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class DriveTrackingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var detectionEngine: DriveDetectionEngine
    private var updatesActive = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (location in result.locations) {
                val sample = GpsSample(
                    timestampMillis = location.time,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    speedMetersPerSecond = location.speed.coerceAtLeast(0f),
                    accuracyMeters = location.accuracy,
                    inVehicle = vehicleHint.get(),
                )
                val completed = detectionEngine.onSample(sample)
                if (completed != null) {
                    scope.launch { persistDrive(completed) }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceRunning.set(true)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        detectionEngine = DriveDetectionEngine()
        TrackingNotificationHelper.ensureChannels(this)
        scope.launch {
            val settings = (application as MileTrackApplication).settingsRepository.settings.first()
            detectionEngine.stopTimeoutMillis = settings.stopTimeoutMinutes * 60_000L
        }
        registerActivityTransitions()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getBooleanExtra(EXTRA_IN_VEHICLE, false)?.let { vehicleHint.set(it) }
        val notification = TrackingNotificationHelper.buildTrackingNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                TrackingNotificationHelper.NOTIFICATION_TRACKING,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(TrackingNotificationHelper.NOTIFICATION_TRACKING, notification)
        }
        refreshLocationUpdates()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        fusedClient.removeLocationUpdates(locationCallback)
        updatesActive = false
        serviceRunning.set(false)
        super.onDestroy()
    }

    private fun registerActivityTransitions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val transitions = listOf(
            ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build(),
            ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                .build(),
        )
        val request = ActivityTransitionRequest(transitions)
        ActivityRecognition.getClient(this)
            .requestActivityTransitionUpdates(request, ActivityTransitionReceiver.pendingIntent(this))
    }

    private fun refreshLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (updatesActive) {
            fusedClient.removeLocationUpdates(locationCallback)
        }
        val drivingLikely = vehicleHint.get() || detectionEngine.phase != com.miletrack.app.domain.detection.DetectionPhase.IDLE
        val request = if (drivingLikely) {
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
                .setMinUpdateIntervalMillis(3_000L)
                .setMinUpdateDistanceMeters(10f)
                .build()
        } else {
            LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 60_000L)
                .setMinUpdateIntervalMillis(30_000L)
                .setMinUpdateDistanceMeters(25f)
                .build()
        }
        fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        updatesActive = true
    }

    private suspend fun persistDrive(completed: CompletedDrive) {
        val app = application as MileTrackApplication
        val settings = app.settingsRepository.settings.first()
        val id = app.repository.saveCompletedDrive(completed)
        TrackingNotificationHelper.showDriveComplete(
            this,
            id,
            completed.distanceMiles,
            settings.useMetric,
        )
        vehicleHint.set(false)
        refreshLocationUpdates()
    }

    companion object {
        private const val EXTRA_IN_VEHICLE = "in_vehicle"
        private val vehicleHint = AtomicBoolean(false)
        private val serviceRunning = AtomicBoolean(false)

        fun isRunning(): Boolean = serviceRunning.get()

        fun start(context: Context) {
            val intent = Intent(context, DriveTrackingService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun notifyVehicleTransition(context: Context, inVehicle: Boolean) {
            vehicleHint.set(inVehicle)
            val intent = Intent(context, DriveTrackingService::class.java)
            intent.putExtra(EXTRA_IN_VEHICLE, inVehicle)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}