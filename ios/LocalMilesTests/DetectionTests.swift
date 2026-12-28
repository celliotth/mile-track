import XCTest
@testable import LocalMiles

// Ports of the Android app's detection tests, plus its whole-ride simulator.

private func gps(_ t: Int64, _ lat: Double, _ lon: Double, _ speed: Double, _ accuracy: Double, _ inVehicle: Bool? = nil,
                 hasSpeed: Bool = true, satellite: Bool = false) -> GpsSample {
    GpsSample(timestampMillis: t, latitude: lat, longitude: lon, speed: speed, accuracy: accuracy, inVehicle: inVehicle, hasSpeed: hasSpeed, satellite: satellite)
}

/// About 111 m per step.
private func fix(_ t: Int64, _ step: Int, _ speed: Double, accuracy: Double = 8) -> GpsSample {
    gps(t, 36 + Double(step) * 0.001, -95.9, speed, accuracy)
}

final class DriveDetectionEngineTests: XCTestCase {
    /// Drives ten steps at speed, five seconds apart; returns the time of the next fix.
    private func drive(_ engine: DriveDetectionEngine, _ steps: ClosedRange<Int> = 0...10) -> Int64 {
        var t: Int64 = 0
        for i in steps { _ = engine.onSample(fix(t, i, 8)); t += 5_000 }
        return t
    }

    func testStartsOnSpeedAndEndsAfterStopTimeout() {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 60_000)
        XCTAssertNil(engine.onSample(gps(0, 37, -121.998, 8, 10, false)))
        XCTAssertNil(engine.onSample(gps(30_000, 37, -121.998, 8, 10, false)))
        XCTAssertEqual(engine.phase, .driving)
        XCTAssertNil(engine.onSample(gps(60_000, 37, -122, 0.5, 10, false)))
        XCTAssertNil(engine.onSample(gps(90_000, 37, -122, 0.5, 10, false)))
        XCTAssertGreaterThan(engine.onSample(gps(120_000, 37, -122, 0.5, 10, false))?.distanceMiles ?? 0, 0.1)
        XCTAssertEqual(engine.phase, .idle)
    }

    func testStartsOnInVehicleHint() {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 1_000)
        _ = engine.onSample(gps(0, 40, -75, 0, 8, true))
        _ = engine.onSample(gps(5_000, 40.001, -75, 6, 8, true))
        XCTAssertEqual(engine.phase, .driving)
        _ = engine.onSample(gps(10_000, 40.002, -75, 6, 8, true))
        let first = engine.onSample(gps(15_000, 40.002, -75, 0.5, 8, false))
        XCTAssertNotNil(first ?? engine.onSample(gps(17_000, 40.002, -75, 0.5, 8, false)))
    }

    func testBackfillsStartToLastStationaryFix() {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 60_000)
        for (t, step, speed) in [(0, 0, 0.0), (20_000, 1, 3), (40_000, 3, 5), (60_000, 6, 7), (65_000, 7, 7.5)] { _ = engine.onSample(fix(Int64(t), step, speed)) }
        XCTAssertEqual(engine.phase, .driving)
        XCTAssertEqual(engine.activeStartMillis, 0)
        XCTAssertEqual(engine.activePath.count, 5)
        XCTAssertGreaterThan(engine.activeMiles, 0.45)
    }

    func testStaleParkedFixGivesStartPlaceWithEstimatedTime() {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 60_000)
        let hour: Int64 = 3_600_000
        _ = engine.onSample(fix(0, 0, 0))
        _ = engine.onSample(fix(hour, 5, 7))
        _ = engine.onSample(fix(hour + 5_000, 6, 7))
        XCTAssertTrue((hour - 90_000...hour - 50_000).contains(engine.activeStartMillis!))
        XCTAssertEqual(engine.activePath[0].latitude, 36, accuracy: 1e-9)
    }

    func testIgnoresFarAwayStaleAnchorAndInaccurateIdleFixes() {
        let far = DriveDetectionEngine(), rough = DriveDetectionEngine()
        _ = far.onSample(fix(0, 0, 0))
        _ = far.onSample(fix(3_600_000, 50, 7))
        _ = far.onSample(fix(3_605_000, 51, 7))
        XCTAssertEqual(far.activeStartMillis, 3_600_000)
        _ = rough.onSample(fix(0, 0, 0, accuracy: 400))
        _ = rough.onSample(fix(20_000, 2, 7))
        _ = rough.onSample(fix(25_000, 3, 7))
        XCTAssertEqual(rough.activeStartMillis, 20_000)
    }

    func testNextDriveStartsWhereTheLastEnded() {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 30_000)
        let t = drive(engine)
        _ = engine.onSample(fix(t, 10, 0))
        let done = engine.onSample(fix(t + 35_000, 10, 0))
        XCTAssertGreaterThanOrEqual(done?.path.count ?? 0, 10)
        XCTAssertEqual(done?.endTimeMillis, t, "ends when the car stopped, not when the timeout noticed")
        _ = engine.onSample(fix(t + 635_000, 12, 7))
        _ = engine.onSample(fix(t + 640_000, 13, 7))
        XCTAssertEqual(engine.activePath[0].latitude, 36.010, accuracy: 1e-9)
    }

    func testCheckTimeoutEndsDriveWhenNoFixesArrive() {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 300_000)
        let last = drive(engine) - 5_000
        XCTAssertNil(engine.checkTimeout(last + 60_000))
        XCTAssertEqual(engine.checkTimeout(last + 301_000)?.endTimeMillis, last)
        XCTAssertEqual(engine.phase, .idle)
    }

    func testSnapshotSurvivesARestart() throws {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 300_000)
        var t = drive(engine, 0...6)
        let saved = try JSONDecoder().decode(EngineSnapshot.self, from: JSONEncoder().encode(XCTUnwrap(engine.snapshot())))
        let revived = DriveDetectionEngine(stopTimeoutMillis: 300_000)
        revived.restore(saved)
        XCTAssertEqual(revived.activeMiles, engine.activeMiles, accuracy: 1e-9)
        XCTAssertEqual(revived.activePath, engine.activePath)
        for i in 7...12 { _ = revived.onSample(fix(t, i, 8)); t += 5_000 }
        _ = revived.onSample(fix(t, 12, 0))
        let done = revived.onSample(fix(t + 301_000, 12, 0))
        XCTAssertEqual(done?.startTimeMillis, 0)
        XCTAssertGreaterThan(done?.distanceMiles ?? 0, 0.8)
    }

    func testEndDriveButton() {
        let engine = DriveDetectionEngine(stopTimeoutMillis: 300_000)
        let t = drive(engine)
        XCTAssertEqual(engine.forceComplete(t + 2_000)?.endTimeMillis, t + 2_000)
        XCTAssertNil(engine.snapshot())
    }

    /// Drives north with a fix every `step` seconds.
    private final class Ride {
        let engine: DriveDetectionEngine
        let inVehicle: Bool?
        let step: Int
        var t: Int64 = 0
        var lat = 40.0
        var completed: [CompletedDrive] = []

        init(stop: Int64 = 60_000, inVehicle: Bool?, step: Int = 5) {
            engine = DriveDetectionEngine(stopTimeoutMillis: stop)
            self.inVehicle = inVehicle
            self.step = step
        }

        func go(_ seconds: Int, _ mps: Double, reported: Double? = nil, accuracy: Double = 8) {
            let speed = reported ?? mps
            for _ in 0..<(seconds / step) {
                t += Int64(step) * 1_000
                lat += mps * Double(step) / 111_195
                if let d = engine.onSample(gps(t, lat, -75, speed, accuracy, inVehicle, hasSpeed: speed > 0 || mps == 0)) { completed.append(d) }
            }
        }

        func still(_ fixes: Int, accuracy: Double) {
            for _ in 0..<fixes {
                t += 5_000
                if let d = engine.onSample(gps(t, lat, -75, 0, accuracy, nil, hasSpeed: false)) { completed.append(d) }
            }
        }

        func silence(minutes: Int) {
            for _ in 0..<minutes {
                t += 60_000
                if let d = engine.checkTimeout(t) { completed.append(d) }
            }
        }
    }

    func testEndsWhileStillMarkedInVehicleAndStaysEnded() {
        let ride = Ride(inVehicle: true)
        ride.go(60, 12)
        ride.go(100, 0, reported: 0.3)
        XCTAssertEqual(ride.completed.count, 1)
        XCTAssertEqual(ride.engine.phase, .idle)
    }

    func testCrawlingTrafficDoesNotSplitTheDrive() {
        let ride = Ride(inVehicle: true)
        ride.go(120, 15)
        ride.go(300, 1.3)
        ride.go(120, 15)
        XCTAssertEqual(ride.completed.count, 0)
        XCTAssertEqual(ride.engine.phase, .driving)
    }

    func testMovingFixesWithoutASpeedDoNotSplitTheDrive() {
        for hint in [true, nil] as [Bool?] {
            let ride = Ride(inVehicle: hint)
            ride.go(120, 15)
            ride.go(300, 15, reported: 0, accuracy: 20)
            ride.go(120, 15)
            XCTAssertEqual(ride.completed.count, 0)
            XCTAssertEqual(ride.engine.phase, .driving)
        }
    }

    func testLosingGpsAtSpeedKeepsTheDriveButStillEndsIt() {
        let ride = Ride(inVehicle: true)
        ride.go(120, 25)
        ride.silence(minutes: 3)
        XCTAssertEqual(ride.completed.count, 0)
        ride.go(60, 25)
        ride.silence(minutes: 6)
        XCTAssertEqual(ride.completed.count, 1)
    }

    func testParkingWalkingAwayAndWanderingGpsAllEndTheDrive() {
        let parked = Ride(inVehicle: true)
        parked.go(120, 15)
        parked.go(10, 2)
        parked.silence(minutes: 1)
        XCTAssertEqual(parked.completed.count, 1)

        let walking = Ride(inVehicle: false)
        walking.go(120, 15)
        walking.go(180, 1.4)
        XCTAssertEqual(walking.completed.count, 1)

        let wander = Ride(inVehicle: true)
        wander.go(120, 15)
        let lat = wander.lat
        for i in 0..<24 {
            wander.lat = lat + (i % 2 == 0 ? 0.0007 : 0)
            wander.go(5, 0, accuracy: 40)
        }
        XCTAssertEqual(wander.completed.count, 1)
    }

    func testWifiJumpsAndWalkingDoNotStartADrive() {
        let home = DriveDetectionEngine()
        for i in 0..<60 { _ = home.onSample(gps(Int64(i) * 20_000, 40 + Double(i % 2) * 0.005, -75, 0, 30)) }
        XCTAssertEqual(home.phase, .idle)
        let walk = Ride(inVehicle: nil)
        walk.go(900, 1.5, reported: 0)
        XCTAssertEqual(walk.engine.phase, .idle)
    }

    func testWeakFixesMidDriveAreNotAStop() {
        let ride = Ride(stop: 300_000, inVehicle: nil)
        ride.go(120, 10, accuracy: 26)
        ride.go(10, 10, reported: 0, accuracy: 87)
        ride.go(600, 10, reported: 0, accuracy: 1100)
        ride.go(60, 10, accuracy: 26)
        XCTAssertEqual(ride.completed.count, 0)
        XCTAssertEqual(ride.engine.phase, .driving)
        XCTAssertEqual(ride.engine.activeMiles, 7900 / 1609.34, accuracy: 0.1)
    }

    func testARealStopFollowedByWeakFixesStillEnds() {
        for accuracy in [60.0, 400] {
            let ride = Ride(stop: 300_000, inVehicle: nil)
            ride.go(120, 10)
            ride.go(10, 0)
            ride.still(62, accuracy: accuracy)
            XCTAssertEqual(ride.completed.count, 1, "±\(accuracy) m")
        }
    }

    func testFixSelector() {
        var s = FixSelector()
        XCTAssertTrue(s.use(gps(0, 36, -95, 10, 10)))
        XCTAssertTrue(s.use(gps(2_000, 36, -95, 10, 10, satellite: true)))
        XCTAssertFalse(s.use(gps(10_000, 36, -95, 10, 10)))
        XCTAssertTrue(s.use(gps(17_000, 36, -95, 10, 10)))
        XCTAssertFalse(s.use(gps(16_000, 36, -95, 10, 10, satellite: true)))
    }

    func testDistanceFilter() {
        var f = GpsDistanceFilter()
        XCTAssertEqual(f.add(gps(0, 37.7749, -122.4194, 5, 8)), .accepted)
        XCTAssertEqual(f.add(gps(1_000, 37.7749, -122.4194, 5, 80)), .rejected)
        XCTAssertEqual(f.add(gps(2_000, 37.77491, -122.41941, 5, 8)), .rejected)
        XCTAssertEqual(f.add(gps(120_000, 37.7849, -122.4194, 10, 8)), .accepted)
        XCTAssertGreaterThan(f.totalMeters, 1000)
    }
}

/// Whole rides through the same path as on the phone, with realistic satellite and Wi-Fi error.
final class PhoneReplayTests: XCTestCase {
    private enum Wifi: CaseIterable { case normal, travelsWithCar, rough, silent }

    private struct Random {
        var state: UInt64
        mutating func unit() -> Double { // SplitMix64
            state &+= 0x9E3779B97F4A7C15
            var z = state
            z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9
            z = (z ^ (z >> 27)) &* 0x94D049BB133111EB
            return Double((z ^ (z >> 31)) >> 11) / Double(1 << 53)
        }
        mutating func gaussian() -> Double { sqrt(-2 * log(max(unit(), 1e-12))) * cos(2 * .pi * unit()) }
    }

    private final class Phone {
        let engine: DriveDetectionEngine
        var selector = FixSelector()
        var random: Random
        var drives: [CompletedDrive] = []
        var second = 0, north = 0.0, east = 0.0, heading = 0.0, driven = 0.0, driftNorth = 0.0, driftEast = 0.0
        var t: Int64 { Int64(second) * 1_000 }

        init(_ seed: Int, stopMinutes: Double = 5) {
            engine = DriveDetectionEngine(stopTimeoutMillis: Int64(stopMinutes * 60_000))
            random = Random(state: UInt64(seed) * 7919)
        }

        func go(_ seconds: Int, _ mps: Double, gps on: Bool = true, wifi: Wifi = .normal, error: Double = 6, motion: DriveDetectionEngine.Motion? = nil) {
            let spot = (north, east)
            for _ in 0..<seconds {
                second += 1
                if mps > 0 { heading += random.gaussian() * 0.01 }
                north += mps * cos(heading)
                // A degree of longitude shrinks further north, which matters after a 500 mile flight.
                east += mps * sin(heading) * cos(36 * .pi / 180) / cos((36 + north / 111_195) * .pi / 180)
                driven += mps
                driftNorth = driftNorth * 0.98 + random.gaussian() * error * 0.14
                driftEast = driftEast * 0.98 + random.gaussian() * error * 0.14
                if on, second % 2 == 0 { deliver(north + driftNorth, east + driftEast, abs(mps + random.gaussian() * 0.25), error * 1.5, true) }
                if second % 10 == 0 {
                    switch wifi {
                    case .normal: deliver(north + noise(12), east + noise(12), 0, 25, false)
                    case .travelsWithCar: deliver(spot.0 + noise(5), spot.1 + noise(5), 0, 20, false)
                    case .silent: break
                    case .rough: deliver(north + noise(400), east + noise(400), 0, 900, false)
                    }
                }
                if second % 5 == 0, let motion { engine.onMotion(motion, t) }
                if second % 60 == 0, let d = engine.checkTimeout(t) { drives.append(d) }
            }
        }

        private func noise(_ size: Double) -> Double { random.gaussian() * size }

        private func deliver(_ n: Double, _ e: Double, _ speed: Double, _ accuracy: Double, _ satellite: Bool) {
            let s = gps(t + (satellite ? 1 : 0), 36 + n / 111_195, -95 + e / (111_195 * cos(36 * .pi / 180)), speed, accuracy, nil, hasSpeed: satellite, satellite: satellite)
            if selector.use(s), let d = engine.onSample(s) { drives.append(d) }
        }

        func assertOneDrive(_ name: String, tolerance: Double = 0.03, line: UInt = #line) {
            XCTAssertEqual(drives.count, 1, name, line: line)
            let miles = driven / 1609.344
            XCTAssertEqual(drives.first?.distanceMiles ?? 0, miles, accuracy: miles * tolerance, name, line: line)
        }
    }

    func testHighwayRideWithWifiThatRidesAlong() {
        for seed in 1...10 {
            let phone = Phone(seed)
            phone.go(120, 0)
            phone.go(3_600, 29, wifi: .travelsWithCar)
            phone.go(400, 0, wifi: .travelsWithCar)
            phone.assertOneDrive("seed \(seed)")
        }
    }

    func testCityDriveWithRedLightsAndCrawlingTraffic() {
        for seed in 1...10 {
            let phone = Phone(seed)
            for _ in 0..<12 { phone.go(60, 13); phone.go(60, 0) }
            for _ in 0..<10 { phone.go(15, 3); phone.go(45, 0) }
            phone.go(120, 13)
            phone.go(400, 0)
            phone.assertOneDrive("seed \(seed)", tolerance: 0.05)
        }
    }

    func testTunnelKeepsOneDriveWithTheRightMiles() {
        for seed in 1...10 {
            for wifi in Wifi.allCases {
                let phone = Phone(seed)
                phone.go(600, 25, wifi: wifi)
                phone.go(180, 25, gps: false, wifi: wifi)
                phone.go(600, 25, wifi: wifi)
                phone.go(400, 0, wifi: wifi)
                phone.assertOneDrive("\(wifi), seed \(seed)", tolerance: 0.05)
            }
        }
    }

    func testParkingInAGarageEndsTheDrive() {
        for seed in 1...10 {
            let phone = Phone(seed)
            phone.go(900, 13)
            phone.go(60, 3, gps: false)
            phone.go(1_200, 0, gps: false)
            phone.assertOneDrive("seed \(seed)", tolerance: 0.05)
        }
    }

    func testParkedAndWalkingPhonesRecordNothing() {
        for seed in 1...10 {
            let phone = Phone(seed)
            phone.go(1_800, 0)
            phone.go(1_800, 1.4)
            phone.go(1_800, 0, error: 20)
            XCTAssertEqual(phone.drives.count, 0, "seed \(seed)")
            XCTAssertEqual(phone.engine.phase, .idle, "seed \(seed)")
        }
    }

    // MARK: GPS missing for longer: the motion sensor decides (Android's cases from Dec 28)

    private func each(_ ride: (Phone, String) -> Void) { for seed in 1...10 { ride(Phone(seed), "seed \(seed)") } }

    func testMotionSensorKeepsARideWithoutGpsTogether() {
        for (motion, drives) in [(DriveDetectionEngine.Motion.riding, 1), (nil, 2)] as [(DriveDetectionEngine.Motion?, Int)] {
            each { phone, name in
                phone.go(600, 25)
                phone.go(1_200, 25, gps: false, wifi: .travelsWithCar, motion: motion)
                phone.go(600, 25)
                phone.go(400, 0)
                XCTAssertEqual(phone.drives.count, drives, name)
            }
        }
    }

    func testNinetyMinutesWithoutGpsIsOneDrive() {
        each { phone, name in
            phone.go(600, 25)
            phone.go(5_400, 25, gps: false, wifi: .travelsWithCar, motion: .riding)
            phone.go(600, 25)
            phone.go(400, 0)
            XCTAssertEqual(phone.drives.count, 1, name)
            let miles = phone.driven / 1609.344, got = phone.drives.first?.distanceMiles ?? 0
            // The gap is counted as a straight line, so bends in it are lost.
            XCTAssertTrue(got <= miles * 1.02 && got >= miles * 0.6, "\(name): \(got) of \(miles)")
        }
    }

    func testGpsComingBackAtARedLightDoesNotEndTheDrive() {
        each { phone, name in
            phone.go(600, 25)
            phone.go(40, 0)
            phone.go(1_200, 25, gps: false, wifi: .silent, motion: .riding)
            phone.go(60, 0)
            phone.go(600, 25)
            phone.go(400, 0)
            XCTAssertEqual(phone.drives.count, 1, name)
        }
    }

    func testEndTimeWithoutGps() {
        func check(_ end: Double, _ within: Double = 45_000, line: UInt = #line, _ ride: (Phone) -> Void) {
            each { phone, name in
                ride(phone)
                XCTAssertEqual(phone.drives.count, 1, name, line: line)
                XCTAssertEqual(Double(phone.drives.first?.endTimeMillis ?? 0), end, accuracy: within, name, line: line)
            }
        }
        check(2_400_000) { $0.go(600, 25); $0.go(1_800, 25, gps: false, wifi: .travelsWithCar, motion: .riding); $0.go(700, 0, gps: false, wifi: .travelsWithCar) }
        // Parked in a garage, walked in, then the phone feels like a ride again.
        check(900_000) { $0.go(900, 13); $0.go(60, 0, gps: false); $0.go(60, 0, gps: false, motion: .walking); $0.go(400, 0, gps: false, motion: .riding) }
        // Working GPS decides, whatever the motion sensor says.
        check(900_000, 15_000) { $0.go(900, 13); $0.go(400, 0, motion: .riding) }
    }

    func testMotionSensorCannotHoldADriveOpenAllDay() {
        each { phone, name in
            phone.go(900, 13)
            phone.go(3 * 3_600, 0, gps: false, motion: .riding)
            XCTAssertEqual(phone.drives.count, 1, name)
        }
    }

    func testFlightIsNotRecordedAndTheDriveToTheAirportStays() {
        each { phone, name in
            phone.go(1_200, 25)
            phone.go(3_600, 0)
            phone.assertOneDrive("to the airport, \(name)")
            phone.go(600, 7)
            for (seconds, speed) in [(10, 30.0), (10, 55), (120, 80), (3_600, 230), (300, 75), (20, 40), (600, 7), (1_800, 0)] { phone.go(seconds, speed) }
            XCTAssertTrue(phone.drives.dropFirst().allSatisfy { $0.distanceMiles < 3 }, name)
            XCTAssertLessThanOrEqual(phone.drives.count, 2, name)
            let before = phone.drives.count
            phone.go(900, 25)
            phone.go(400, 0)
            XCTAssertEqual(phone.drives.count, before + 1, name)
            XCTAssertEqual(phone.drives.last?.distanceMiles ?? 0, 900 * 25 / 1609.344, accuracy: 0.5, name)
        }
    }

    func testAVeryFastCarIsStillOneDrive() {
        each { phone, name in
            phone.go(600, 25)
            phone.go(120, 50)
            phone.go(600, 25)
            phone.go(400, 0)
            phone.assertOneDrive(name)
        }
    }

    func testWalkingAwayAddsNoMiles() {
        for seed in 1...10 {
            let phone = Phone(seed)
            phone.go(900, 13)
            let driven = phone.driven
            phone.go(30, 0)
            phone.go(900, 1.4)
            phone.driven = driven
            phone.assertOneDrive("seed \(seed)", tolerance: 0.06)
        }
    }
}

final class RoadTripTests: XCTestCase {
    private func leg(_ id: Int64, _ start: Int64, _ end: Int64, _ from: (Double, Double), _ to: (Double, Double), _ miles: Double) -> TripLeg {
        TripLeg(id: id, startMillis: start * 60_000, endMillis: end * 60_000, startLatitude: from.0, startLongitude: from.1,
                endLatitude: to.0, endLongitude: to.1, distanceMiles: miles)
    }

    private lazy var first = leg(1, 0, 90, (37, -96), (36, -96), 76)

    func testJoinsAGasStopButNotTurnsErrandsOrSavedPlaces() {
        let on = leg(2, 115, 200, (36, -96), (35, -96), 76)
        XCTAssertTrue(RoadTripPolicy.shouldAutoJoin(first, on, []))
        XCTAssertFalse(RoadTripPolicy.shouldAutoJoin(first, on, [Place(name: "Client", latitude: 36, longitude: -96)]))
        XCTAssertFalse(RoadTripPolicy.shouldAutoJoin(first, leg(2, 110, 200, (36, -96), (37, -96), 76), []), "heading back")
        XCTAssertFalse(RoadTripPolicy.shouldAutoJoin(first, leg(2, 110, 200, (36, -96), (36, -95), 60), []), "sharp turn")
        XCTAssertFalse(RoadTripPolicy.shouldAutoJoin(first, leg(2, 115, 200, (35.98, -96), (35, -96), 74), []), "restarted elsewhere")
        let lunch = leg(2, 160, 240, (36, -96), (35, -96), 76)
        XCTAssertFalse(RoadTripPolicy.shouldAutoJoin(first, lunch, []))
        XCTAssertTrue(RoadTripPolicy.shouldSuggest(first, lunch, []))
    }

    func testARealRoadTripJoinsWhole() {
        let hoover = (33.378, -86.811), lorna = (33.395, -86.8), andalusia = (31.31, -86.47)
        let legs = [
            leg(1, 481, 581, (36.05, -95.79), (35.47, -94.4), 119.8), leg(2, 593, 736, (35.47, -94.4), (34.78, -91.58), 190.7),
            leg(3, 764, 1050, (34.78, -91.58), hoover, 347), leg(4, 1089, 1103, hoover, lorna, 2.7),
            leg(5, 1117, 1263, lorna, andalusia, 172.9), leg(6, 1275, 1280, andalusia, (31.3, -86.5), 2.6),
        ]
        XCTAssertEqual(RoadTripPolicy.suggestionGroups(legs.reversed(), [], dismissed: []), [[1, 2, 3, 4, 5]])
        XCTAssertEqual(RoadTripPolicy.suggestionGroups(legs, [], dismissed: ["1-2"]).first, [2, 3, 4, 5])

        // The same day recorded leg by leg ends up as one trip, and the short drive after arriving stays apart.
        let ledger = Ledger()
        for l in legs {
            _ = ledger.save(CompletedDrive(startTimeMillis: l.startMillis, endTimeMillis: l.endMillis, startLatitude: l.startLatitude, startLongitude: l.startLongitude,
                                           endLatitude: l.endLatitude, endLongitude: l.endLongitude, distanceMiles: l.distanceMiles), pro: false)
        }
        let miles = ledger.data.drives.map(\.distanceMiles).sorted()
        XCTAssertEqual(miles.count, 2)
        XCTAssertEqual(miles.first ?? 0, 2.6, accuracy: 0.01)
        XCTAssertEqual(miles.last ?? 0, 833.1, accuracy: 0.1)
    }

    func testJoinPolicy() {
        func at(_ minute: Int64, _ lat: Double) -> TripLeg { leg(1, minute, minute, (lat, -95.9), (lat, -95.9), 1) }
        let ten: Int64 = 600_000
        XCTAssertTrue(TripJoinPolicy.shouldJoin(previous: at(0, 36), next: at(6, 36.0005), maxStopMillis: ten))
        XCTAssertTrue(TripJoinPolicy.shouldJoin(previous: at(2, 36), next: at(1, 36), maxStopMillis: ten))
        XCTAssertFalse(TripJoinPolicy.shouldJoin(previous: at(0, 36), next: at(25, 36), maxStopMillis: ten))
        XCTAssertFalse(TripJoinPolicy.shouldJoin(previous: at(0, 36), next: at(1, 36.02), maxStopMillis: ten))
        XCTAssertFalse(TripJoinPolicy.shouldJoin(previous: at(0, 36), next: at(1, 36), maxStopMillis: 0))
        func unseen(_ minutes: Int64, _ miles: Double) -> Double {
            TripJoinPolicy.unseenDrivingMiles(previous: at(0, 30.9), next: at(minutes, 30.9 - miles / 69.09), maxStopMillis: ten)
        }
        XCTAssertEqual(unseen(18, 14), 14, accuracy: 0.1)
        for (minutes, miles) in [(40, 14.0), (18, 1), (18, 60)] { XCTAssertEqual(unseen(Int64(minutes), miles), 0) }
    }
}
