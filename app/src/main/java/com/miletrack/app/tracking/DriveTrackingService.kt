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
import com.miletrack.app.domain.detection.DetectionPhase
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
    private lateinit var detectionLog: DetectionLogRepository
    private var updatesActive = false
    private var useMetric = false
    private var lastForegroundUpdateMillis = 0L
  private var lastKnownSample: GpsSample? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (location in result.locations) {
                val sample = GpsSample(
                    timestampMillis = location.time,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    speedMetersPerSecond = location.speed.coerceAtLeast(0f),
                    accuracyMeters = location.accuracy,
                    inVehicle = vehicleHintOrNull(),
                )
                lastKnownSample = sample
                val previousPhase = detectionEngine.phase
                val completed = detectionEngine.onSample(sample)
                if (previousPhase != detectionEngine.phase) {
                    scope.launch {
                        detectionLog.append("GPS phase ${previousPhase.name} → ${detectionEngine.phase.name}")
                    }
                    onPhaseChanged()
                }
                if (detectionEngine.phase != DetectionPhase.IDLE) {
                    ActiveDriveMonitor.updateDistance(
                        detectionEngine.activeDistanceMiles(),
                        detectionEngine.activeStartTimeMillis() ?: sample.timestampMillis,
                    )
                    maybeRefreshForegroundNotification(force = false)
                }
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
        detectionLog = DetectionLogRepository(this)
        TrackingNotificationHelper.ensureChannels(this)
        scope.launch {
            val settings = (application as MileTrackApplication).settingsRepository.settings.first()
            detectionEngine.stopTimeoutMillis = settings.stopTimeoutMinutes * 60_000L
            useMetric = settings.useMetric
        }
        registerActivityTransitions()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END_ACTIVE_DRIVE -> endActiveDriveFromAction()
            ACTION_DISCARD_ACTIVE_DRIVE -> discardActiveDriveFromAction()
            ACTION_REREGISTER_AR -> registerActivityTransitions()
        }
        if (intent?.hasExtra(EXTRA_IN_VEHICLE) == true) {
            setVehicleHint(intent.getBooleanExtra(EXTRA_IN_VEHICLE, false))
        }
        promoteForeground()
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

    private fun promoteForeground() {
        val notification = buildForegroundNotification()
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
    }

    private fun buildForegroundNotification() =
        if (detectionEngine.phase == DetectionPhase.IDLE) {
            TrackingNotificationHelper.buildMonitoringNotification(this)
        } else {
            val start = detectionEngine.activeStartTimeMillis() ?: System.currentTimeMillis()
            val elapsed = System.currentTimeMillis() - start
            TrackingNotificationHelper.buildDriveInProgressNotification(
                this,
                detectionEngine.activeDistanceMiles(),
                useMetric,
                start,
                elapsed,
            )
        }

    private fun maybeRefreshForegroundNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastForegroundUpdateMillis < 20_000L) return
        lastForegroundUpdateMillis = now
        promoteForeground()
    }

    private fun registerActivityTransitions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            scope.launch { detectionLog.append("AR registration skipped: no ACTIVITY_RECOGNITION") }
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
            .addOnSuccessListener {
                scope.launch { detectionLog.append("AR transition updates registered") }
            }
            .addOnFailureListener { e ->
                scope.launch { detectionLog.append("AR registration failed: ${e.message}") }
            }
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
        val drivingLikely = vehicleHintKnown.get() && vehicleInVehicle.get() ||
            detectionEngine.phase != DetectionPhase.IDLE
        val request = if (drivingLikely) {
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
                .setMinUpdateIntervalMillis(3_000L)
                .setMinUpdateDistanceMeters(10f)
                .build()
        } else {
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 20_000L)
                .setMinUpdateIntervalMillis(10_000L)
                .setMinUpdateDistanceMeters(15f)
                .build()
        }
        fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        updatesActive = true
    }

    private fun onPhaseChanged() {
        if (detectionEngine.phase == DetectionPhase.IDLE) {
            ActiveDriveMonitor.clear()
            lastForegroundUpdateMillis = 0L
        }
        refreshLocationUpdates()
        promoteForeground()
    }

    private fun endActiveDriveFromAction() {
        val sample = lastKnownSample ?: GpsSample(
            System.currentTimeMillis(),
            0.0,
            0.0,
            0f,
            50f,
            vehicleHintOrNull(),
        )
        val completed = detectionEngine.forceCompleteNow(sample)
        scope.launch {
            if (completed != null) {
                detectionLog.append("Manual end drive (${"%.2f".format(completed.distanceMiles)} mi)")
                persistDrive(completed)
            } else {
                detectionLog.append("Manual end drive: no trip to save")
                detectionEngine.discardActiveTrip()
                onPhaseChanged()
            }
        }
    }

    private fun discardActiveDriveFromAction() {
        scope.launch {
            detectionLog.append("Discarded active trip (not a drive)")
        }
        detectionEngine.discardActiveTrip()
        onPhaseChanged()
    }

    private suspend fun persistDrive(completed: CompletedDrive) {
        val app = application as MileTrackApplication
        val settings = app.settingsRepository.settings.first()
        useMetric = settings.useMetric
        val id = app.repository.saveCompletedDrive(completed)
        TrackingNotificationHelper.showDriveComplete(
            this,
            id,
            completed.distanceMiles,
            settings.useMetric,
        )
        onPhaseChanged()
    }

    private fun vehicleHintOrNull(): Boolean? =
        if (vehicleHintKnown.get()) vehicleInVehicle.get() else null

    private fun setVehicleHint(inVehicle: Boolean) {
        vehicleInVehicle.set(inVehicle)
        vehicleHintKnown.set(true)
        refreshLocationUpdates()
    }

    companion object {
        private const val EXTRA_IN_VEHICLE = "in_vehicle"
        private const val ACTION_END_ACTIVE_DRIVE = "com.miletrack.app.action.END_ACTIVE_DRIVE"
        private const val ACTION_DISCARD_ACTIVE_DRIVE = "com.miletrack.app.action.DISCARD_ACTIVE_DRIVE"
        private const val ACTION_REREGISTER_AR = "com.miletrack.app.action.REREGISTER_AR"

        private val vehicleHintKnown = AtomicBoolean(false)
        private val vehicleInVehicle = AtomicBoolean(false)
        private val serviceRunning = AtomicBoolean(false)

        fun isRunning(): Boolean = serviceRunning.get()

        fun start(context: Context) {
            val intent = Intent(context, DriveTrackingService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DriveTrackingService::class.java))
        }

        fun notifyVehicleTransition(context: Context, inVehicle: Boolean) {
            vehicleInVehicle.set(inVehicle)
            vehicleHintKnown.set(true)
            val intent = Intent(context, DriveTrackingService::class.java)
            intent.putExtra(EXTRA_IN_VEHICLE, inVehicle)
            ContextCompat.startForegroundService(context, intent)
        }

        fun rereregisterActivityRecognition(context: Context) {
            val intent = Intent(context, DriveTrackingService::class.java).apply {
                action = ACTION_REREGISTER_AR
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun requestEndActiveDrive(context: Context) {
            val intent = Intent(context, DriveTrackingService::class.java).apply {
                action = ACTION_END_ACTIVE_DRIVE
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun requestDiscardActiveDrive(context: Context) {
            val intent = Intent(context, DriveTrackingService::class.java).apply {
                action = ACTION_DISCARD_ACTIVE_DRIVE
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}