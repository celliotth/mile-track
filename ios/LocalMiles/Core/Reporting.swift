import Foundation

enum PeriodKind: String, CaseIterable, Identifiable {
    case day = "Day", week = "Week", month = "Month", quarter = "Quarter", year = "Year"
    var id: String { rawValue }
}

struct ReportingPeriod: Equatable {
    let kind: PeriodKind
    let start: Date
    /// First moment after the period.
    let end: Date
    let label: String
    let calendar: Calendar

    init(_ kind: PeriodKind, containing date: Date, calendar: Calendar = .current) {
        self.kind = kind
        self.calendar = calendar
        let c = calendar.dateComponents([.year, .month], from: date)
        func monthStart(_ month: Int) -> Date { calendar.date(from: DateComponents(year: c.year, month: month, day: 1))! }
        func text(_ pattern: String, _ d: Date) -> String { Formats.date(pattern, calendar).string(from: d) }
        switch kind {
        case .day:
            start = calendar.startOfDay(for: date)
            end = calendar.date(byAdding: .day, value: 1, to: start)!
            label = text("MMM d, yyyy", start)
        case .week:
            let day = calendar.startOfDay(for: date)
            let back = (calendar.component(.weekday, from: day) - calendar.firstWeekday + 7) % 7
            start = calendar.date(byAdding: .day, value: -back, to: day)!
            end = calendar.date(byAdding: .day, value: 7, to: start)!
            label = "Week of " + text("MMM d, yyyy", start)
        case .month:
            start = monthStart(c.month!)
            end = calendar.date(byAdding: .month, value: 1, to: start)!
            label = text("MMM yyyy", start)
        case .quarter:
            let quarter = (c.month! - 1) / 3
            start = monthStart(quarter * 3 + 1)
            end = calendar.date(byAdding: .month, value: 3, to: start)!
            label = "Q\(quarter + 1) \(c.year!)"
        case .year:
            start = monthStart(1)
            end = calendar.date(byAdding: .year, value: 1, to: start)!
            label = "\(c.year!)"
        }
    }

    func shifted(_ by: Int) -> ReportingPeriod {
        let unit: Calendar.Component
        switch kind {
        case .day, .week: unit = .day
        case .month, .quarter: unit = .month
        case .year: unit = .year
        }
        let size = kind == .week ? 7 : kind == .quarter ? 3 : 1
        return ReportingPeriod(kind, containing: calendar.date(byAdding: unit, value: by * size, to: start)!, calendar: calendar)
    }

    func contains(_ d: Drive) -> Bool { d.startTimeMillis >= start.millis && d.startTimeMillis < end.millis }
}

enum Formats {
    static func date(_ pattern: String, _ calendar: Calendar = .current) -> DateFormatter {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.calendar = calendar
        f.timeZone = calendar.timeZone
        f.dateFormat = pattern
        return f
    }

    static func money(_ v: Double) -> String { String(format: "$%.2f", v) }
}

struct MileageTotals: Equatable {
    var miles: [DriveCategory: Double] = [:]
    var driveCount = 0
    /// Dollars per category, only for categories with a rate.
    var amounts: [DriveCategory: Double]

    init(_ drives: [Drive], _ rates: MileageRates, _ zone: TimeZone = .current) {
        driveCount = drives.count
        amounts = rates.amounts(drives, zone)
        for d in drives { miles[d.category, default: 0] += d.distanceMiles }
    }

    subscript(_ c: DriveCategory) -> Double { miles[c] ?? 0 }
    var total: Double { miles.values.reduce(0, +) }
}

struct PeriodBar: Identifiable, Equatable {
    var id: Int
    var label: String
    var miles: [DriveCategory: Double] = [:]
    var total: Double { miles.values.reduce(0, +) }
}

struct Dashboard {
    var totals: MileageTotals
    var previous: MileageTotals
    var bars: [PeriodBar]
    var topDestinations: [(name: String, miles: Double)]
    var longest: Double?
    var average: Double?
    var busiestDay: String?

    /// Percent change from the period before; nil when there is nothing to compare with.
    var deltaPercent: Double? { previous.total > 0 ? (totals.total - previous.total) / previous.total * 100 : nil }

    init(_ period: ReportingPeriod, drives all: [Drive], places: [Place], rates: MileageRates) {
        let before = period.shifted(-1)
        let drives = all.filter(period.contains)
        totals = MileageTotals(drives, rates, period.calendar.timeZone)
        previous = MileageTotals(all.filter(before.contains), rates, period.calendar.timeZone)
        bars = Self.bars(period, drives)

        var destinations: [String: Double] = [:]
        var days: [Date: Double] = [:]
        for d in drives {
            let name = [PlaceNames.name(at: d.endLatitude, d.endLongitude, places) ?? "", d.endAddress, d.startAddress].first { !$0.isEmpty }
            if let name { destinations[name, default: 0] += d.distanceMiles }
            days[period.calendar.startOfDay(for: d.startDate), default: 0] += d.distanceMiles
        }
        topDestinations = destinations.sorted { ($0.value, $1.key) > ($1.value, $0.key) }.prefix(5).map { ($0.key, $0.value) }
        longest = drives.map(\.distanceMiles).max()
        average = drives.isEmpty ? nil : totals.total / Double(drives.count)
        busiestDay = days.max { $0.value < $1.value }.map { Formats.date("EEEE", period.calendar).string(from: $0.key) }
    }

    /// Every slot in the period gets a bar, even empty ones, so the axis is a real timeline.
    private static func bars(_ period: ReportingPeriod, _ drives: [Drive]) -> [PeriodBar] {
        let cal = period.calendar
        let unit: Calendar.Component
        let pattern: String
        switch period.kind {
        case .day: (unit, pattern) = (.hour, "HH:00")
        case .week: (unit, pattern) = (.day, "EEE")
        case .month: (unit, pattern) = (.day, "d")
        case .quarter, .year: (unit, pattern) = (.month, "MMM")
        }
        let format = Formats.date(pattern, cal)
        var starts: [Date] = []
        while true {
            let next = cal.date(byAdding: unit, value: starts.count, to: period.start)!
            if next >= period.end { break }
            starts.append(next)
        }
        var bars = starts.enumerated().map { PeriodBar(id: $0.offset, label: format.string(from: $0.element)) }
        for d in drives {
            if let i = starts.lastIndex(where: { $0 <= d.startDate }) { bars[i].miles[d.category, default: 0] += d.distanceMiles }
        }
        return bars
    }
}

/// Year-start and year-end odometer values for a year.
struct OdometerYear: Equatable {
    var start: Double?
    var end: Double?
    var milesDriven: Double? {
        guard let start, let end, end >= start else { return nil }
        return end - start
    }

    /// Start = last reading on or before the year began, else the first inside it. End = last inside it.
    init(_ readings: [OdometerReading], from: Int64, to: Int64) {
        let sorted = readings.sorted { $0.timestampMillis < $1.timestampMillis }
        let inYear = sorted.filter { $0.timestampMillis >= from && $0.timestampMillis < to }
        start = (sorted.last { $0.timestampMillis <= from } ?? inYear.first)?.reading
        end = inYear.last?.reading
    }
}

enum ReportDetail: String, CaseIterable, Identifiable {
    case full = "Full report"
    case tripsOnly = "Trip list only"
    var id: String { rawValue }
    var about: String {
        switch self {
        case .full: return "Totals by category, and every trip with times, addresses and notes. Good for an expense report."
        case .tripsOnly: return "Just the list of trips: date, from, to, category and miles. Good for keeping a record."
        }
    }
}

struct ReportFilter: Equatable {
    var categories = Set(DriveCategory.allCases)
    /// Only trips for this organization or client; nil means all.
    var organization: String?

    func matches(_ d: Drive) -> Bool {
        guard categories.contains(d.category) else { return false }
        guard let organization else { return true }
        return d.organization.trimmed.caseInsensitiveCompare(organization.trimmed) == .orderedSame
    }

    /// e.g. "Business trips · Acme Corp", or nil when the report has everything.
    var label: String? {
        let all = categories.count == DriveCategory.allCases.count
        if all && organization == nil { return nil }
        let cats = all ? "All trips" : DriveCategory.displayOrder.filter(categories.contains).map(\.label).joined(separator: ", ") + " trips"
        return [cats, organization ?? ""].filter { !$0.trimmed.isEmpty }.joined(separator: " · ")
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    /// Letters and digits joined by dashes, for file names.
    var slug: String {
        replacingOccurrences(of: "[^A-Za-z0-9]+", with: "-", options: .regularExpression).trimmingCharacters(in: CharacterSet(charactersIn: "-"))
    }
}

struct ReportTrip: Equatable, Identifiable {
    var id: Int64
    var isoDate: String
    var dateLabel: String
    var startTime: String
    var endTime: String
    var from: String
    var fromAddress: String
    var to: String
    var toAddress: String
    var miles: Double
    var category: DriveCategory
    var organization: String
    var notes: String
    /// The user's rate for this trip, nil when they have none that covers it.
    var rate: Double?
    var amount: Double? { rate.map { $0 * miles } }
}

struct ReportCategoryLine: Equatable, Identifiable {
    var category: DriveCategory
    var trips: Int
    var miles: Double
    var rateLabel: String
    var amount: Double?
    var id: String { category.rawValue }
}

struct MileageReport {
    var filterLabel: String?
    var includes: Set<DriveCategory>
    var periodLabel: String
    var rangeLabel: String
    var generatedLabel: String
    var trips: [ReportTrip]
    var categories: [ReportCategoryLine]

    var totalMiles: Double { trips.reduce(0) { $0 + $1.miles } }
    /// False when there are no rates or the user wants total miles only; then rates and amounts are left out.
    var showsAmounts: Bool
    /// Dollars per category, only for categories with a rate.
    var amounts: [DriveCategory: Double]
    /// Nil when no trip has a rate, so reports don't show a $0.00 nobody earned.
    var totalAmount: Double? { amounts.isEmpty ? nil : amounts.values.reduce(0, +) }

    init(_ period: ReportingPeriod, drives: [Drive], places: [Place], rates: MileageRates,
         filter: ReportFilter = ReportFilter(), now: Date = Date()) {
        let cal = period.calendar
        let iso = Formats.date("yyyy-MM-dd", cal), day = Formats.date("EEE, MMM d, yyyy", cal)
        let time = Formats.date("h:mm a", cal), range = Formats.date("MMM d, yyyy", cal)

        let included = drives.filter { period.contains($0) && filter.matches($0) }
        let trips = included
            .sorted { $0.startTimeMillis < $1.startTimeMillis }
            .map { d -> ReportTrip in
                func name(_ lat: Double, _ lon: Double, _ address: String) -> String {
                    PlaceNames.name(at: lat, lon, places) ?? (address.isEmpty ? "Unknown location" : address)
                }
                return ReportTrip(
                    id: d.id, isoDate: iso.string(from: d.startDate), dateLabel: day.string(from: d.startDate),
                    startTime: time.string(from: d.startDate), endTime: time.string(from: d.endDate),
                    from: name(d.startLatitude, d.startLongitude, d.startAddress), fromAddress: d.startAddress,
                    to: name(d.endLatitude, d.endLongitude, d.endAddress), toAddress: d.endAddress,
                    miles: d.distanceMiles, category: d.category, organization: d.organization, notes: d.purposeNotes,
                    rate: rates.perMile(d.category, d.startTimeMillis, cal.timeZone)
                )
            }
        self.trips = trips
        showsAmounts = !rates.isEmpty
        amounts = rates.amounts(included, cal.timeZone)

        let order: [DriveCategory] = [.business, .volunteer, .personal, .unclassified]
        let lines = order.filter(filter.categories.contains).map { c -> ReportCategoryLine in
            let mine = trips.filter { $0.category == c }
            let rated = mine.compactMap(\.rate)
            let used = Set(rated)
            let rateLabel: String
            if c == .unclassified { rateLabel = "Needs a category" }
            else if used.count > 1 || !rated.isEmpty && rated.count < mine.count { rateLabel = "Rate by date" }
            else if let rate = used.first ?? rates.perMile(c, period.start.millis, cal.timeZone) { rateLabel = "\(MileageRates.format(rate)) / mi" }
            else { rateLabel = "No rate set" }
            return ReportCategoryLine(category: c, trips: mine.count, miles: mine.reduce(0) { $0 + $1.miles }, rateLabel: rateLabel,
                                      amount: rated.isEmpty ? nil : mine.reduce(0) { $0 + ($1.amount ?? 0) })
        }
        // Most miles first; ties keep the order above.
        categories = lines.enumerated().sorted { ($0.element.miles, $1.offset) > ($1.element.miles, $0.offset) }.map(\.element)

        let last = cal.date(byAdding: .day, value: -1, to: period.end)!
        rangeLabel = period.kind == .day ? range.string(from: period.start) : "\(range.string(from: period.start)) – \(range.string(from: last))"
        filterLabel = filter.label
        includes = filter.categories
        periodLabel = period.label
        generatedLabel = "Created " + Formats.date("MMM d, yyyy 'at' h:mm a", cal).string(from: now)
    }

    func fileName(_ ext: String, _ detail: ReportDetail) -> String {
        let extra = filterLabel.map { "-" + $0.replacingOccurrences(of: " trips", with: "").slug } ?? ""
        return "LocalMiles-\(detail == .full ? "Report" : "Trips")-\(periodLabel.slug)\(extra).\(ext)"
    }
}

enum Csv {
    static func row(_ cells: [String]) -> String {
        cells.map { v in
            v.contains(where: { $0 == "," || $0 == "\"" || $0.isNewline }) ? "\"" + v.replacingOccurrences(of: "\"", with: "\"\"") + "\"" : v
        }.joined(separator: ",")
    }

    private static func miles(_ v: Double) -> String { String(format: "%.1f", v) }
    private static func two(_ v: Double) -> String { String(format: "%.2f", v) }

    static func report(_ r: MileageReport, _ detail: ReportDetail) -> String {
        var out: [[String]] = []
        func ifAmounts(_ cells: String...) -> [String] { r.showsAmounts ? cells : [] }
        switch detail {
        case .tripsOnly:
            out.append(["Date", "Start Time", "End Time", "From", "To", "Category", "Miles"])
            out += r.trips.map { [$0.isoDate, $0.startTime, $0.endTime, $0.from, $0.to, $0.category.label, miles($0.miles)] }
            out.append(["Total", "", "", "", "", "\(r.trips.count) trips", miles(r.totalMiles)])
        case .full:
            out.append(["LocalMiles mileage report", r.periodLabel])
            out.append(["Dates", r.rangeLabel])
            if let f = r.filterLabel { out.append(["Includes", f]) }
            out += [[r.generatedLabel], [], ["Category", "Trips", "Miles"] + ifAmounts("Rate", "Amount")]
            out += r.categories.map { [$0.category.label, "\($0.trips)", miles($0.miles)] + ifAmounts($0.rateLabel, $0.amount.map(two) ?? "") }
            out += [["Total", "\(r.trips.count)", miles(r.totalMiles)] + ifAmounts("", r.totalAmount.map(two) ?? ""), []]
            out.append(["Date", "Start Time", "End Time", "From", "From Address", "To", "To Address", "Category",
                        "Organization/Client", "Purpose/Notes", "Miles"] + ifAmounts("Rate", "Amount"))
            out += r.trips.map { t in
                [t.isoDate, t.startTime, t.endTime, t.from, t.fromAddress, t.to, t.toAddress, t.category.label, t.organization,
                 t.notes, miles(t.miles)] + ifAmounts(t.rate.map { String(format: "%.3f", $0) } ?? "", t.amount.map(two) ?? "")
            }
            if r.totalAmount != nil { out += [[], [MileageRates.reportNote]] }
        }
        return out.map(row).joined(separator: "\n") + "\n"
    }

    /// The plain trip list anyone can export. `phone` names each trip's phone in two-phone reports.
    static func trips(_ rows: [(drive: Drive, phone: String)], rates: MileageRates, calendar: Calendar = .current) -> String {
        let date = Formats.date("yyyy-MM-dd", calendar), time = Formats.date("h:mm a", calendar)
        let withPhone = rows.contains { !$0.phone.isEmpty }
        var out = [["Date", "Start Time", "End Time", "Start Address", "End Address", "Miles", "Category", "Organization/Client", "Purpose/Notes"]
            + (withPhone ? ["Phone"] : [])]
        let sorted = rows.sorted { $0.drive.startTimeMillis < $1.drive.startTimeMillis }
        for (d, phone) in sorted {
            out.append([date.string(from: d.startDate), time.string(from: d.startDate), time.string(from: d.endDate), d.startAddress, d.endAddress,
                        two(d.distanceMiles), d.category.label, d.organization, d.purposeNotes] + (withPhone ? [phone] : []))
        }
        let zone = calendar.timeZone
        let totals = MileageTotals(rows.map(\.drive), rates, zone)
        out += [[], ["Summary"], ["Personal miles", two(totals[.personal])], ["Business miles", two(totals[.business])],
                ["Volunteer miles", two(totals[.volunteer])]]
        for c in MileageRates.categories {
            guard let amount = totals.amounts[c] else { continue }
            let used = Set(rows.filter { $0.drive.category == c }.compactMap { rates.perMile(c, $0.drive.startTimeMillis, zone) })
            let label = used.count == 1 ? "@ \(MileageRates.format(used.first!))/mi" : "rate on each trip's date"
            out.append(["\(c.label) amount (\(label))", two(amount)])
        }
        if !totals.amounts.isEmpty { out.append([MileageRates.reportNote]) }
        return out.map(row).joined(separator: "\n") + "\n"
    }

    /// This phone's trips and another phone's backup in one list; trips in both appear once.
    static func combined(mine: [Drive], theirs: [Drive], period: ReportingPeriod, rates: MileageRates) -> String {
        func key(_ d: Drive) -> String { "\(d.startTimeMillis)-\(Int((d.distanceMiles * 100).rounded()))" }
        let own = mine.filter(period.contains)
        let seen = Set(own.map(key))
        let other = theirs.filter { period.contains($0) && !seen.contains(key($0)) }
        return trips(own.map { ($0, "This phone") } + other.map { ($0, "Other phone") }, rates: rates, calendar: period.calendar)
    }
}
