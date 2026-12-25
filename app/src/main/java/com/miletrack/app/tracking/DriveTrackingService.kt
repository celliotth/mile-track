package com.miletrack.app.tracking

import android.Manifest
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.location.GnssStatus
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ActivityCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.detection.CompletedDrive
import com.miletrack.app.domain.detection.DetectionPhase
import com.miletrack.app.domain.detection.DriveDetectionEngine
import com.miletrack.app.domain.detection.GpsSample
import com.miletrack.app.domain.model.DriveCategory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DriveTrackingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var locationFeed: com.miletrack.app.location.LocationFeed
    private lateinit var detectionEngine: DriveDetectionEngine
    private lateinit var detectionLog: DetectionLogRepository
    private var updatesActive = false
    private var fastUpdates = false

    // What the current GPS probe has seen, for the detection log.
    private var probeFixes = 0
    private var probeFixesWithSpeed = 0
    private var probeBestAccuracy = Float.MAX_VALUE
    private var useMetric = false

    @Volatile
    private var passengerOn = false
    private var lastForegroundUpdateMillis = 0L
    private var lastKnownSample: GpsSample? = null
    private lateinit var activeStore: ActiveDriveStore
    private var lastSnapshotSaveMillis = 0L
    private val savesInFlight = AtomicInteger(0)

    /** Bluetooth MAC addresses of the user's car(s), from Settings. */
    @Volatile
    private var carAddresses: Set<String> = emptySet()

    @Volatile
    private var carConnected = false

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(
                intent,
                BluetoothDevice.EXTRA_DEVICE,
                BluetoothDevice::class.java,
            ) ?: return
            val address = runCatching { device.address }.getOrNull() ?: return
            if (address !in carAddresses) return
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> onCarConnected()
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> onCarDisconnected()
            }
        }
    }

    /** Once a minute: end drives whose car has been parked with no GPS fixes, and save progress. */
    private val tick = object : Runnable {
        override fun run() {
            if (detectionEngine.phase != DetectionPhase.IDLE) {
                val completed = detectionEngine.checkTimeout(System.currentTimeMillis())
                if (completed != null) {
                    scope.launch { detectionLog.append("Drive ended: parked with no GPS fixes") }
                    onPhaseChanged()
                    savePersisted(completed)
                } else {
                    persistActiveState(force = true)
                }
            }
            mainHandler.postDelayed(this, TICK_MILLIS)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var sensorManager: SensorManager? = null
    private var significantMotionSensor: Sensor? = null
    @Volatile
    private var motionArmed = false

    /** While now < this, GPS runs at driving rate because the phone just started moving. */
    @Volatile
    private var probeUntilMillis = 0L

    private val motionListener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            motionArmed = false // one-shot: Android disarms it after each trigger
            onSignificantMotion()
        }
    }

    private val probeEnded = Runnable {
        probeUntilMillis = 0L
        val summary = if (probeFixes == 0) {
            "no fixes"
        } else {
            "$probeFixes fixes, $probeFixesWithSpeed with speed, best ±${probeBestAccuracy.toInt()} m"
        } + "; ${gpsConditions()}"
        if (detectionEngine.phase == DetectionPhase.IDLE) {
            scope.launch { detectionLog.append("GPS probe ended, no drive: $summary") }
        }
        refreshLocationUpdates()
        armSignificantMotion()
    }

    // Satellite reception, only for the detection log: tells a weak signal from GPS being off.
    private var satellitesSeen = 0
    private var satellitesUsed = 0
    @Volatile
    private var satelliteStatusMillis = 0L
    private var watchingSatellites = false
    private val satelliteCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            satellitesSeen = status.satelliteCount
            satellitesUsed = (0 until status.satelliteCount).count { status.usedInFix(it) }
            satelliteStatusMillis = System.currentTimeMillis()
        }
    }

    private fun watchSatellites() {
        if (watchingSatellites) return
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        // Passive: this never turns GPS on by itself.
        watchingSatellites = runCatching {
            getSystemService(LocationManager::class.java)?.registerGnssStatusCallback(satelliteCallback, mainHandler) == true
        }.getOrDefault(false)
    }

    /** e.g. "satellites 4 of 21, Battery Saver on, battery optimized". */
    private fun gpsConditions(): String {
        val power = getSystemService(PowerManager::class.java)
        val fresh = System.currentTimeMillis() - satelliteStatusMillis < SATELLITE_STATUS_FRESH_MILLIS
        return listOfNotNull(
            if (fresh) "satellites $satellitesUsed of $satellitesSeen" else "satellite GPS not running",
            "Battery Saver on".takeIf { power?.isPowerSaveMode == true },
            "battery optimized".takeIf { power?.isIgnoringBatteryOptimizations(packageName) == false },
        ).joinToString(", ")
    }

    private fun handleLocation(location: Location) {
        // A cached fix from getCurrentLocation can be older than one already processed.
        val last = lastKnownSample
        if (last != null && location.time <= last.timestampMillis) return
        val sample = GpsSample(
            timestampMillis = location.time,
            latitude = location.latitude,
            longitude = location.longitude,
            speedMetersPerSecond = location.speed.coerceAtLeast(0f),
            accuracyMeters = location.accuracy,
            inVehicle = vehicleHintOrNull(),
            hasSpeed = location.hasSpeed(),
        )
        lastKnownSample = sample
        probeFixes++
        if (location.hasSpeed()) probeFixesWithSpeed++
        probeBestAccuracy = minOf(probeBestAccuracy, location.accuracy)
        val previousPhase = detectionEngine.phase
        val completed = detectionEngine.onSample(sample)
        if (previousPhase != detectionEngine.phase) {
            val newPhase = detectionEngine.phase.name
            val conditions = gpsConditions()
            scope.launch {
                val speed = if (location.hasSpeed()) "%.0f mph".format(location.speed * 2.23694f) else "no speed"
                detectionLog.append("GPS phase ${previousPhase.name} → $newPhase ($speed, ±${location.accuracy.toInt()} m; $conditions)")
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
            savePersisted(completed)
        } else {
            persistActiveState(force = previousPhase != detectionEngine.phase)
        }
    }

    /** Saves a finished drive; the on-disk active-drive copy is kept until the DB write succeeds. */
    private fun savePersisted(completed: CompletedDrive) {
        savesInFlight.incrementAndGet()
        scope.launch {
            try {
                persistDrive(completed)
            } finally {
                savesInFlight.decrementAndGet()
                mainHandler.post { persistActiveState(force = true) }
            }
        }
    }

    private fun persistActiveState(force: Boolean) {
        val snapshot = detectionEngine.snapshot()
        if (snapshot == null) {
            if (savesInFlight.get() == 0) activeStore.clear()
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastSnapshotSaveMillis < SNAPSHOT_INTERVAL_MILLIS) return
        lastSnapshotSaveMillis = now
        activeStore.save(snapshot)
    }

    override fun onCreate() {
        super.onCreate()
        serviceRunning.set(true)
        locationFeed = com.miletrack.app.location.LocationFeed(this) { handleLocation(it) }
        detectionEngine = DriveDetectionEngine()
        detectionLog = DetectionLogRepository(this)
        activeStore = ActiveDriveStore(this)
        TrackingNotificationHelper.ensureChannels(this)
        // If Android killed us mid-drive, pick the drive back up (or finish it if it's stale).
        activeStore.load()?.let { snapshot ->
            detectionEngine.restore(snapshot)
            lastKnownSample = snapshot.lastSample
            ActiveDriveMonitor.updateDistance(
                detectionEngine.activeDistanceMiles(),
                snapshot.driveStart.timestampMillis,
            )
            scope.launch {
                detectionLog.append("Resumed drive in progress (${"%.2f".format(detectionEngine.activeDistanceMiles())} mi)")
            }
        }
        scope.launch {
            (application as MileTrackApplication).settingsRepository.settings.collect { settings ->
                detectionEngine.stopTimeoutMillis = com.miletrack.app.domain.model.StopTimeout.toMillis(settings.stopTimeoutMinutes)
                useMetric = settings.useMetric
                carAddresses = settings.carBluetoothAddresses
                val on = settings.passenger.isOn(System.currentTimeMillis())
                if (on != passengerOn) {
                    passengerOn = on
                    mainHandler.post { if (detectionEngine.phase != DetectionPhase.IDLE) maybeRefreshForegroundNotification(force = true) }
                }
            }
        }
        mainHandler.postDelayed(tick, FIRST_TICK_MILLIS)
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            },
            // ACL broadcasts are protected (only the system can send them), so exporting is safe.
            ContextCompat.RECEIVER_EXPORTED,
        )
        registerActivityTransitions()
        sensorManager = getSystemService(SensorManager::class.java)
        significantMotionSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
        if (significantMotionSensor == null) {
            scope.launch { detectionLog.append("No significant-motion sensor; relying on AR + GPS only") }
        }
        armSignificantMotion()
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
        refreshLocationUpdates(restart = true)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mainHandler.removeCallbacks(probeEnded)
        mainHandler.removeCallbacks(tick)
        runCatching { unregisterReceiver(bluetoothReceiver) }
        persistActiveState(force = true)
        if (motionArmed) {
            significantMotionSensor?.let { sensorManager?.cancelTriggerSensor(motionListener, it) }
            motionArmed = false
        }
        locationFeed.stop()
        if (watchingSatellites) {
            runCatching { getSystemService(LocationManager::class.java)?.unregisterGnssStatusCallback(satelliteCallback) }
            watchingSatellites = false
        }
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
                passenger = passengerOn,
            )
        }

    private fun maybeRefreshForegroundNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastForegroundUpdateMillis < 20_000L) return
        lastForegroundUpdateMillis = now
        promoteForeground()
    }

    private fun registerActivityTransitions() {
        if (!com.miletrack.app.location.DeviceLocation.hasPlayServices(this)) {
            // No Google Play services (e.g. GrapheneOS): trips are found by motion sensor, GPS and car Bluetooth.
            scope.launch { detectionLog.append("No Google Play services: using ${locationFeed.sourceName} and the motion sensor") }
            return
        }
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

    /**
     * Starts GPS at the rate the current state needs. A running request at that rate is left alone:
     * restarting it on every short stop made the phone find itself again, often with a rough fix
     * that has no speed, which looked like another stop.
     */
    private fun refreshLocationUpdates(restart: Boolean = false) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val drivingLikely = carConnected ||
            vehicleHintKnown.get() && vehicleInVehicle.get() ||
            detectionEngine.phase != DetectionPhase.IDLE ||
            System.currentTimeMillis() < probeUntilMillis
        watchSatellites()
        if (updatesActive && !restart && drivingLikely == fastUpdates) return
        if (updatesActive) locationFeed.stop()
        fastUpdates = drivingLikely
        if (drivingLikely) {
            // About as often as a navigation app. On a Dec 25 drive the 5 s request returned rough
            // fixes while Google Maps kept up; that the rate is why is a guess the log can test.
            locationFeed.start(intervalMs = 2_000L, minIntervalMs = 1_000L, minDistanceM = 10f)
        } else {
            locationFeed.start(intervalMs = 20_000L, minIntervalMs = 10_000L, minDistanceM = 15f)
        }
        updatesActive = true
    }

    /**
     * Arms the significant-motion sensor: a low-power, accelerometer-based hardware trigger that
     * fires when the phone starts moving in a sustained way (walking to the car, pulling out).
     * It is far quicker than Activity Recognition's IN_VEHICLE transition, which can lag minutes.
     */
    private fun armSignificantMotion() {
        val sensor = significantMotionSensor ?: return
        if (motionArmed) return
        motionArmed = sensorManager?.requestTriggerSensor(motionListener, sensor) == true
    }

    /**
     * Phone started moving: run GPS at driving rate for a few minutes so a drive is detected
     * within seconds of reaching speed, and grab a fresh fix right now so the trip's start point
     * is where the car actually was rather than wherever detection finally kicked in.
     */
    private fun onSignificantMotion() {
        // Mid-drive motion is expected; stay disarmed until the drive ends (onPhaseChanged re-arms).
        if (detectionEngine.phase != DetectionPhase.IDLE) return
        scope.launch { detectionLog.append("Significant motion → fast GPS probe") }
        probeFixes = 0
        probeFixesWithSpeed = 0
        probeBestAccuracy = Float.MAX_VALUE
        probeUntilMillis = System.currentTimeMillis() + MOTION_PROBE_MILLIS
        mainHandler.removeCallbacks(probeEnded)
        mainHandler.postDelayed(probeEnded, MOTION_PROBE_MILLIS)
        refreshLocationUpdates()
        requestFreshFix()
    }

    private fun requestFreshFix() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        locationFeed.freshFix()
    }

    private fun onCarConnected() {
        carConnected = true
        scope.launch { detectionLog.append("Car Bluetooth connected → starting trip") }
        refreshLocationUpdates()
        requestFreshFix()
    }

    private fun onCarDisconnected() {
        carConnected = false
        val completed = detectionEngine.forceCompleteAtLastFix(System.currentTimeMillis())
        scope.launch {
            detectionLog.append(
                if (completed != null) {
                    "Car Bluetooth disconnected → trip ended (${"%.2f".format(completed.distanceMiles)} mi)"
                } else {
                    "Car Bluetooth disconnected"
                },
            )
        }
        onPhaseChanged()
        if (completed != null) savePersisted(completed)
    }

    private fun onPhaseChanged() {
        if (detectionEngine.phase == DetectionPhase.IDLE) {
            ActiveDriveMonitor.clear()
            lastForegroundUpdateMillis = 0L
            probeUntilMillis = 0L
            mainHandler.removeCallbacks(probeEnded)
            armSignificantMotion()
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
        if (completed != null) {
            scope.launch { detectionLog.append("Manual end drive (${"%.2f".format(completed.distanceMiles)} mi)") }
            onPhaseChanged()
            savePersisted(completed)
        } else {
            scope.launch { detectionLog.append("Manual end drive: no trip to save") }
            detectionEngine.discardActiveTrip()
            onPhaseChanged()
            persistActiveState(force = true)
        }
    }

    private fun discardActiveDriveFromAction() {
        scope.launch {
            detectionLog.append("Discarded active trip (not a drive)")
        }
        detectionEngine.discardActiveTrip()
        onPhaseChanged()
        persistActiveState(force = true)
    }

    private suspend fun persistDrive(completed: CompletedDrive) {
        val app = application as MileTrackApplication
        val settings = app.settingsRepository.settings.first()
        useMetric = settings.useMetric
        if (settings.passenger.shouldDiscard(completed.startTimeMillis, completed.endTimeMillis)) {
            // Riding as a passenger: this trip isn't the user's mileage, so it isn't saved.
            if (settings.passenger.oneRide) {
                app.settingsRepository.update { it.copy(passenger = com.miletrack.app.domain.passenger.PassengerState.OFF) }
            }
            detectionLog.append("Passenger mode: trip not saved (${"%.2f".format(completed.distanceMiles)} mi)")
            mainHandler.post { onPhaseChanged() }
            return
        }
        val saved = app.repository.saveCompletedDrive(completed)
        if (saved.joinedPrevious) {
            detectionLog.append("Joined onto previous trip after a short stop (now ${"%.2f".format(saved.distanceMiles)} mi)")
        }
        if (saved.joinedPrevious && saved.category != DriveCategory.UNCLASSIFIED) {
            // Already classified; the updated trip doesn't need asking about again.
            TrackingNotificationHelper.dismissDriveComplete(this, saved.id)
        } else {
            // Same drive id → replaces the earlier prompt with the combined distance.
            // A trip a rule already sorted gets a "saved as …" note instead of the classify buttons.
            TrackingNotificationHelper.showDriveComplete(this, saved.id, saved.distanceMiles, settings.useMetric, saved.category)
        }
        mainHandler.post { onPhaseChanged() }
    }

    private fun vehicleHintOrNull(): Boolean? = when {
        carConnected -> true
        vehicleHintKnown.get() -> vehicleInVehicle.get()
        else -> null
    }

    private fun setVehicleHint(inVehicle: Boolean) {
        vehicleInVehicle.set(inVehicle)
        vehicleHintKnown.set(true)
        refreshLocationUpdates()
    }

    companion object {
        private const val EXTRA_IN_VEHICLE = "in_vehicle"
        private const val MOTION_PROBE_MILLIS = 3 * 60_000L
        private const val SATELLITE_STATUS_FRESH_MILLIS = 30_000L
        private const val TICK_MILLIS = 60_000L
        private const val FIRST_TICK_MILLIS = 5_000L
        private const val SNAPSHOT_INTERVAL_MILLIS = 15_000L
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