import Foundation

// The same data as the Android app (com.miletrack.app), field for field, so backup files can move
// between an Android phone and an iPhone. Times are epoch milliseconds, as on Android.

/// Stored by raw value in backups, so only ever append new values.
enum DriveCategory: String, Codable, CaseIterable, Identifiable {
    case unclassified = "UNCLASSIFIED"
    case personal = "PERSONAL"
    case business = "BUSINESS"
    /// Driving while volunteering for a charitable organization (IRS charitable mileage).
    case volunteer = "VOLUNTEER"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .unclassified: return "Unclassified"
        case .personal: return "Personal"
        case .business: return "Business"
        case .volunteer: return "Volunteer"
        }
    }

    /// Stacking and legend order everywhere.
    static let displayOrder: [DriveCategory] = [.business, .personal, .volunteer, .unclassified]
}

enum RuleAnchor: String, Codable, CaseIterable, Identifiable {
    case start = "START"
    case end = "END"
    /// Trips that start OR end at the place.
    case either = "EITHER"
    var id: String { rawValue }
}

struct Drive: Codable, Equatable, Identifiable {
    var id: Int64 = 0
    var startTimeMillis: Int64
    var endTimeMillis: Int64
    var startLatitude: Double
    var startLongitude: Double
    var endLatitude: Double
    var endLongitude: Double
    var startAddress: String
    var endAddress: String
    var distanceMiles: Double
    var category: DriveCategory
    var purposeNotes: String = ""
    var isManual: Bool = false
    var appliedRuleId: Int64?
    /// Charity, troop, or client this trip was for (IRS records want the organization named).
    var organization: String = ""

    var startDate: Date { Date(millis: startTimeMillis) }
    var endDate: Date { Date(millis: endTimeMillis) }
}

struct Place: Codable, Equatable, Identifiable, Hashable {
    var id: Int64 = 0
    var name: String
    var formattedAddress: String = ""
    var latitude: Double
    var longitude: Double
    var radiusMeters: Double = 200
    /// Default organization/client for trips to or from this place.
    var organization: String = ""
}

struct Rule: Codable, Equatable, Identifiable {
    var id: Int64 = 0
    var placeId: Int64
    var anchor: RuleAnchor
    var category: DriveCategory
    var radiusMeters: Double
    var enabled: Bool = true
    var suggested: Bool = false
}

struct OdometerReading: Codable, Equatable, Identifiable {
    var id: Int64 = 0
    var timestampMillis: Int64
    var reading: Double
    var note: String = ""
}

/// One point of a recorded drive path.
struct RoutePoint: Equatable {
    var timestampMillis: Int64
    var latitude: Double
    var longitude: Double
}

/// Written as `[time, lat, lng]`: routes are most of what is saved.
extension RoutePoint: Codable {
    init(from decoder: Decoder) throws {
        var c = try decoder.unkeyedContainer()
        timestampMillis = try c.decode(Int64.self)
        latitude = try c.decode(Double.self)
        longitude = try c.decode(Double.self)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.unkeyedContainer()
        try c.encode(timestampMillis)
        try c.encode(latitude)
        try c.encode(longitude)
    }
}

extension Date {
    init(millis: Int64) { self.init(timeIntervalSince1970: Double(millis) / 1000) }
    var millis: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
}

/// Minutes since midnight, saved as "HH:mm".
struct ClockTime: Equatable {
    var minutes: Int

    init(_ hour: Int, _ minute: Int) { minutes = hour * 60 + minute }

    /// Reads "09:00" or "09:00:30"; nil when it isn't a time of day.
    init?(_ text: String) {
        let parts = text.split(separator: ":").compactMap { Int($0) }
        guard parts.count >= 2, (0..<24).contains(parts[0]), (0..<60).contains(parts[1]) else { return nil }
        minutes = parts[0] * 60 + parts[1]
    }

    var text: String { String(format: "%02d:%02d", minutes / 60, minutes % 60) }
}

extension ClockTime: Codable {
    init(from decoder: Decoder) throws {
        let text = try decoder.singleValueContainer().decode(String.self)
        guard let time = ClockTime(text) else {
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "Not a time: \(text)"))
        }
        self = time
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(text)
    }
}

/// How long the car must be stopped before a trip ends: 3 to 15 minutes in half-minute steps.
enum StopTimeout {
    static let minMinutes = 3.0
    static let maxMinutes = 15.0
    static let defaultMinutes = 5.0

    static func clean(_ minutes: Double) -> Double {
        guard minutes.isFinite else { return defaultMinutes }
        return min(max((minutes * 2).rounded() / 2, minMinutes), maxMinutes)
    }

    static func millis(_ minutes: Double) -> Int64 { Int64(clean(minutes) * 60_000) }

    /// "5 min", "5.5 min"
    static func label(_ minutes: Double) -> String {
        let m = clean(minutes)
        return m.truncatingRemainder(dividingBy: 1) == 0 ? "\(Int(m)) min" : "\(Int(m)).5 min"
    }
}

/// IRS standard business mileage rates by effective date. Keep in step with IrsMileageRates.kt.
enum IrsRates {
    /// Fixed by statute (26 U.S.C. § 170(i)), so it isn't a user setting.
    static let charitablePerMile = 0.14

    /// (year, month, day the rate took effect, $ per mile)
    private static let business: [(Int, Int, Int, Double)] = [
        (2022, 1, 1, 0.585),
        (2022, 7, 1, 0.625),
        (2023, 1, 1, 0.655),
        (2024, 1, 1, 0.67),
        (2025, 1, 1, 0.70),
        (2026, 1, 1, 0.725),
        (2026, 7, 1, 0.76),
    ]

    private static func row(on date: Date, _ calendar: Calendar) -> (Int, Int, Int, Double) {
        let c = calendar.dateComponents([.year, .month, .day], from: date)
        let key = c.year! * 10_000 + c.month! * 100 + c.day!
        return business.last { $0.0 * 10_000 + $0.1 * 100 + $0.2 <= key } ?? business[0]
    }

    static func businessRate(on date: Date, calendar: Calendar = .current) -> Double { row(on: date, calendar).3 }

    static func effectiveFrom(_ date: Date, calendar: Calendar = .current) -> Date {
        let r = row(on: date, calendar)
        return calendar.date(from: DateComponents(year: r.0, month: r.1, day: r.2))!
    }
}

/// Business $/mile for a trip starting at a given time.
struct MileageRates {
    let useIrs: Bool
    let custom: Double
    var calendar: Calendar = .current

    func business(_ startTimeMillis: Int64) -> Double {
        useIrs ? IrsRates.businessRate(on: Date(millis: startTimeMillis), calendar: calendar) : custom
    }
}

enum PassengerChoice: String, CaseIterable, Identifiable {
    case thisRide = "Just this ride"
    case twoHours = "For 2 hours"
    case untilNoon = "Until noon"
    case restOfDay = "Rest of today"
    var id: String { rawValue }

    /// The choices that make sense right now ("Until noon" only in the morning).
    static func at(_ now: Date, calendar: Calendar = .current) -> [PassengerChoice] {
        let c = calendar.dateComponents([.hour, .minute], from: now)
        let morning = c.hour! * 60 + c.minute! < 11 * 60 + 30
        return allCases.filter { $0 != .untilNoon || morning }
    }
}

/// Passenger mode: while it is on, trips the phone detects are not saved.
struct PassengerState: Codable, Equatable {
    var fromMillis: Int64 = 0
    /// When a timed passenger mode ends; 0 when not timed.
    var untilMillis: Int64 = 0
    /// Only the current (or next) ride; turns itself off once that ride ends.
    var oneRide = false

    static let off = PassengerState()

    static func start(_ choice: PassengerChoice, now: Date, calendar: Calendar = .current) -> PassengerState {
        let from = now.millis
        let midnight = calendar.startOfDay(for: now)
        switch choice {
        case .thisRide: return PassengerState(fromMillis: from, oneRide: true)
        case .twoHours: return PassengerState(fromMillis: from, untilMillis: from + 2 * 3_600_000)
        case .untilNoon:
            return PassengerState(fromMillis: from, untilMillis: calendar.date(bySettingHour: 12, minute: 0, second: 0, of: now)!.millis)
        case .restOfDay:
            return PassengerState(fromMillis: from, untilMillis: calendar.date(byAdding: .day, value: 1, to: midnight)!.millis)
        }
    }

    func isOn(_ nowMillis: Int64) -> Bool { oneRide || nowMillis < untilMillis }

    /// Whether a finished trip should be dropped.
    func shouldDiscard(start: Int64, end: Int64) -> Bool {
        oneRide || (untilMillis > 0 && start < untilMillis && end > fromMillis)
    }

    /// e.g. "this ride" or "until 12:00 PM"; nil when off.
    func describe(_ now: Date, calendar: Calendar = .current) -> String? {
        if oneRide { return "this ride" }
        guard isOn(now.millis) else { return nil }
        let end = Date(millis: untilMillis)
        if !calendar.isDate(end, inSameDayAs: now), end == calendar.startOfDay(for: end) { return "the rest of today" }
        let f = DateFormatter()
        f.calendar = calendar
        f.timeZone = calendar.timeZone
        f.timeStyle = .short
        f.dateStyle = .none
        return (calendar.isDate(end, inSameDayAs: now) ? "until " : "until tomorrow ") + f.string(from: end)
    }
}

enum ThemeMode: String, Codable, CaseIterable, Identifiable {
    case system = "SYSTEM", light = "LIGHT", dark = "DARK"
    var id: String { rawValue }
    var label: String { rawValue.capitalized }
}

enum AccentChoice: String, Codable, CaseIterable, Identifiable {
    case orange = "ORANGE", blue = "BLUE", green = "GREEN", teal = "TEAL"
    case purple = "PURPLE", pink = "PINK", red = "RED", graphite = "GRAPHITE"
    var id: String { rawValue }
    var label: String { rawValue.capitalized }
}

struct EmergencyContact: Codable, Equatable, Identifiable {
    var name: String
    var phone: String
    var id: String { phone }
    var displayName: String { name.isEmpty ? phone : name }
}

struct UserSettings: Codable, Equatable {
    var useMetric = false
    /// Always a value `StopTimeout` allows.
    var stopTimeoutMinutes = StopTimeout.defaultMinutes
    var mileageRate = 0.67
    var workHoursEnabled = false
    var workHoursStart = ClockTime(9, 0)
    var workHoursEnd = ClockTime(17, 0)
    var trackingEnabled = true
    var themeMode = ThemeMode.system
    var accentColor = AccentChoice.orange
    /// Use the IRS business rate in effect on each trip's date instead of `mileageRate`.
    var useIrsRates = true
    /// Join a new trip onto the previous one if the stop between them was shorter than this. 0 = off.
    var joinStopsMinutes = 10
    var joinRoadTrips = true
    var weeklyReminderEnabled = true

    // This phone only: never written to backups.
    var passenger = PassengerState.off
    /// Road trip merge suggestions the user said "Keep separate" to, as "previousId-nextId".
    var dismissedMerges: Set<String> = []
    var onboarded = false
    var helpName = ""
    var helpContacts: [EmergencyContact] = []
    var autoBackup = false
    var lastBackupMillis: Int64 = 0
}

// Older files lack newer fields, and newer files may hold values this version doesn't know. Neither
// should make someone's trips unreadable, so everything with a sensible default falls back to it.

extension KeyedDecodingContainer {
    func value<T: Decodable>(_ key: Key, _ fallback: T) -> T {
        (try? decode(T.self, forKey: key)) ?? fallback
    }
}

extension Drive {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        startTimeMillis = try c.decode(Int64.self, forKey: .startTimeMillis)
        endTimeMillis = try c.decode(Int64.self, forKey: .endTimeMillis)
        startLatitude = try c.decode(Double.self, forKey: .startLatitude)
        startLongitude = try c.decode(Double.self, forKey: .startLongitude)
        endLatitude = try c.decode(Double.self, forKey: .endLatitude)
        endLongitude = try c.decode(Double.self, forKey: .endLongitude)
        startAddress = c.value(.startAddress, "")
        endAddress = c.value(.endAddress, "")
        distanceMiles = try c.decode(Double.self, forKey: .distanceMiles)
        category = c.value(.category, .unclassified)
        purposeNotes = c.value(.purposeNotes, "")
        isManual = c.value(.isManual, false)
        appliedRuleId = try? c.decode(Int64.self, forKey: .appliedRuleId)
        organization = c.value(.organization, "")
    }
}

extension Place {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        name = c.value(.name, "")
        formattedAddress = c.value(.formattedAddress, "")
        latitude = try c.decode(Double.self, forKey: .latitude)
        longitude = try c.decode(Double.self, forKey: .longitude)
        radiusMeters = c.value(.radiusMeters, 200)
        organization = c.value(.organization, "")
    }
}

extension Rule {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        placeId = try c.decode(Int64.self, forKey: .placeId)
        anchor = try c.decode(RuleAnchor.self, forKey: .anchor)
        category = try c.decode(DriveCategory.self, forKey: .category)
        radiusMeters = c.value(.radiusMeters, 200)
        enabled = c.value(.enabled, true)
        suggested = c.value(.suggested, false)
    }
}

extension OdometerReading {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.value(.id, 0)
        timestampMillis = try c.decode(Int64.self, forKey: .timestampMillis)
        reading = try c.decode(Double.self, forKey: .reading)
        note = c.value(.note, "")
    }
}

extension UserSettings {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init()
        useMetric = c.value(.useMetric, useMetric)
        stopTimeoutMinutes = StopTimeout.clean(c.value(.stopTimeoutMinutes, stopTimeoutMinutes))
        mileageRate = c.value(.mileageRate, mileageRate)
        workHoursEnabled = c.value(.workHoursEnabled, workHoursEnabled)
        workHoursStart = c.value(.workHoursStart, workHoursStart)
        workHoursEnd = c.value(.workHoursEnd, workHoursEnd)
        trackingEnabled = c.value(.trackingEnabled, trackingEnabled)
        themeMode = c.value(.themeMode, themeMode)
        accentColor = c.value(.accentColor, accentColor)
        useIrsRates = c.value(.useIrsRates, useIrsRates)
        joinStopsMinutes = c.value(.joinStopsMinutes, joinStopsMinutes)
        joinRoadTrips = c.value(.joinRoadTrips, joinRoadTrips)
        weeklyReminderEnabled = c.value(.weeklyReminderEnabled, weeklyReminderEnabled)
        passenger = c.value(.passenger, passenger)
        dismissedMerges = c.value(.dismissedMerges, dismissedMerges)
        onboarded = c.value(.onboarded, onboarded)
        helpName = c.value(.helpName, helpName)
        helpContacts = c.value(.helpContacts, helpContacts)
        autoBackup = c.value(.autoBackup, autoBackup)
        lastBackupMillis = c.value(.lastBackupMillis, lastBackupMillis)
    }

    /// These settings with this phone's own values kept, for restoring a backup from another phone.
    func keepingPhoneOnly(from mine: UserSettings) -> UserSettings {
        var s = self
        s.passenger = mine.passenger
        s.dismissedMerges = mine.dismissedMerges
        s.onboarded = mine.onboarded
        s.helpName = mine.helpName
        s.helpContacts = mine.helpContacts
        s.autoBackup = mine.autoBackup
        s.lastBackupMillis = mine.lastBackupMillis
        return s
    }
}
