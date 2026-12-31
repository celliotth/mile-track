import Foundation

// A line-by-line port of the Android app's domain/detection package, so both phones find the same
// drives. Change one, change the other, and keep the ported tests passing.

enum Geo {
    static func meters(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        let rad = Double.pi / 180
        let dLat = (lat2 - lat1) * rad
        let dLon = (lon2 - lon1) * rad
        let a = pow(sin(dLat / 2), 2) + cos(lat1 * rad) * cos(lat2 * rad) * pow(sin(dLon / 2), 2)
        return 2 * 6_371_000 * asin(min(1, sqrt(a)))
    }

    static func miles(_ meters: Double) -> Double { meters / 1609.344 }
}

struct GpsSample: Codable, Equatable {
    var timestampMillis: Int64
    var latitude: Double
    var longitude: Double
    var speed: Double
    var accuracy: Double
    var inVehicle: Bool?
    /// False when the fix carried no speed at all; `speed` is then 0 but means unknown.
    var hasSpeed = true
    /// True when the fix came from satellite GPS, not from a Wi-Fi/cell estimate.
    var satellite = false
}

struct CompletedDrive: Codable, Equatable {
    var startTimeMillis: Int64
    var endTimeMillis: Int64
    var startLatitude: Double
    var startLongitude: Double
    var endLatitude: Double
    var endLongitude: Double
    var distanceMiles: Double
    var path: [RoutePoint] = []
}

enum DetectionPhase: String, Codable { case idle, driving, stopping }

/// Everything needed to resume a drive after iOS ends and relaunches the app.
struct EngineSnapshot: Codable {
    var phase: DetectionPhase
    var driveStart: GpsSample
    var lastMoving: GpsSample?
    var lastSample: GpsSample?
    var stopStartedAt: Int64?
    var totalMeters: Double
    var lastAccepted: GpsSample?
    var path: [RoutePoint]
}

/// Chooses between satellite GPS and Wi-Fi/cell positions: Wi-Fi that rides along in the car can
/// look parked, so while satellite fixes arrive, only they count.
struct FixSelector {
    var satelliteHoldMillis: Int64 = 15_000
    private var lastSatellite: Int64?
    private var lastUsed: Int64?

    init() {}

    mutating func use(_ s: GpsSample) -> Bool {
        if let lastUsed, s.timestampMillis <= lastUsed { return false }
        if s.satellite {
            lastSatellite = s.timestampMillis
        } else if let lastSatellite, s.timestampMillis - lastSatellite < satelliteHoldMillis {
            return false
        }
        lastUsed = s.timestampMillis
        return true
    }

    /// The phone's clock was changed, so earlier fixes can no longer be compared by time.
    mutating func reset() {
        lastSatellite = nil
        lastUsed = nil
    }
}

/// Filters GPS jitter and impossible jumps before adding up trip distance.
struct GpsDistanceFilter {
    enum Result { case rejected, accepted, replacedFillIn }

    var maxAccuracy = 50.0
    var minSegment = 5.0
    var maxSpeed = 70.0

    private(set) var lastAccepted: GpsSample?
    private(set) var totalMeters = 0.0
    private var lastSatellite: GpsSample?
    private var fillIn = 0.0

    init(maxAccuracy: Double = 50) { self.maxAccuracy = maxAccuracy }

    mutating func reset() {
        lastAccepted = nil
        totalMeters = 0
        lastSatellite = nil
        fillIn = 0
    }

    mutating func restore(totalMeters: Double, lastAccepted: GpsSample?) {
        reset()
        self.totalMeters = totalMeters
        self.lastAccepted = lastAccepted
        if let lastAccepted, lastAccepted.satellite { lastSatellite = lastAccepted }
    }

    @discardableResult
    mutating func add(_ s: GpsSample) -> Result {
        if s.accuracy > maxAccuracy { return .rejected }
        guard let previous = lastAccepted else {
            use(s)
            return .accepted
        }
        if s.satellite, !previous.satellite, let sat = lastSatellite {
            let straight = Self.meters(sat, s)
            if straight / Self.seconds(sat, s) > maxSpeed { return .rejected }
            let filled = fillIn + Self.meters(previous, s)
            // Roads are rarely more than 1.6 times longer than the straight line.
            let plausible = filled <= max(straight * 1.6, straight + 100)
            totalMeters += (plausible ? filled : straight) - fillIn
            use(s)
            return plausible ? .accepted : .replacedFillIn
        }
        let segment = Self.meters(previous, s)
        if segment / Self.seconds(previous, s) > maxSpeed { return .rejected }
        // A move smaller than the fix's own error is mostly noise; many small ones would add up.
        let movingOnGps = s.satellite && (!s.hasSpeed || s.speed >= 1)
        if segment < max(minSegment, s.accuracy * (movingOnGps ? 0.75 : 2)) { return .rejected }
        totalMeters += segment
        if !s.satellite { fillIn += segment }
        use(s)
        return .accepted
    }

    private mutating func use(_ s: GpsSample) {
        lastAccepted = s
        if s.satellite {
            lastSatellite = s
            fillIn = 0
        }
    }

    private static func meters(_ a: GpsSample, _ b: GpsSample) -> Double {
        Geo.meters(a.latitude, a.longitude, b.latitude, b.longitude)
    }

    private static func seconds(_ a: GpsSample, _ b: GpsSample) -> Double {
        Double(max(b.timestampMillis - a.timestampMillis, 1)) / 1000
    }
}

/// State machine for automatic drive start and end. See DriveDetectionEngine.kt for the reasoning
/// behind each threshold.
final class DriveDetectionEngine {
    var stopTimeoutMillis: Int64
    private(set) var phase = DetectionPhase.idle

    private let startSpeed = 4.0
    private let stopSpeed = 1.5
    private let highSpeed = 6.705 // ~15 mph
    private let highSpeedStreakRequired = 2
    private let preRollWindow: Int64 = 5 * 60_000
    private let maxPreRollGap: Int64 = 2 * 60_000
    private let maxStaleAnchorMeters = 1_500.0
    private let maxGoodAccuracy = 50.0

    private let assumedDepartureSpeed = 8.0
    private let minFastMillis: Int64 = 4_000
    private let minPathMillis: Int64 = 3_000
    private let minGpsLossMillis: Int64 = 5 * 60_000
    private let weakAccuracy = 100.0
    private let maxWeakGpsMillis: Int64 = 15 * 60_000
    private let stopConfirmMillis: Int64 = 45_000
    private let creepSpeed = 2.5
    private let minVehicleMove = 50.0
    private let minPaceMove = 100.0
    private let paceWindow: Int64 = 45_000
    private let maxEvidenceAccuracy = 200.0
    private let minRollingMeters = 300.0
    private let rollingWindow: Int64 = 3 * 60_000
    /// Longest the motion sensor alone keeps a drive open, in case it's fooled all day.
    private let maxMotionHold: Int64 = 2 * 60 * 60_000
    /// GPS that gave a fix this recently is working, so it decides.
    private let satelliteFresh: Int64 = 60_000
    private let minRodeOnMeters = 200.0
    /// ~100 mph: faster may be the start of a take-off run.
    private let fastestRoad = 45.0
    /// ~150 mph, held for a while: only a plane (or a very fast train) does this.
    private let flightSpeed = 67.0
    private let minFlightMillis: Int64 = 20_000
    /// Taxiing after landing isn't a drive.
    private let afterFlightMillis: Int64 = 15 * 60_000

    enum Motion { case riding, walking }

    /// The motion sensor is what keeps the current drive open.
    private(set) var heldByMotion = false
    private var lastSatelliteAt: Int64?
    private var ridingAt: Int64?
    private var walkingAt: Int64?
    /// Last fix, miles and route size before going faster than cars do, in case it's a take-off.
    private var roadEnd: (sample: GpsSample, meters: Double, pathSize: Int)?
    private var flightSince: Int64?
    private var lastFlight: Int64?

    private var filter = GpsDistanceFilter()
    private var driveStart: GpsSample?
    private var lastMoving: GpsSample?
    private var stopStartedAt: Int64?
    private var highSpeedStreak = 0
    private var highSpeedSince: Int64 = 0
    private var creeping = false
    private var satellitePathSize = 0
    private var stopAnchor: GpsSample?
    private var weakSince: Int64?
    private var stopConfirmed = false
    private var recentStopFixes: [GpsSample] = []
    private var lastSample: GpsSample?
    private var path: [RoutePoint] = []
    private var preRoll: [GpsSample] = []
    private var rollingFixes: [GpsSample] = []
    /// Most recent idle fix where the phone was not moving, e.g. where the car was parked.
    private(set) var lastStationary: GpsSample?

    init(stopTimeoutMillis: Int64 = 5 * 60_000) { self.stopTimeoutMillis = stopTimeoutMillis }

    func reset() {
        phase = .idle
        filter.reset()
        driveStart = nil
        lastMoving = nil
        stopStartedAt = nil
        clearStopFixes()
        lastSatelliteAt = nil
        ridingAt = nil
        walkingAt = nil
        heldByMotion = false
        roadEnd = nil
        highSpeedStreak = 0
        lastSample = nil
        path = []
        satellitePathSize = 0
        preRoll = []
        rollingFixes = []
    }

    var activeMiles: Double { Geo.miles(filter.totalMeters) }
    var activeStartMillis: Int64? { driveStart?.timestampMillis }
    var activePath: [RoutePoint] { path }

    /// Remembers where the car was parked across app launches, so the next trip starts there.
    func seedStationary(_ sample: GpsSample) {
        if lastStationary == nil { lastStationary = sample }
    }

    /// What the iPhone's motion sensor says. It only ever keeps a drive open; it never starts or ends one.
    func onMotion(_ motion: Motion, _ timeMillis: Int64) {
        guard phase != .idle else { return }
        switch motion {
        case .walking: walkingAt = timeMillis
        case .riding:
            // Someone who got out and walked has left the car.
            if let walked = walkingAt, let stopped = stopStartedAt ?? weakSince ?? lastSample?.timestampMillis, walked >= stopped { return }
            ridingAt = timeMillis
        }
    }

    func onSample(_ s: GpsSample) -> CompletedDrive? {
        updateHighSpeedStreak(s)
        if updateFlight(s), phase != .idle { return endBeforeTakeOff() }
        if phase != .idle {
            lastSample = s
            if s.satellite {
                if rodeOnWithoutGps(s) {
                    // GPS is back after a ride without it, so it judges afresh whether this is a
                    // stop: the car may just be waiting at a light.
                    stopStartedAt = s.timestampMillis
                    clearStopFixes()
                }
                lastSatelliteAt = s.timestampMillis
                heldByMotion = false
            }
        }
        switch phase {
        case .idle:
            if !flying(s), shouldStart(s) || rollingAway(s) { beginDrive(s) } else { rememberIdle(s) }
            return nil
        case .driving:
            record(s)
            if s.speed >= stopSpeed {
                lastMoving = s
                stopStartedAt = nil
                weakSince = nil
                return nil
            } else if isWeak(s) {
                if weakSince == nil { weakSince = s.timestampMillis }
                return checkTimeout(s.timestampMillis)
            }
            phase = .stopping
            stopStartedAt = s.timestampMillis
            clearStopFixes()
            stopConfirmed = s.hasSpeed && s.accuracy <= maxGoodAccuracy
            rememberStopFix(s)
            return tryComplete(s)
        case .stopping:
            record(s)
            if shouldResume(s) || movedWhileStopped(s) {
                phase = .driving
                stopStartedAt = nil
                clearStopFixes()
                lastMoving = s
                return nil
            }
            rememberStopFix(s)
            if !isWeak(s), let stopAt = stopStartedAt, s.timestampMillis - stopAt >= stopConfirmMillis {
                stopConfirmed = true
            }
            return tryComplete(s)
        }
    }

    /// True once the phone has been too fast for any car for a while: it's on a plane.
    private func updateFlight(_ s: GpsSample) -> Bool {
        guard s.hasSpeed, s.accuracy <= weakAccuracy else { return false }
        if s.speed < fastestRoad {
            roadEnd = nil
        } else if roadEnd == nil, phase != .idle, let last = lastSample {
            roadEnd = (last, filter.totalMeters, path.count)
        }
        guard s.speed >= flightSpeed else {
            flightSince = nil
            return false
        }
        let since = flightSince ?? s.timestampMillis
        flightSince = since
        if s.timestampMillis - since < minFlightMillis { return false }
        lastFlight = s.timestampMillis
        return true
    }

    /// In the air, or taxiing after landing.
    private func flying(_ s: GpsSample) -> Bool {
        s.speed >= flightSpeed || lastFlight.map { (0...afterFlightMillis).contains(s.timestampMillis - $0) } == true
    }

    /// Keeps the part of the drive before the take-off run, so no real driving is thrown away.
    private func endBeforeTakeOff() -> CompletedDrive? {
        guard let end = roadEnd else {
            reset()
            return nil
        }
        filter.restore(totalMeters: end.meters, lastAccepted: end.sample)
        if path.count > end.pathSize { path.removeLast(path.count - end.pathSize) }
        stopStartedAt = nil
        return endDrive(end.sample)
    }

    /// The last check before a drive ends. GPS decides while it works. Without it, a ride can look
    /// like a stop, so while the motion sensor says the phone is still riding, the drive stays open
    /// until GPS is back. It ends the usual stop time after the riding stops.
    private func motionHolds(since stopped: Int64, _ now: Int64, inVehicle: Bool?) -> Bool {
        heldByMotion = !satelliteIsFresh(now) && inVehicle != false && now - stopped < maxMotionHold && rode(since: stopped, now)
        return heldByMotion
    }

    private func satelliteIsFresh(_ now: Int64) -> Bool { lastSatelliteAt.map { now - $0 < satelliteFresh } == true }

    private func rode(since stopped: Int64, _ now: Int64) -> Bool { ridingAt.map { $0 > stopped && now - $0 < stopTimeoutMillis } == true }

    /// The motion sensor said "riding" during this stop, and GPS now shows the phone did get away.
    private func rodeOnWithoutGps(_ s: GpsSample) -> Bool {
        guard let stopped = stopStartedAt, let from = stopAnchor ?? lastMoving else { return false }
        return !satelliteIsFresh(s.timestampMillis) && rode(since: stopped, s.timestampMillis)
            && s.accuracy <= maxEvidenceAccuracy && clearMove(from, s) >= minRodeOnMeters
    }

    private func isWeak(_ s: GpsSample) -> Bool { s.accuracy > weakAccuracy && s.speed < stopSpeed }

    private func endAfter(_ last: GpsSample) -> Int64 {
        if isWeak(last) && !stopConfirmed { return max(stopTimeoutMillis, maxWeakGpsMillis) }
        if stopStartedAt == nil && last.speed >= startSpeed { return max(stopTimeoutMillis, minGpsLossMillis) }
        return stopTimeoutMillis
    }

    /// The "End drive" button: ends the drive now, at its last known fix.
    func forceComplete(_ nowMillis: Int64) -> CompletedDrive? {
        guard phase != .idle, var last = lastSample ?? driveStart else { return nil }
        stopStartedAt = nil
        last.timestampMillis = max(nowMillis, last.timestampMillis)
        return endDrive(last)
    }

    /// Called periodically: ends a drive whose car is parked with no new fixes arriving.
    func checkTimeout(_ nowMillis: Int64) -> CompletedDrive? {
        guard phase != .idle, var last = lastSample ?? driveStart else { return nil }
        let stoppedSince = stopStartedAt ?? weakSince ?? last.timestampMillis
        if nowMillis - stoppedSince < endAfter(last) || motionHolds(since: stoppedSince, nowMillis, inVehicle: last.inVehicle) { return nil }
        if stopStartedAt == nil { stopStartedAt = stoppedSince }
        last.timestampMillis = nowMillis
        return endDrive(last)
    }

    func snapshot() -> EngineSnapshot? {
        guard phase != .idle, let start = driveStart else { return nil }
        return EngineSnapshot(
            phase: phase, driveStart: start, lastMoving: lastMoving, lastSample: lastSample,
            stopStartedAt: stopStartedAt, totalMeters: filter.totalMeters, lastAccepted: filter.lastAccepted, path: path
        )
    }

    func restore(_ s: EngineSnapshot) {
        reset()
        phase = s.phase
        driveStart = s.driveStart
        lastMoving = s.lastMoving
        lastSample = s.lastSample
        stopStartedAt = s.stopStartedAt
        if s.phase == .stopping, let last = s.lastSample { rememberStopFix(last) }
        if let last = s.lastSample, last.satellite { lastSatelliteAt = last.timestampMillis }
        filter.restore(totalMeters: s.totalMeters, lastAccepted: s.lastAccepted)
        path = s.path
        satellitePathSize = path.count
    }

    private func updateHighSpeedStreak(_ s: GpsSample) {
        if s.speed >= highSpeed && s.accuracy <= weakAccuracy {
            if highSpeedStreak == 0 { highSpeedSince = s.timestampMillis }
            highSpeedStreak += 1
        } else {
            highSpeedStreak = 0
        }
    }

    private func shouldStart(_ s: GpsSample) -> Bool {
        if s.inVehicle == true && s.speed >= startSpeed && s.accuracy <= weakAccuracy { return true }
        return highSpeedStreak >= highSpeedStreakRequired && s.timestampMillis - highSpeedSince >= minFastMillis
    }

    private func shouldResume(_ s: GpsSample) -> Bool {
        let faster = s.satellite && s.accuracy <= maxGoodAccuracy && s.speed >= creepSpeed
        let twice = faster && creeping
        creeping = faster
        return s.speed >= startSpeed || twice
    }

    private func movedWhileStopped(_ s: GpsSample) -> Bool {
        if s.accuracy > maxEvidenceAccuracy { return false }
        if s.inVehicle == true, let anchor = stopAnchor, clearMove(anchor, s) >= minVehicleMove { return true }
        return recentStopFixes.contains {
            s.timestampMillis - $0.timestampMillis <= paceWindow && clearMove($0, s) >= minPaceMove
        }
    }

    /// Distance between two fixes that can't be explained by their combined GPS error.
    private func clearMove(_ a: GpsSample, _ b: GpsSample) -> Double {
        Geo.meters(a.latitude, a.longitude, b.latitude, b.longitude) - a.accuracy - b.accuracy
    }

    private func rollingAway(_ s: GpsSample) -> Bool {
        if s.accuracy > maxEvidenceAccuracy { return false }
        return rollingFixes.contains { first in
            let seconds = Double(s.timestampMillis - first.timestampMillis) / 1000
            guard seconds > 0, seconds <= Double(rollingWindow / 1000) else { return false }
            let away = clearMove(first, s)
            guard away >= minRollingMeters, away / seconds >= startSpeed, away / seconds < flightSpeed else { return false }
            return rollingFixes.contains { middle in
                middle.timestampMillis > first.timestampMillis &&
                    clearMove(first, middle) >= minPaceMove && clearMove(middle, s) >= minPaceMove
            }
        }
    }

    private func rememberStopFix(_ s: GpsSample) {
        if s.accuracy > maxEvidenceAccuracy { return }
        if stopAnchor == nil { stopAnchor = s }
        recentStopFixes.append(s)
        recentStopFixes.removeAll { s.timestampMillis - $0.timestampMillis > paceWindow }
    }

    private func clearStopFixes() {
        stopAnchor = nil
        recentStopFixes = []
        stopConfirmed = false
        weakSince = nil
        creeping = false
    }

    private func rememberIdle(_ s: GpsSample) {
        if s.accuracy <= maxEvidenceAccuracy {
            rollingFixes.append(s)
            rollingFixes.removeAll { s.timestampMillis - $0.timestampMillis > rollingWindow }
        }
        if s.accuracy > maxGoodAccuracy { return }
        if s.speed < stopSpeed { lastStationary = s }
        preRoll.append(s)
        preRoll.removeAll { s.timestampMillis - $0.timestampMillis > preRollWindow }
    }

    private func beginDrive(_ s: GpsSample) {
        let earlier = backfill(for: s)
        phase = .driving
        filter.reset()
        path = []
        satellitePathSize = 0
        earlier.forEach(record)
        record(s)
        driveStart = earlier.first ?? s
        lastSample = s
        lastMoving = s
        stopStartedAt = nil
        preRoll = []
        rollingFixes = []
    }

    /// Earlier fixes that belong to this drive, oldest first (not including the trigger).
    private func backfill(for trigger: GpsSample) -> [GpsSample] {
        var chain: [GpsSample] = []
        var head = trigger
        var reachedStationary = false
        for prev in preRoll.reversed() {
            if prev.timestampMillis >= head.timestampMillis { continue }
            let gap = head.timestampMillis - prev.timestampMillis
            if gap > maxPreRollGap { break }
            // A fix without a speed reads as 0, but it isn't a parked spot if the next one is far off.
            let moving = clearMove(prev, head) * 1000 >= startSpeed * Double(gap)
            chain.insert(prev, at: 0)
            head = prev
            if prev.speed < stopSpeed && !moving {
                reachedStationary = true
                break
            }
        }
        if !reachedStationary, var anchor = lastStationary, anchor.timestampMillis < head.timestampMillis {
            let gapMeters = Geo.meters(anchor.latitude, anchor.longitude, head.latitude, head.longitude)
            if gapMeters <= maxStaleAnchorMeters {
                // A stale anchor gives the right place but not the right time, so estimate when the
                // car left from the distance covered at a typical neighborhood speed.
                if head.timestampMillis - anchor.timestampMillis > maxPreRollGap {
                    let travel = max(Int64(gapMeters / assumedDepartureSpeed * 1000), 1_000)
                    anchor.timestampMillis = max(anchor.timestampMillis, head.timestampMillis - travel)
                }
                chain.insert(anchor, at: 0)
            }
        }
        return chain
    }

    private func record(_ s: GpsSample) {
        let result = filter.add(s)
        if result == .rejected { return }
        if result == .replacedFillIn, path.count > satellitePathSize {
            path.removeLast(path.count - satellitePathSize)
        }
        // One fix a second would make a long trip's line needlessly heavy to save and draw.
        let tooSoon = path.last.map { s.timestampMillis - $0.timestampMillis < minPathMillis } ?? false
        if !tooSoon || !s.satellite || result == .replacedFillIn {
            path.append(RoutePoint(timestampMillis: s.timestampMillis, latitude: s.latitude, longitude: s.longitude))
        }
        if s.satellite { satellitePathSize = path.count }
    }

    private func tryComplete(_ s: GpsSample) -> CompletedDrive? {
        guard let stopAt = stopStartedAt, s.timestampMillis - stopAt >= endAfter(s),
              !motionHolds(since: stopAt, s.timestampMillis, inVehicle: s.inVehicle) else { return nil }
        return endDrive(s)
    }

    private func endDrive(_ end: GpsSample) -> CompletedDrive? {
        guard let start = driveStart else { return nil }
        let miles = Geo.miles(filter.totalMeters)
        if miles < 0.1 {
            reset()
            return nil
        }
        // The drive ended when the car stopped, not when the stop timeout noticed it.
        // If only the motion sensor kept it open, it ended when the riding did.
        var endTime = stopStartedAt ?? end.timestampMillis
        if let stopped = stopStartedAt, let rode = ridingAt, rode - stopped >= stopTimeoutMillis { endTime = rode }
        endTime = max(endTime, start.timestampMillis)
        // A weak last fix can be a mile off, so end at the last place the route really reached.
        let place = end.accuracy > maxGoodAccuracy ? (filter.lastAccepted ?? end) : end
        let drive = CompletedDrive(
            startTimeMillis: start.timestampMillis, endTimeMillis: endTime,
            startLatitude: start.latitude, startLongitude: start.longitude,
            endLatitude: place.latitude, endLongitude: place.longitude,
            distanceMiles: miles, path: path
        )
        reset()
        // Where this drive ended is where the next one will most likely start.
        if end.accuracy <= maxGoodAccuracy {
            var parked = end
            parked.speed = 0
            lastStationary = parked
        }
        return drive
    }
}
