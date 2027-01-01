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
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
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
import android.os.SystemClock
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
import com.miletrack.app.domain.detection.FixSelector
import com.miletrack.app.domain.detection.GpsSample
import com.miletrack.app.domain.detection.MoveWatch
import com.miletrack.app.domain.detection.RideShake
import com.miletrack.app.domain.detection.SatelliteWatch
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.LiveCategory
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
    private var probeSatelliteFixes = 0
    private var probeTopSpeed = 0f
    private var lastFixMillis = 0L
    private var probeBestAccuracy = Float.MAX_VALUE
    private var useMetric = false

    @Volatile
    private var passengerOn = false
    private var lastForegroundUpdateMillis = 0L
    private var lastKnownSample: GpsSample? = null
    private val fixSelector = FixSelector()

    /** Watches idle fixes, to notice the phone has moved on phones whose motion sensor misses it. */
    private val moveWatch = MoveWatch()
    private var vehicleHintMillis = 0L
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
            checkSatellites()
            updateShakeSensor()
            if (detectionEngine.phase != DetectionPhase.IDLE) {
                val completed = detectionEngine.checkTimeout(System.currentTimeMillis())
                if (completed != null) {
                    scope.launch { detectionLog.append("Drive ended: parked with no GPS fixes") }
                    onPhaseChanged()
                    savePersisted(completed)
                } else {
                    logMotionHold()
                    persistActiveState(force = true)
                    // Updates can stop for good, e.g. when Google Play services updates itself.
                    if (System.currentTimeMillis() - lastFixMillis > FEED_SILENT_MILLIS) {
                        scope.launch { detectionLog.append("No location for a while: asking again") }
                        lastFixMillis = System.currentTimeMillis()
                        refreshLocationUpdates(restart = true)
                    }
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

    // Shaking like in a moving car, felt only during a drive while satellite GPS is missing.
    private val rideShake = RideShake()
    private var feelingShake = false
    private var motionHoldLogged = false
    private var lastSatelliteFixMillis = 0L // elapsedRealtime
    private val shakeListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!feelingShake) return
            val atMillis = event.timestamp / 1_000_000
            val motion = rideShake.add(atMillis, event.values[0], event.values[1], event.values[2]) ?: return
            // Readings arrive in batches, so use when they were taken.
            val age = (SystemClock.elapsedRealtime() - atMillis).coerceAtLeast(0L)
            detectionEngine.onMotion(motion, System.currentTimeMillis() - age)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun updateShakeSensor() {
        val needed = detectionEngine.phase != DetectionPhase.IDLE &&
            SystemClock.elapsedRealtime() - lastSatelliteFixMillis > NO_SATELLITE_MILLIS
        if (needed == feelingShake) return
        if (!needed) {
            stopFeelingShake()
            return
        }
        // The wake-up kind, where there is one, keeps its readings while the phone sleeps.
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return // No accelerometer: the drive goes by GPS and Wi-Fi/cell fixes alone.
        rideShake.reset()
        feelingShake = sensorManager?.registerListener(
            shakeListener, sensor, SHAKE_SAMPLE_MICROS, SHAKE_BATCH_MICROS, mainHandler,
        ) == true
        if (feelingShake) detectionEngine.onMotionStarted(System.currentTimeMillis())
    }

    /** Once per hold: shows in the log that the motion sensor, not GPS, keeps this trip going. */
    private fun logMotionHold() {
        val held = detectionEngine.heldByMotion
        if (held && !motionHoldLogged) {
            val level = rideShake.level?.let { " (shaking %.2f)".format(it) }.orEmpty()
            scope.launch { detectionLog.append("No GPS, but the motion sensor says still riding: trip kept open$level") }
        }
        motionHoldLogged = held
    }

    private fun stopFeelingShake() {
        if (!feelingShake) return
        feelingShake = false
        detectionEngine.onMotionStopped()
        sensorManager?.unregisterListener(shakeListener)
    }

    private val probeEnded = Runnable {
        probeUntilMillis = 0L
        val summary = if (probeFixes == 0) {
            "no fixes"
        } else {
            "$probeFixes fixes, $probeSatelliteFixes from satellites, $probeFixesWithSpeed with speed, best ±${probeBestAccuracy.toInt()} m"
        } + "; ${gpsConditions()}"
        if (detectionEngine.phase == DetectionPhase.IDLE) {
            scope.launch { detectionLog.append("GPS probe ended, no drive: $summary") }
        }
        refreshLocationUpdates()
        // A short rest, so walking around all day doesn't keep GPS on back to back.
        mainHandler.removeCallbacks(rearmMotion)
        mainHandler.postDelayed(rearmMotion, PROBE_REST_MILLIS)
    }

    private val rearmMotion = Runnable { armSignificantMotion() }

    /** Good GPS that has only seen walking pace or less doesn't need the rest of the probe. */
    private val endProbeIfOnFoot = Runnable {
        if (System.currentTimeMillis() < probeUntilMillis && detectionEngine.phase == DetectionPhase.IDLE &&
            vehicleHintOrNull() != true && probeSatelliteFixes >= ON_FOOT_MIN_FIXES && probeTopSpeed < ON_FOOT_MAX_MPS
        ) {
            mainHandler.removeCallbacks(probeEnded)
            probeEnded.run()
        }
    }

    // Satellite reception, only for the detection log: tells a weak signal from GPS being off.
    private var satellitesSeen = 0
    private var satellitesUsed = 0
    @Volatile
    private var satelliteStatusMillis = 0L
    private var watchingSatellites = false
    private val satelliteWatch = SatelliteWatch()
    private val satelliteCallback = object : GnssStatus.Callback() {
        override fun onStarted() = onSatelliteSign()

        override fun onFirstFix(ttffMillis: Int) {
            scope.launch { detectionLog.append("Satellite GPS found its position after ${ttffMillis / 1000} s") }
        }

        override fun onSatelliteStatusChanged(status: GnssStatus) {
            satellitesSeen = status.satelliteCount
            satellitesUsed = (0 until status.satelliteCount).count { status.usedInFix(it) }
            satelliteStatusMillis = System.currentTimeMillis()
            onSatelliteSign()
        }
    }

    private fun onSatelliteSign() {
        if (satelliteWatch.onSign(SystemClock.elapsedRealtime())) {
            scope.launch { detectionLog.append("Satellite GPS is answering again") }
            PermissionHealthAlert.clearGpsSilent(this)
        }
    }

    /** Called often while driving; asks for GPS again, and tells the user, when it never answers. */
    private fun checkSatellites() {
        // Without the status reports a garage would look the same as GPS that is stuck.
        if (!watchingSatellites || !gpsEnabled()) return
        val now = SystemClock.elapsedRealtime()
        val silentSeconds = (satelliteWatch.silentMillis(now) ?: return) / 1000
        val action = satelliteWatch.check(now, driving = detectionEngine.phase != DetectionPhase.IDLE)
        if (action == SatelliteWatch.Action.NONE) return
        val phone = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, build ${Build.ID}"
        scope.launch {
            detectionLog.append("Satellite GPS asked for but silent for $silentSeconds s: asking again ($phone; ${gpsConditions()})")
        }
        locationFeed.askSatellitesAgain()
        if (action == SatelliteWatch.Action.ASK_AGAIN_AND_WARN) PermissionHealthAlert.showGpsSilent(this)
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
        if (!watchingSatellites) scope.launch { detectionLog.append("Android won't report satellite status") }
    }

    /** e.g. "satellites 4 of 21, Battery Saver on, battery optimized". */
    private fun gpsConditions(): String {
        val power = getSystemService(PowerManager::class.java)
        val fresh = System.currentTimeMillis() - satelliteStatusMillis < SATELLITE_STATUS_FRESH_MILLIS
        return listOfNotNull(
            when {
                fresh -> "satellites $satellitesUsed of $satellitesSeen"
                !watchingSatellites -> "satellite status unavailable"
                else -> "satellite GPS not running"
            },
            "GPS off in Android settings".takeIf { !gpsEnabled() },
            "Battery Saver on".takeIf { power?.isPowerSaveMode == true },
            // 0 = Battery Saver leaves location alone; anything else can hold GPS back.
            "location limited by Battery Saver".takeIf {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && power?.isPowerSaveMode == true &&
                    power.locationPowerSaveMode != PowerManager.LOCATION_MODE_NO_CHANGE
            },
            "battery optimized".takeIf { power?.isIgnoringBatteryOptimizations(packageName) == false },
        ).joinToString(", ")
    }

    private fun gpsEnabled(): Boolean = runCatching {
        getSystemService(LocationManager::class.java)?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
    }.getOrDefault(false)

    /**
     * When the fix was taken, on the phone's own clock. Satellite and Google fixes can carry
     * slightly different times, and some GPS chips report a date years off.
     */
    private fun fixTimeMillis(location: Location): Long {
        val ageMillis = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
        return System.currentTimeMillis() - ageMillis.coerceAtLeast(0L)
    }

    private fun handleLocation(location: Location, satellite: Boolean) {
        val now = System.currentTimeMillis()
        val time = fixTimeMillis(location)
        // The clock was set back: without this every new fix would look old and be ignored.
        if ((lastKnownSample?.timestampMillis ?: now) - now > CLOCK_JUMP_MILLIS) {
            fixSelector.reset()
            moveWatch.reset()
        }
        val sample = GpsSample(
            timestampMillis = time,
            latitude = location.latitude,
            longitude = location.longitude,
            speedMetersPerSecond = location.speed.coerceAtLeast(0f),
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else UNKNOWN_ACCURACY_METERS,
            inVehicle = vehicleHintOrNull(),
            hasSpeed = location.hasSpeed(),
            satellite = satellite,
        )
        // Also drops a cached fix that is older than one already processed.
        if (!fixSelector.use(sample)) return
        lastKnownSample = sample
        lastFixMillis = now
        if (!satellite) checkSatellites() // timers pause while the phone sleeps
        if (satellite) {
            lastSatelliteFixMillis = SystemClock.elapsedRealtime()
            onSatelliteSign()
            probeSatelliteFixes++
            probeTopSpeed = maxOf(probeTopSpeed, sample.speedMetersPerSecond)
        }
        probeFixes++
        if (location.hasSpeed()) probeFixesWithSpeed++
        probeBestAccuracy = minOf(probeBestAccuracy, location.accuracy)
        val previousPhase = detectionEngine.phase
        val completed = detectionEngine.onSample(sample)
        val shake = rideShake.level.takeIf { feelingShake }
        updateShakeSensor()
        if (previousPhase != detectionEngine.phase) {
            val newPhase = detectionEngine.phase.name
            val conditions = gpsConditions()
            scope.launch {
                val speed = if (location.hasSpeed()) "%.0f mph".format(location.speed * 2.23694f) else "no speed"
                detectionLog.append("GPS phase ${previousPhase.name} → $newPhase ($speed, ±${location.accuracy.toInt()} m, ${if (satellite) "GPS" else "Wi-Fi/cell"}; $conditions${shake?.let { ", shaking %.2f".format(it) }.orEmpty()})")
            }
            onPhaseChanged()
        }
        if (detectionEngine.phase == DetectionPhase.IDLE) {
            // Timers pause while the phone sleeps, so also end an overdue probe here.
            if (fastUpdates && !carConnected && probeUntilMillis in 1 until now) {
                mainHandler.removeCallbacks(probeEnded)
                probeEnded.run()
            }
            probeIfMoved(sample)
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
        locationFeed = com.miletrack.app.location.LocationFeed(
            this,
            onProblem = { problem -> scope.launch { detectionLog.append("Location problem: $problem") } },
        ) { location, satellite -> handleLocation(location, satellite) }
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
        scope.launch { detectionLog.append("Tracking started (version ${com.miletrack.app.BuildConfig.VERSION_NAME})") }
        registerActivityTransitions()
        sensorManager = getSystemService(SensorManager::class.java)
        significantMotionSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
        detectionEngine.hasMotionSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        moveWatch.hasMotionSensor = significantMotionSensor != null
        if (significantMotionSensor == null) {
            scope.launch { detectionLog.append("No significant-motion sensor: using position changes to notice drives") }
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
        refreshLocationUpdates()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mainHandler.removeCallbacks(probeEnded)
        mainHandler.removeCallbacks(endProbeIfOnFoot)
        mainHandler.removeCallbacks(rearmMotion)
        mainHandler.removeCallbacks(tick)
        runCatching { unregisterReceiver(bluetoothReceiver) }
        persistActiveState(force = true)
        if (motionArmed) {
            significantMotionSensor?.let { sensorManager?.cancelTriggerSensor(motionListener, it) }
            motionArmed = false
        }
        stopFeelingShake()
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
        // Walking away also means "not in a vehicle", and often arrives before the vehicle's EXIT.
        val transitions = listOf(
            DetectedActivity.IN_VEHICLE to ActivityTransition.ACTIVITY_TRANSITION_ENTER,
            DetectedActivity.IN_VEHICLE to ActivityTransition.ACTIVITY_TRANSITION_EXIT,
            DetectedActivity.WALKING to ActivityTransition.ACTIVITY_TRANSITION_ENTER,
        ).map { (activity, transition) ->
            ActivityTransition.Builder().setActivityType(activity).setActivityTransition(transition).build()
        }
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
            detectionEngine.phase != DetectionPhase.IDLE ||
            System.currentTimeMillis() < probeUntilMillis
        watchSatellites()
        if (updatesActive && !restart && drivingLikely == fastUpdates) return
        if (updatesActive) locationFeed.stop()
        fastUpdates = drivingLikely
        if (drivingLikely) {
            satelliteWatch.onRequested(SystemClock.elapsedRealtime())
            locationFeed.startDriving()
        } else {
            satelliteWatch.onReleased()
            PermissionHealthAlert.clearGpsSilent(this)
            locationFeed.startIdle(hasMotionSensor = significantMotionSensor != null)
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
        startProbe("Significant motion")
    }

    private fun startProbe(reason: String) {
        scope.launch { detectionLog.append("$reason → fast GPS probe") }
        probeFixes = 0
        probeSatelliteFixes = 0
        probeTopSpeed = 0f
        probeFixesWithSpeed = 0
        probeBestAccuracy = Float.MAX_VALUE
        probeUntilMillis = System.currentTimeMillis() + MOTION_PROBE_MILLIS
        mainHandler.removeCallbacks(probeEnded)
        mainHandler.postDelayed(probeEnded, MOTION_PROBE_MILLIS)
        mainHandler.removeCallbacks(endProbeIfOnFoot)
        mainHandler.postDelayed(endProbeIfOnFoot, ON_FOOT_CHECK_MILLIS)
        refreshLocationUpdates()
        requestFreshFix()
    }

    /**
     * Not every phone has a motion sensor that notices a smooth car ride, so an idle fix clearly
     * away from the last one also starts a probe. Wi-Fi positions can hop while the phone lies
     * still, so after one of these probes the next waits a while.
     */
    private fun probeIfMoved(sample: GpsSample) {
        val checking = System.currentTimeMillis() < probeUntilMillis
        val moved = moveWatch.check(sample, checking) ?: return
        startProbe("Moved ${moved.toInt()} m")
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
            // Whatever Android last said about a vehicle was about the drive that just ended.
            vehicleHintKnown.set(false)
            moveWatch.onDriveEnded()
            ActiveDriveMonitor.clear()
            lastForegroundUpdateMillis = 0L
            probeUntilMillis = 0L
            mainHandler.removeCallbacks(probeEnded)
            armSignificantMotion()
        }
        updateShakeSensor()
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
            mainHandler.post { promoteForeground() }
            return
        }
        val picked = LiveCategory.forDrive(app.settingsRepository.liveCategory.first(), completed.startTimeMillis)
        val saved = app.repository.saveCompletedDrive(completed, picked)
        if (saved.joinedPrevious) {
            detectionLog.append("Joined onto previous trip after a short stop (now ${"%.2f".format(saved.distanceMiles)} mi)")
        }
        if (saved.joinedPrevious && saved.category != DriveCategory.UNCLASSIFIED) {
            // Already classified; the updated trip doesn't need asking about again.
            TrackingNotificationHelper.dismissDriveComplete(this, saved.id)
        } else {
            // Same drive id → replaces the earlier prompt with the combined distance.
            // A trip a rule already sorted gets a "saved as …" note instead of the classify buttons.
            TrackingNotificationHelper.showDriveComplete(
                this,
                saved.id,
                saved.distanceMiles,
                settings.useMetric,
                saved.category,
                saved.suggestion?.category,
                pickedByUser = picked != null,
            )
        }
        mainHandler.post { promoteForeground() }
    }

    private fun vehicleHintOrNull(): Boolean? = when {
        carConnected -> true
        !vehicleHintKnown.get() -> null
        // Android can miss the moment you leave the car, so an old "in vehicle" stops counting.
        vehicleInVehicle.get() && SystemClock.elapsedRealtime() - vehicleHintMillis > VEHICLE_HINT_MILLIS -> null
        else -> vehicleInVehicle.get()
    }

    private fun setVehicleHint(inVehicle: Boolean) {
        vehicleInVehicle.set(inVehicle)
        vehicleHintKnown.set(true)
        vehicleHintMillis = SystemClock.elapsedRealtime()
        // A probe, not GPS for as long as the signal lasts: a missed "left the vehicle" would
        // otherwise keep GPS on all day.
        if (inVehicle && detectionEngine.phase == DetectionPhase.IDLE) startProbe("In vehicle")
    }

    companion object {
        private const val EXTRA_IN_VEHICLE = "in_vehicle"
        private const val MOTION_PROBE_MILLIS = 2 * 60_000L
        private const val ON_FOOT_CHECK_MILLIS = 45_000L
        private const val ON_FOOT_MIN_FIXES = 5
        private const val ON_FOOT_MAX_MPS = 2.5f
        private const val PROBE_REST_MILLIS = 60_000L
        private const val FEED_SILENT_MILLIS = 3 * 60_000L
        private const val SATELLITE_STATUS_FRESH_MILLIS = 30_000L
        private const val NO_SATELLITE_MILLIS = 30_000L
        private const val SHAKE_SAMPLE_MICROS = 40_000 // 25 a second, so a fast hum can't pass for footsteps
        private const val SHAKE_BATCH_MICROS = 10_000_000
        private const val UNKNOWN_ACCURACY_METERS = 150f
        private const val CLOCK_JUMP_MILLIS = 60_000L
        private const val VEHICLE_HINT_MILLIS = 3 * 60 * 60_000L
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
            val intent = Intent(context, DriveTrackingService::class.java)
            intent.putExtra(EXTRA_IN_VEHICLE, inVehicle)
            // Some phones refuse a start from the background; the next motion still starts a probe.
            runCatching { ContextCompat.startForegroundService(context, intent) }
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