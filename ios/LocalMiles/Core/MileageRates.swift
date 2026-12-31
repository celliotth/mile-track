import Foundation

/// What the user wants a mile to be worth, for trips from `from` on ("2026-07-01"); nil means every trip.
struct MileageRate: Equatable, Hashable {
    var perMile: Double
    var from: String?

    static let gregorian = Calendar(identifier: .gregorian)

    /// The day a date falls on, written so that days sort as text.
    static func day(_ date: Date, _ zone: TimeZone = .current) -> String {
        var calendar = gregorian
        calendar.timeZone = zone
        let c = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", c.year!, c.month!, c.day!)
    }

    /// Noon on a "2026-07-01" day, or nil when there is no such day.
    static func date(_ day: String, _ zone: TimeZone = .current) -> Date? {
        let parts = day.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        var calendar = gregorian
        calendar.timeZone = zone
        let date = calendar.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12))
        return date.flatMap { Self.day($0, zone) == day ? $0 : nil }
    }
}

/// The rates the user typed in, one list per category. LocalMiles has no rates of its own: a category
/// without one simply has no dollar amounts. A category can hold several rates with different start
/// dates, so changing a rate doesn't rewrite older trips. Same rules as MileageRates.kt.
struct MileageRates: Equatable {
    /// Categories that can have a rate: all but trips that aren't sorted yet.
    static let categories: [DriveCategory] = [.business, .personal, .volunteer]
    static let kmPerMile = 1.609344

    /// Shown wherever a rate is typed in. LocalMiles deliberately never names or suggests a rate.
    static let advice = "LocalMiles doesn't set or suggest rates. Check your local rules and laws for the rate that applies to you."
    /// One line for reports that have dollar amounts.
    static let reportNote = "Amounts are estimates that use the rates entered in LocalMiles. Check your local rules and laws for the rate that applies to you."

    /// Oldest first.
    private var byCategory: [DriveCategory: [MileageRate]] = [:]

    init() {}

    init(_ rates: [DriveCategory: Double]) {
        for (category, perMile) in rates { add(category, perMile) }
    }

    var isEmpty: Bool { byCategory.isEmpty }
    /// Categories with at least one rate, in the order they are shown.
    var used: [DriveCategory] { Self.categories.filter { byCategory[$0] != nil } }

    subscript(_ category: DriveCategory) -> [MileageRate] { byCategory[category] ?? [] }

    /// Rate for a trip that started at `millis`, or nil when the user hasn't set one that covers it.
    func perMile(_ category: DriveCategory, _ millis: Int64, _ zone: TimeZone = .current) -> Double? {
        guard let rates = byCategory[category] else { return nil }
        if rates.count == 1, rates[0].from == nil { return rates[0].perMile }
        let day = MileageRate.day(Date(millis: millis), zone)
        return rates.last { ($0.from ?? "") <= day }?.perMile
    }

    /// Bigger than any real rate is out, so a missed decimal point is caught.
    static func isValid(_ perMile: Double) -> Bool { perMile > 0 && perMile < 100 }

    /// Adds a rate from a day on, replacing one with the same start. No `from` replaces them all.
    mutating func add(_ category: DriveCategory, _ perMile: Double, from: String? = nil) {
        guard Self.categories.contains(category), Self.isValid(perMile) else { return }
        let kept = from == nil ? [] : self[category].filter { $0.from != from }
        byCategory[category] = (kept + [MileageRate(perMile: perMile, from: from)]).sorted { ($0.from ?? "") < ($1.from ?? "") }
    }

    mutating func remove(_ category: DriveCategory, _ rate: MileageRate) {
        let left = self[category].filter { $0 != rate }
        byCategory[category] = left.isEmpty ? nil : left
    }

    /// Rates from a backup of a version with built-in rates: only one the user typed in carries over.
    static func fromOlderVersion(usedBuiltInRates: Bool, customBusinessRate: Double?) -> MileageRates {
        guard !usedBuiltInRates, let customBusinessRate else { return MileageRates() }
        return MileageRates([.business: customBusinessRate])
    }

    /// "$0.50" or "$0.505": cents, and tenths of a cent only when there are any.
    static func format(_ rate: Double) -> String {
        let text = String(format: "%.3f", rate)
        return "$" + (text.hasSuffix("0") ? String(text.dropLast()) : text)
    }

    /// Dollars per category for trips that have a rate; categories without any are left out.
    func amounts(_ drives: [Drive], _ zone: TimeZone = .current) -> [DriveCategory: Double] {
        var sums: [DriveCategory: Double] = [:]
        for d in drives {
            if let rate = perMile(d.category, d.startTimeMillis, zone) { sums[d.category, default: 0] += rate * d.distanceMiles }
        }
        return sums
    }
}

/// Stored as on Android: "BUSINESS=0.5;BUSINESS=0.6@2026-07-01". Anything unreadable is skipped.
extension MileageRates: Codable {
    var encoded: String {
        used.flatMap { c in self[c].map { "\(c.rawValue)=\($0.perMile)" + ($0.from.map { "@" + $0 } ?? "") } }.joined(separator: ";")
    }

    init(encoded: String) {
        for part in encoded.split(separator: ";") {
            let pair = part.split(separator: "=", omittingEmptySubsequences: false).map(String.init)
            guard pair.count == 2, let category = DriveCategory(rawValue: pair[0]), Self.categories.contains(category) else { continue }
            let value = pair[1].split(separator: "@", omittingEmptySubsequences: false).map(String.init)
            guard let perMile = Double(value[0]), Self.isValid(perMile) else { continue }
            let from = value.count > 1 ? value[1] : nil
            if let from, MileageRate.date(from) == nil { continue }
            let kept = self[category].filter { $0.from != from }
            byCategory[category] = (kept + [MileageRate(perMile: perMile, from: from)]).sorted { ($0.from ?? "") < ($1.from ?? "") }
        }
    }

    init(from decoder: Decoder) throws { self.init(encoded: try decoder.singleValueContainer().decode(String.self)) }

    func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(encoded)
    }
}
