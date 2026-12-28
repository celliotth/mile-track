import CoreLocation
import CoreMotion
import SwiftUI
import UIKit

/// Finds drives. While parked, iOS watches for movement at almost no battery cost and wakes the app
/// (even if it was closed); the app then turns GPS on briefly and lets the engine decide.
@MainActor
final class Tracker: NSObject, ObservableObject, CLLocationManagerDelegate {
    struct Active: Equatable {
        var start: Date
        var miles: Double
    }

    @Published private(set) var active: Active?
    @Published private(set) var authorization: CLAuthorizationStatus
    @Published private(set) var preciseLocation = true
    @Published private(set) var motionDenied = false
    @Published private(set) var lastLocation: CLLocation?

    private let store: Store
    private let log: DetectionLog
    private let manager = CLLocationManager()
    private let motion = CMMotionActivityManager()
    private let engine = DriveDetectionEngine()
    private var selector = FixSelector()
    private var ticker: Timer?
    private var probeUntil: Date?
    private var inVehicle: Bool?
    /// The latest reading, unlike `inVehicle`, which stays true at a red light.
    private var isRiding = false
    private var gpsOn = false
    private var gpsOffAt = Date.distantPast
    private var watching = false
    private var restored = false
    private var lastPersist = Date.distantPast
    private static let parkedRegion = "parked"

    init(store: Store, log: DetectionLog) {
        self.store = store
        self.log = log
        authorization = manager.authorizationStatus
        super.init()
        manager.delegate = self
        manager.activityType = .automotiveNavigation
        manager.pausesLocationUpdatesAutomatically = false
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = kCLDistanceFilterNone
    }

    var canUseLocation: Bool { authorization == .authorizedAlways || authorization == .authorizedWhenInUse }

    // MARK: Turning tracking on and off

    /// Matches what is running to the settings and permissions. Safe to call any time.
    func refresh(reason: String) {
        guard store.disk != nil else { return }
        store.load()
        engine.stopTimeoutMillis = StopTimeout.millis(store.settings.stopTimeoutMinutes)
        guard store.settings.trackingEnabled, store.settings.onboarded, canUseLocation else {
            stopAll()
            return
        }
        restoreIfNeeded()
        manager.allowsBackgroundLocationUpdates = true
        if !watching {
            watching = true
            log.add("Watching for drives (\(reason))")
            if CLLocationManager.significantLocationChangeMonitoringAvailable() { manager.startMonitoringSignificantLocationChanges() }
            manager.startMonitoringVisits()
            startMotion()
        }
        if engine.phase != .idle {
            startGps()
            tick() // iOS may have paused the app since the car parked
        } else { startProbe(reason, seconds: 60) }
    }

    /// The stop time slider moved; no need to look for a drive.
    func updateStopTime() { engine.stopTimeoutMillis = StopTimeout.millis(store.settings.stopTimeoutMinutes) }

    private func stopAll() {
        if engine.phase != .idle, store.isLoaded { endDrive() }
        if watching { log.add("Stopped watching") }
        watching = false
        manager.stopMonitoringSignificantLocationChanges()
        manager.stopMonitoringVisits()
        manager.monitoredRegions.forEach(manager.stopMonitoring)
        motion.stopActivityUpdates()
        stopGps()
    }

    private func restoreIfNeeded() {
        guard !restored, store.isLoaded else { return }
        restored = true
        guard let state = store.disk?.loadTracker() else { return }
        if let parked = state.parked { engine.seedStationary(parked) }
        guard engine.phase == .idle, let drive = state.drive else { return }
        engine.restore(drive)
        log.add("Picked the drive back up after the app was reopened")
        // If the car parked long ago, this ends the drive at the time it really stopped.
        if let done = engine.checkTimeout(Date().millis) { complete(done) }
        publish()
    }

    private func startGps() {
        guard !gpsOn else { return }
        gpsOn = true
        manager.startUpdatingLocation()
        ticker = Timer.scheduledTimer(withTimeInterval: 30, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
    }

    private func stopGps() {
        if gpsOn { gpsOffAt = Date() }
        gpsOn = false
        probeUntil = nil
        ticker?.invalidate()
        ticker = nil
        manager.stopUpdatingLocation()
    }

    /// Turns GPS on for a few minutes to see whether the car is moving.
    private func startProbe(_ reason: String, seconds: TimeInterval = 180) {
        guard engine.phase == .idle else { return }
        if probeUntil == nil { log.add("Checking for a drive: \(reason)") }
        probeUntil = max(probeUntil ?? .distantPast, Date().addingTimeInterval(seconds))
        startGps()
    }

    private func tick() {
        let now = Date()
        if engine.phase != .idle {
            // iOS only reports motion when it changes.
            if isRiding { engine.onMotion(.riding, now.millis) }
            let wasHeld = engine.heldByMotion
            if let done = engine.checkTimeout(now.millis) { complete(done) }
            if engine.heldByMotion, !wasHeld { log.add("No GPS, but the motion sensor says still riding") }
            persist()
            publish()
        }
        endProbeIfDue(now)
    }

    private func endProbeIfDue(_ now: Date) {
        guard engine.phase == .idle, let until = probeUntil, now >= until else { return }
        if inVehicle == true, now < until.addingTimeInterval(600) { return }
        goIdle("no drive")
    }

    private func goIdle(_ why: String) {
        stopGps()
        // Leaving this circle wakes the app, even when it isn't running.
        if let place = lastLocation?.coordinate, CLLocationManager.isMonitoringAvailable(for: CLCircularRegion.self) {
            let region = CLCircularRegion(center: place, radius: min(150, manager.maximumRegionMonitoringDistance), identifier: Self.parkedRegion)
            region.notifyOnEntry = false
            region.notifyOnExit = true
            manager.startMonitoring(for: region)
        }
        persist(force: true)
        log.add("GPS off, \(why)")
    }

    // MARK: Fixes

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard watching else { return }
        restoreIfNeeded()
        for location in locations where location.horizontalAccuracy >= 0 {
            // iOS hands over its last known place first, which can be hours old.
            if engine.phase == .idle, location.timestamp.timeIntervalSinceNow < -60 { continue }
            use(location)
        }
        // Fixes still on their way when GPS was just turned off aren't news.
        if !gpsOn, engine.phase == .idle, Date().timeIntervalSince(gpsOffAt) > 15 { startProbe("the phone moved") }
        endProbeIfDue(Date())
    }

    private func use(_ l: CLLocation) {
        let sample = GpsSample(
            timestampMillis: l.timestamp.millis, latitude: l.coordinate.latitude, longitude: l.coordinate.longitude,
            speed: max(l.speed, 0), accuracy: l.horizontalAccuracy, inVehicle: inVehicle, hasSpeed: l.speed >= 0,
            satellite: l.speed >= 0 && l.horizontalAccuracy < 65
        )
        guard selector.use(sample) else { return }
        lastLocation = l
        let before = engine.phase
        let done = engine.onSample(sample)
        if engine.phase != before {
            let speed = sample.hasSpeed ? String(format: "%.0f mph", l.speed * 2.23694) : "no speed"
            log.add("\(before.rawValue) → \(engine.phase.rawValue) (\(speed), ±\(Int(l.horizontalAccuracy)) m, \(sample.satellite ? "GPS" : "Wi-Fi/cell"))")
            if before == .idle { probeUntil = nil }
            persist(force: true)
        }
        if let done { complete(done) } else if engine.phase != .idle { persist() }
        publish()
    }

    private func complete(_ drive: CompletedDrive) {
        log.add(String(format: "Drive ended: %.1f mi", drive.distanceMiles))
        // Time to save and look up addresses before iOS pauses the app.
        let task = UIApplication.shared.beginBackgroundTask(withName: "Save drive")
        if store.finish(drive) == nil { log.add("Not saved: passenger mode") }
        active = nil
        goIdle("parked")
        Task {
            try? await Task.sleep(nanoseconds: 15_000_000_000)
            UIApplication.shared.endBackgroundTask(task)
        }
    }

    /// The "End drive" button.
    func endDrive() {
        if let done = engine.forceComplete(Date().millis) {
            complete(done)
        } else {
            active = nil
            goIdle("ended by hand, too short to keep")
        }
        publish()
    }

    private func publish() {
        guard engine.phase != .idle, let start = engine.activeStartMillis else {
            if active != nil { active = nil }
            return
        }
        let now = Active(start: Date(millis: start), miles: engine.activeMiles)
        if now != active { active = now }
    }

    var activeRoute: [RoutePoint] { engine.activePath }

    private func persist(force: Bool = false) {
        guard force || Date().timeIntervalSince(lastPersist) >= 30 else { return }
        lastPersist = Date()
        store.disk?.saveTracker(.init(drive: engine.snapshot(), parked: engine.lastStationary))
    }

    // MARK: Things that wake the app

    func locationManager(_ manager: CLLocationManager, didExitRegion region: CLRegion) {
        guard region.identifier == Self.parkedRegion else { return }
        wake("left where the car was parked")
    }

    func locationManager(_ manager: CLLocationManager, didVisit visit: CLVisit) {
        if visit.departureDate != .distantFuture { wake("left a place") }
    }

    private func wake(_ reason: String) {
        guard watching else { return }
        restoreIfNeeded()
        startProbe(reason)
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        if (error as? CLError)?.code == .denied { refresh(reason: "permission changed") }
    }

    private func startMotion() {
        guard CMMotionActivityManager.isActivityAvailable() else { return }
        motionDenied = [.denied, .restricted].contains(CMMotionActivityManager.authorizationStatus())
        motion.startActivityUpdates(to: .main) { [weak self] activity in
            guard let activity else { return }
            Task { @MainActor in self?.moved(activity) }
        }
    }

    private func moved(_ activity: CMMotionActivity) {
        isRiding = activity.automotive && !activity.walking
        if isRiding { engine.onMotion(.riding, Date().millis) }
        if activity.walking, activity.confidence != .low { engine.onMotion(.walking, Date().millis) }
        if activity.automotive {
            if inVehicle != true { log.add("Motion: in a vehicle") }
            inVehicle = true
            if engine.phase == .idle, watching { startProbe("in a vehicle") }
        } else if activity.confidence != .low, activity.walking || activity.running || activity.cycling {
            if inVehicle == true { log.add("Motion: out of the vehicle") }
            inVehicle = false
        }
        // "Stationary" is left alone: at a red light the phone is still in the car.
    }

    // MARK: Permission

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        authorization = manager.authorizationStatus
        preciseLocation = manager.accuracyAuthorization == .fullAccuracy
        refresh(reason: "permission changed")
    }

    /// Asks for "While Using" first; iOS then lets the app ask for "Always".
    func askForLocation() {
        switch authorization {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .authorizedWhenInUse: manager.requestAlwaysAuthorization()
        default: Self.openSettings()
        }
    }

    static func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }

    /// Shows a made-up drive in progress in demo screenshots.
    func showDemoDrive() { active = Active(start: Date().addingTimeInterval(-23 * 60), miles: 14.2) }
}

/// The last 150 things drive detection did, for Settings > Help and about.
@MainActor
final class DetectionLog: ObservableObject {
    @Published private(set) var lines: [String]
    private let key = "detectionLog"

    init() { lines = UserDefaults.standard.stringArray(forKey: key) ?? [] }

    func add(_ text: String) {
        lines.append("\(Formats.date("MMM d h:mm:ss a").string(from: Date()))  \(text)")
        if lines.count > 150 { lines.removeFirst(lines.count - 150) }
        UserDefaults.standard.set(lines, forKey: key)
    }

    var text: String { "LocalMiles \(Store.version) (\(Store.build)), iOS \(UIDevice.current.systemVersion)\n" + lines.joined(separator: "\n") }
}
