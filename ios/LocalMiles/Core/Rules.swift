import Foundation

struct RuleSuggestion: Equatable, Identifiable {
    var place: Place
    var category: DriveCategory
    var count: Int
    var id: String { "\(place.id)-\(category.rawValue)" }
}

enum RulesEngine {
    /// The first enabled rule the trip matches.
    static func match(_ leg: TripLeg, rules: [Rule], places: [Place]) -> Rule? {
        rules.first { rule in
            guard rule.enabled, !rule.suggested, let place = places.first(where: { $0.id == rule.placeId }) else { return false }
            return touches(rule.anchor, leg, place, rule.radiusMeters)
        }
    }

    /// Whether the trip starts and/or ends (per `anchor`) within `radius` of the place.
    static func touches(_ anchor: RuleAnchor, _ leg: TripLeg, _ place: Place, _ radius: Double) -> Bool {
        func near(_ lat: Double, _ lon: Double) -> Bool {
            // 0,0 means the trip has no recorded location.
            (lat != 0 || lon != 0) && Geo.meters(lat, lon, place.latitude, place.longitude) <= radius
        }
        switch anchor {
        case .start: return near(leg.startLatitude, leg.startLongitude)
        case .end: return near(leg.endLatitude, leg.endLongitude)
        case .either: return near(leg.startLatitude, leg.startLongitude) || near(leg.endLatitude, leg.endLongitude)
        }
    }

    /// Weekday trips inside work hours are Business, others Personal unless a place rule says otherwise.
    static func applyWorkHours(_ category: DriveCategory?, startMillis: Int64, start: ClockTime, end: ClockTime,
                               calendar: Calendar = .current) -> DriveCategory {
        // A place rule that says "volunteer" (e.g. the troop meeting hall) beats work hours.
        if category == .volunteer { return .volunteer }
        let fallback = category ?? .personal
        let date = Date(millis: startMillis)
        let weekday = calendar.component(.weekday, from: date)
        if weekday == 1 || weekday == 7 { return fallback }
        let c = calendar.dateComponents([.hour, .minute], from: date)
        let minutes = c.hour! * 60 + c.minute!
        return minutes >= start.minutes && minutes <= end.minutes ? .business : fallback
    }

    /// Places with three or more trips sorted the same way.
    static func suggest(_ drives: [Drive], places: [Place], minRepeats: Int = 3) -> [RuleSuggestion] {
        var result: [RuleSuggestion] = []
        for place in places {
            for category in [DriveCategory.business, .personal, .volunteer] {
                let count = drives.filter { $0.category == category && touches(.either, $0.leg, place, place.radiusMeters) }.count
                if count >= minRepeats { result.append(RuleSuggestion(place: place, category: category, count: count)) }
            }
        }
        return result
    }
}

enum PlaceNames {
    /// The saved place this point falls inside (the closest one when places overlap).
    static func place(at lat: Double, _ lon: Double, _ places: [Place]) -> Place? {
        if lat == 0 && lon == 0 { return nil }
        return places
            .map { ($0, Geo.meters(lat, lon, $0.latitude, $0.longitude)) }
            .filter { $0.1 <= $0.0.radiusMeters }
            .min { $0.1 < $1.1 }?.0
    }

    static func name(at lat: Double, _ lon: Double, _ places: [Place]) -> String? {
        place(at: lat, lon, places.filter { !$0.name.isEmpty })?.name
    }
}
