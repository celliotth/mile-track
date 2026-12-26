import Foundation

/// Decides whether a just-finished trip continues the previous one after a short stop.
enum TripJoinPolicy {
    /// Allows for the new trip's backfilled start being a little before the old trip's end.
    static let clockSlop: Int64 = 2 * 60_000

    static func shouldJoin(previous p: TripLeg, next n: TripLeg, maxStopMillis: Int64) -> Bool {
        if maxStopMillis <= 0 { return false }
        let stop = n.startMillis - p.endMillis
        if stop < -clockSlop || stop > maxStopMillis { return false }
        return Geo.meters(p.endLatitude, p.endLongitude, n.startLatitude, n.startLongitude) <= 500
    }

    /// Miles driven between two trips while the app couldn't see the car, or 0 if they aren't one ride.
    static func unseenDrivingMiles(previous p: TripLeg, next n: TripLeg, maxStopMillis: Int64) -> Double {
        let elapsed = n.startMillis - p.endMillis
        if maxStopMillis <= 0 || elapsed <= 0 || elapsed > 60 * 60_000 { return 0 }
        let meters = Geo.meters(p.endLatitude, p.endLongitude, n.startLatitude, n.startLongitude)
        let average = meters / (Double(elapsed) / 1000)
        // Hardly moved, slower than ~15 mph, or faster than ~100 mph (a flight or a bad fix).
        if meters < 500 || average < 6.7 || average > 45 { return 0 }
        let possibleStop = elapsed - Int64(meters / 27 * 1000) // ~60 mph
        return possibleStop <= maxStopMillis ? Geo.miles(meters) : 0
    }
}

/// One recorded trip, reduced to what joining and road trip detection need.
struct TripLeg: Equatable {
    var id: Int64
    var startMillis: Int64
    var endMillis: Int64
    var startLatitude: Double
    var startLongitude: Double
    var endLatitude: Double
    var endLongitude: Double
    var distanceMiles: Double
}

extension Drive {
    var leg: TripLeg {
        TripLeg(id: id, startMillis: startTimeMillis, endMillis: endTimeMillis, startLatitude: startLatitude,
                startLongitude: startLongitude, endLatitude: endLatitude, endLongitude: endLongitude, distanceMiles: distanceMiles)
    }
}

extension CompletedDrive {
    var leg: TripLeg {
        TripLeg(id: 0, startMillis: startTimeMillis, endMillis: endTimeMillis, startLatitude: startLatitude,
                startLongitude: startLongitude, endLatitude: endLatitude, endLongitude: endLongitude, distanceMiles: distanceMiles)
    }
}

/// Spots road trips that got split by a longer stop. Port of RoadTripPolicy.kt.
enum RoadTripPolicy {
    static let autoJoinMaxStop: Int64 = 45 * 60_000
    static let suggestMaxStop: Int64 = 3 * 60 * 60_000
    static let minPreviousMiles = 20.0
    static let minNextAuto = 10.0
    static let minNextSuggest = 3.0
    static let maxRestartGap = 800.0
    static let maxHopReach = 8_000.0

    static func shouldAutoJoin(_ previous: TripLeg, _ next: TripLeg, _ places: [Place]) -> Bool {
        continues(previous, next, places, autoJoinMaxStop, minNextAuto)
    }

    static func shouldSuggest(_ previous: TripLeg, _ next: TripLeg, _ places: [Place]) -> Bool {
        continues(previous, next, places, suggestMaxStop, minNextSuggest)
    }

    /// True when `hop` is a short drive around town between two road trip legs.
    static func shouldAutoBridge(_ before: TripLeg, _ hop: TripLeg, _ next: TripLeg, _ places: [Place]) -> Bool {
        bridges(before, hop, next, places, autoJoinMaxStop, minNextAuto)
    }

    static func shouldSuggestBridge(_ before: TripLeg, _ hop: TripLeg, _ next: TripLeg, _ places: [Place]) -> Bool {
        bridges(before, hop, next, places, suggestMaxStop, minNextSuggest)
    }

    private static func bridges(_ before: TripLeg, _ hop: TripLeg, _ next: TripLeg, _ places: [Place],
                                _ maxStop: Int64, _ minNext: Double) -> Bool {
        if hop.distanceMiles >= minNextAuto || before.distanceMiles < minPreviousMiles { return false }
        let stop = hop.startMillis - before.endMillis
        if stop < -TripJoinPolicy.clockSlop || stop > maxStop { return false }
        if Geo.meters(before.endLatitude, before.endLongitude, hop.startLatitude, hop.startLongitude) > maxRestartGap { return false }
        if Geo.meters(before.endLatitude, before.endLongitude, hop.endLatitude, hop.endLongitude) > maxHopReach { return false }
        if places.contains(where: { isInside($0, before.endLatitude, before.endLongitude) }) { return false }
        // Judge the next leg against the whole trip so far, ending where the hop ended.
        var soFar = before
        soFar.endMillis = hop.endMillis
        soFar.endLatitude = hop.endLatitude
        soFar.endLongitude = hop.endLongitude
        soFar.distanceMiles += hop.distanceMiles
        return continues(soFar, next, places, maxStop, minNext)
    }

    private static func continues(_ p: TripLeg, _ n: TripLeg, _ places: [Place], _ maxStop: Int64, _ minNext: Double) -> Bool {
        let stop = n.startMillis - p.endMillis
        if stop < -TripJoinPolicy.clockSlop || stop > maxStop { return false }
        if p.distanceMiles < minPreviousMiles || n.distanceMiles < minNext { return false }
        if Geo.meters(p.endLatitude, p.endLongitude, n.startLatitude, n.startLongitude) > maxRestartGap { return false }
        if places.contains(where: { isInside($0, p.endLatitude, p.endLongitude) }) { return false }
        let before = bearing(p.startLatitude, p.startLongitude, p.endLatitude, p.endLongitude)
        let after = bearing(n.startLatitude, n.startLongitude, n.endLatitude, n.endLongitude)
        // Long trips curve more over their length, so allow more.
        if angle(before, after) > (p.distanceMiles >= 150 ? 90 : 70) { return false }
        // Still getting farther from where the trip started, not looping back toward it.
        let reachedBefore = Geo.meters(p.startLatitude, p.startLongitude, p.endLatitude, p.endLongitude)
        let reachedAfter = Geo.meters(p.startLatitude, p.startLongitude, n.endLatitude, n.endLongitude)
        return reachedAfter > reachedBefore
    }

    /// Groups of trips (oldest first, by id) that look like one road trip and haven't been joined.
    static func suggestionGroups(_ legs: [TripLeg], _ places: [Place], dismissed: Set<String>) -> [[Int64]] {
        let sorted = legs.sorted { $0.startMillis < $1.startMillis }
        var groups: [[Int64]] = []
        var current: [TripLeg] = []
        func close() { if current.count >= 2 { groups.append(current.map(\.id)) } }
        var i = 0
        while i < sorted.count {
            let leg = sorted[i]
            if let first = current.first, let last = current.last, !dismissed.contains(pairKey(last.id, leg.id)) {
                // Measure from the whole road trip so far, so gentle curves add up right.
                var soFar = last
                soFar.startMillis = first.startMillis
                soFar.startLatitude = first.startLatitude
                soFar.startLongitude = first.startLongitude
                soFar.distanceMiles = current.reduce(0) { $0 + $1.distanceMiles }
                if shouldSuggest(soFar, leg, places) {
                    current.append(leg)
                    i += 1
                    continue
                }
                if i + 1 < sorted.count {
                    let after = sorted[i + 1]
                    if !dismissed.contains(pairKey(leg.id, after.id)), shouldSuggestBridge(soFar, leg, after, places) {
                        current += [leg, after]
                        i += 2
                        continue
                    }
                }
            }
            close()
            current = [leg]
            i += 1
        }
        close()
        return groups
    }

    static func pairKey(_ previous: Int64, _ next: Int64) -> String { "\(previous)-\(next)" }

    private static func isInside(_ p: Place, _ lat: Double, _ lon: Double) -> Bool {
        Geo.meters(p.latitude, p.longitude, lat, lon) <= p.radiusMeters
    }

    static func bearing(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        let r = Double.pi / 180
        let y = sin((lon2 - lon1) * r) * cos(lat2 * r)
        let x = cos(lat1 * r) * sin(lat2 * r) - sin(lat1 * r) * cos(lat2 * r) * cos((lon2 - lon1) * r)
        return (atan2(y, x) / r + 360).truncatingRemainder(dividingBy: 360)
    }

    static func angle(_ a: Double, _ b: Double) -> Double {
        let d = abs(a - b).truncatingRemainder(dividingBy: 360)
        return d > 180 ? 360 - d : d
    }
}

/// Divides one trip at a recorded GPS point.
enum TripSplit {
    static func canSplit(_ points: [RoutePoint]) -> Bool { points.count >= 3 }

    /// The point after the longest time gap between points (where tracking paused), else the middle.
    static func suggestedIndex(_ points: [RoutePoint]) -> Int {
        var best = points.count / 2
        var bestGap: Int64 = 0
        for i in 1...(points.count - 2) {
            let gap = points[i].timestampMillis - points[i - 1].timestampMillis
            if gap > bestGap {
                bestGap = gap
                best = i
            }
        }
        return min(max(best, 1), points.count - 2)
    }

    /// Miles on each side of `index`; they always add back up to the trip's recorded miles.
    static func miles(_ points: [RoutePoint], at index: Int, total: Double) -> (first: Double, second: Double) {
        var before = 0.0, after = 0.0
        for i in 1..<points.count {
            let d = Geo.meters(points[i - 1].latitude, points[i - 1].longitude, points[i].latitude, points[i].longitude)
            if i <= index { before += d } else { after += d }
        }
        let sum = before + after
        let first = total * (sum > 0 ? before / sum : Double(index) / Double(points.count - 1))
        return (first, total - first)
    }
}
