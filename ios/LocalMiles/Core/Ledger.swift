import Foundation

/// Everything saved in data.json. Routes live in their own files because they are most of the bytes.
struct AppData: Codable, Equatable {
    var drives: [Drive] = []
    var places: [Place] = []
    var rules: [Rule] = []
    var odometer: [OdometerReading] = []
    var settings = UserSettings()
    var nextId: Int64 = 1

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        // Trips and places must read cleanly; failing here falls back to a safety copy.
        drives = try c.decode([Drive].self, forKey: .drives)
        places = try c.decode([Place].self, forKey: .places)
        rules = c.value(.rules, [])
        odometer = c.value(.odometer, [])
        settings = c.value(.settings, UserSettings())
        let highest = (drives.map(\.id) + places.map(\.id) + rules.map(\.id) + odometer.map(\.id)).max() ?? 0
        nextId = max(c.value(.nextId, 1), highest + 1)
    }
}

protocol RouteStore: AnyObject {
    func route(_ driveId: Int64) -> [RoutePoint]
    /// An empty route removes it.
    func setRoute(_ driveId: Int64, _ points: [RoutePoint])
}

final class MemoryRoutes: RouteStore {
    var all: [Int64: [RoutePoint]] = [:]
    func route(_ driveId: Int64) -> [RoutePoint] { all[driveId] ?? [] }
    func setRoute(_ driveId: Int64, _ points: [RoutePoint]) { all[driveId] = points.isEmpty ? nil : points }
}

struct SavedDrive: Equatable {
    var id: Int64
    var distanceMiles: Double
    var category: DriveCategory
    var joinedPrevious: Bool
}

struct DeletedDrive {
    var drive: Drive
    var route: [RoutePoint]
}

/// What happens to trips, places and rules. The same steps as DriveRepository.kt.
final class Ledger {
    var data: AppData
    let routes: RouteStore

    init(_ data: AppData = AppData(), routes: RouteStore = MemoryRoutes()) {
        self.data = data
        self.routes = routes
    }

    private func newId() -> Int64 {
        defer { data.nextId += 1 }
        return data.nextId
    }

    func drive(_ id: Int64) -> Drive? { data.drives.first { $0.id == id } }

    private func put(_ d: Drive) {
        if let i = data.drives.firstIndex(where: { $0.id == d.id }) { data.drives[i] = d } else { data.drives.append(d) }
    }

    // MARK: Finished drives

    /// Saves a detected trip, joining it to the one before when they were one ride.
    /// Addresses start blank and are looked up afterwards, so no signal can't lose a trip.
    func save(_ c: CompletedDrive, pro: Bool, calendar: Calendar = .current) -> SavedDrive {
        let settings = data.settings
        var category = DriveCategory.unclassified
        var ruleId: Int64?
        if pro {
            if let rule = RulesEngine.match(c.leg, rules: data.rules, places: data.places) {
                category = rule.category
                ruleId = rule.id
            }
            if settings.workHoursEnabled {
                category = RulesEngine.applyWorkHours(category, startMillis: c.startTimeMillis,
                                                      start: settings.workHoursStart, end: settings.workHoursEnd, calendar: calendar)
            }
        }
        let organization = organizationNear(c.endLatitude, c.endLongitude) ?? organizationNear(c.startLatitude, c.startLongitude) ?? ""

        let maxStop = Int64(settings.joinStopsMinutes) * 60_000
        if let previous = latestEnding(before: c.startTimeMillis + TripJoinPolicy.clockSlop), !previous.isManual {
            // Location dropped out mid-ride: join the pieces and count the straight line between them.
            let unseen = TripJoinPolicy.unseenDrivingMiles(previous: previous.leg, next: c.leg, maxStopMillis: maxStop)
            if unseen > 0 || TripJoinPolicy.shouldJoin(previous: previous.leg, next: c.leg, maxStopMillis: maxStop)
                || (settings.joinRoadTrips && RoadTripPolicy.shouldAutoJoin(previous.leg, c.leg, data.places)) {
                return join(c, onto: previous, category, ruleId, organization, unseenMiles: unseen)
            }
            // A quick hop around town between two road trip legs joins too.
            if settings.joinRoadTrips,
               let before = latestEnding(before: previous.startTimeMillis + TripJoinPolicy.clockSlop, except: previous.id),
               !before.isManual, RoadTripPolicy.shouldAutoBridge(before.leg, previous.leg, c.leg, data.places) {
                merge(before.id, previous.id)
                if let target = drive(before.id) { return join(c, onto: target, category, ruleId, organization) }
            }
        }

        let d = Drive(
            id: newId(), startTimeMillis: c.startTimeMillis, endTimeMillis: c.endTimeMillis,
            startLatitude: c.startLatitude, startLongitude: c.startLongitude, endLatitude: c.endLatitude, endLongitude: c.endLongitude,
            startAddress: "", endAddress: "", distanceMiles: c.distanceMiles, category: category,
            appliedRuleId: ruleId, organization: organization
        )
        data.drives.append(d)
        if c.path.count >= 2 { routes.setRoute(d.id, c.path) }
        if pro { suggestRules() }
        return SavedDrive(id: d.id, distanceMiles: d.distanceMiles, category: category, joinedPrevious: false)
    }

    private func latestEnding(before millis: Int64, except: Int64? = nil) -> Drive? {
        data.drives.filter { $0.endTimeMillis <= millis && $0.id != except }.max { $0.endTimeMillis < $1.endTimeMillis }
    }

    private func join(_ c: CompletedDrive, onto previous: Drive, _ category: DriveCategory, _ ruleId: Int64?,
                      _ organization: String, unseenMiles: Double = 0) -> SavedDrive {
        var d = previous
        d.endTimeMillis = max(d.endTimeMillis, c.endTimeMillis)
        d.endLatitude = c.endLatitude
        d.endLongitude = c.endLongitude
        d.endAddress = ""
        d.distanceMiles += unseenMiles + c.distanceMiles
        if d.category == .unclassified {
            d.category = category
            d.appliedRuleId = ruleId
        }
        if d.organization.trimmed.isEmpty { d.organization = organization }
        put(d)
        if c.path.count >= 2 { routes.setRoute(d.id, routes.route(d.id) + c.path) }
        return SavedDrive(id: d.id, distanceMiles: d.distanceMiles, category: d.category, joinedPrevious: true)
    }

    private func organizationNear(_ lat: Double, _ lon: Double) -> String? {
        PlaceNames.place(at: lat, lon, data.places.filter { !$0.organization.trimmed.isEmpty })?.organization
    }

    var organizations: [String] {
        Set(data.drives.map(\.organization) + data.places.map(\.organization)).filter { !$0.trimmed.isEmpty }.sorted()
    }

    // MARK: Editing trips

    func setCategory(_ id: Int64, _ category: DriveCategory, pro: Bool) {
        guard var d = drive(id) else { return }
        d.category = category
        d.appliedRuleId = nil
        put(d)
        if pro { suggestRules() }
    }

    @discardableResult
    func upsertManual(_ drive: Drive) -> Int64 {
        var d = drive
        if d.id == 0 {
            d.id = newId()
            d.isManual = true
        } else {
            // Editing a tracked trip's details doesn't turn it into a hand-entered one.
            d.isManual = self.drive(d.id)?.isManual ?? true
        }
        put(d)
        return d.id
    }

    func merge(_ firstId: Int64, _ secondId: Int64) {
        guard firstId != secondId, let a = drive(firstId), let b = drive(secondId) else { return }
        let first = a.startTimeMillis <= b.startTimeMillis ? a : b
        let last = a.endTimeMillis >= b.endTimeMillis ? a : b
        var m = a
        m.startTimeMillis = first.startTimeMillis
        m.startLatitude = first.startLatitude
        m.startLongitude = first.startLongitude
        m.startAddress = first.startAddress
        m.endTimeMillis = last.endTimeMillis
        m.endLatitude = last.endLatitude
        m.endLongitude = last.endLongitude
        m.endAddress = last.endAddress
        m.distanceMiles = a.distanceMiles + b.distanceMiles
        if m.organization.trimmed.isEmpty { m.organization = b.organization }
        m.isManual = a.isManual || b.isManual
        let route = (routes.route(a.id) + routes.route(b.id)).sorted { $0.timestampMillis < $1.timestampMillis }
        routes.setRoute(a.id, route)
        routes.setRoute(b.id, [])
        data.drives.removeAll { $0.id == b.id }
        put(m)
    }

    func mergeAll(_ ids: [Int64]) {
        guard let first = ids.first else { return }
        ids.dropFirst().forEach { merge(first, $0) }
    }

    /// Splits a trip at a route point; both halves keep their part of the route. Returns the new trip's id.
    func split(_ id: Int64, at index: Int) -> Int64? {
        let points = routes.route(id)
        guard var first = drive(id), TripSplit.canSplit(points), index >= 1, index <= points.count - 2 else { return nil }
        let miles = TripSplit.miles(points, at: index, total: first.distanceMiles)
        let at = points[index]
        var second = first
        second.id = newId()
        second.startTimeMillis = at.timestampMillis
        second.startLatitude = at.latitude
        second.startLongitude = at.longitude
        second.startAddress = ""
        second.distanceMiles = miles.second
        second.isManual = true
        first.endTimeMillis = at.timestampMillis
        first.endLatitude = at.latitude
        first.endLongitude = at.longitude
        first.endAddress = ""
        first.distanceMiles = miles.first
        first.isManual = true
        put(first)
        put(second)
        routes.setRoute(first.id, Array(points[...index]))
        routes.setRoute(second.id, Array(points[index...]))
        return second.id
    }

    func delete(_ id: Int64) -> DeletedDrive? {
        guard let d = drive(id) else { return nil }
        let deleted = DeletedDrive(drive: d, route: routes.route(id))
        data.drives.removeAll { $0.id == id }
        routes.setRoute(id, [])
        return deleted
    }

    func undo(_ deleted: DeletedDrive) {
        put(deleted.drive)
        routes.setRoute(deleted.drive.id, deleted.route)
    }

    /// Trips that look like one split road trip, newest group first.
    func roadTripSuggestions() -> [[Drive]] {
        let sorted = data.drives.sorted { $0.startTimeMillis < $1.startTimeMillis }
        // Never offer to re-join trips the user typed in or split apart on purpose.
        let blocked = zip(sorted, sorted.dropFirst()).filter { $0.isManual || $1.isManual }.map { RoadTripPolicy.pairKey($0.id, $1.id) }
        let groups = RoadTripPolicy.suggestionGroups(sorted.map(\.leg), data.places, dismissed: data.settings.dismissedMerges.union(blocked))
        return groups.map { $0.compactMap(drive) }.sorted { $0[0].startTimeMillis > $1[0].startTimeMillis }
    }

    func dismissSuggestion(_ group: [Drive]) {
        for (a, b) in zip(group, group.dropFirst()) { data.settings.dismissedMerges.insert(RoadTripPolicy.pairKey(a.id, b.id)) }
    }

    // MARK: Places and rules

    @discardableResult
    func savePlace(_ place: Place) -> Int64 {
        var p = place
        if p.id == 0 { p.id = newId() }
        if let i = data.places.firstIndex(where: { $0.id == p.id }) {
            data.places[i] = p
            for r in data.rules.indices where data.rules[r].placeId == p.id { data.rules[r].radiusMeters = p.radiusMeters }
        } else {
            data.places.append(p)
        }
        return p.id
    }

    func deletePlace(_ id: Int64) {
        data.places.removeAll { $0.id == id }
        data.rules.removeAll { $0.placeId == id }
    }

    /// Returns how many past unclassified trips the rule sorted.
    @discardableResult
    func addRule(placeId: Int64, anchor: RuleAnchor, category: DriveCategory, applyToPastTrips: Bool) -> Int {
        guard let place = data.places.first(where: { $0.id == placeId }) else { return 0 }
        let existing = data.rules.first { $0.placeId == placeId && $0.anchor == anchor }
        // A "to or from" rule covers the place's separate start and end rules, so it replaces them.
        data.rules.removeAll { $0.placeId == placeId && ($0.anchor == anchor || anchor == .either) }
        let rule = Rule(id: existing?.id ?? newId(), placeId: placeId, anchor: anchor, category: category, radiusMeters: place.radiusMeters)
        data.rules.append(rule)
        guard applyToPastTrips else { return 0 }
        var count = 0
        for i in data.drives.indices where data.drives[i].category == .unclassified {
            if RulesEngine.touches(anchor, data.drives[i].leg, place, rule.radiusMeters) {
                data.drives[i].category = category
                data.drives[i].appliedRuleId = rule.id
                count += 1
            }
        }
        return count
    }

    func setRuleEnabled(_ id: Int64, _ enabled: Bool) {
        guard let i = data.rules.firstIndex(where: { $0.id == id }) else { return }
        data.rules[i].enabled = enabled
        data.rules[i].suggested = false
    }

    func deleteRule(_ id: Int64) { data.rules.removeAll { $0.id == id } }

    private func suggestRules() {
        let sorted = data.drives.filter { $0.category != .unclassified }
        for s in RulesEngine.suggest(sorted, places: data.places)
        where !data.rules.contains(where: { $0.placeId == s.place.id && $0.category == s.category }) {
            data.rules.append(Rule(id: newId(), placeId: s.place.id, anchor: .either, category: s.category,
                                   radiusMeters: s.place.radiusMeters, enabled: false, suggested: true))
        }
    }

    func addOdometer(_ reading: Double, at date: Date, note: String) {
        data.odometer.append(OdometerReading(id: newId(), timestampMillis: date.millis, reading: reading, note: note.trimmed))
    }

    // MARK: Backup

    func backup(appVersion: String, now: Date = Date()) -> BackupFile {
        let rows = data.drives.flatMap { d in routes.route(d.id).map { RouteRow(driveId: d.id, point: $0) } }
        return BackupFile(exportedAtMillis: now.millis, appVersion: appVersion, drives: data.drives, places: data.places,
                          rules: data.rules, settings: data.settings, routes: rows, odometer: data.odometer)
    }

    /// Replace swaps everything for the backup; merge adds what this phone doesn't have yet.
    /// Returns how many trips were added.
    @discardableResult
    func restore(_ b: BackupFile, replace: Bool) -> Int {
        if replace {
            data.drives.forEach { routes.setRoute($0.id, []) }
            let mine = data.settings
            data.drives = []
            data.places = []
            data.rules = []
            data.odometer = []
            data.settings = b.settings.keepingPhoneOnly(from: mine)
            data.settings.dismissedMerges = []
        }
        var placeIds: [Int64: Int64] = [:]
        for p in b.places {
            if let same = data.places.first(where: { $0.name == p.name && Geo.meters($0.latitude, $0.longitude, p.latitude, p.longitude) < 50 }) {
                placeIds[p.id] = same.id
            } else {
                var copy = p
                copy.id = newId()
                placeIds[p.id] = copy.id
                data.places.append(copy)
            }
        }
        var ruleIds: [Int64: Int64] = [:]
        for r in b.rules {
            guard let placeId = placeIds[r.placeId] else { continue }
            if let same = data.rules.first(where: { $0.placeId == placeId && $0.anchor == r.anchor && $0.category == r.category }) {
                ruleIds[r.id] = same.id
            } else {
                var copy = r
                copy.id = newId()
                copy.placeId = placeId
                ruleIds[r.id] = copy.id
                data.rules.append(copy)
            }
        }
        let byDrive = Dictionary(grouping: b.routes, by: \.driveId)
        var seen = Set(data.drives.map { "\($0.startTimeMillis)-\($0.endTimeMillis)" })
        var added = 0
        for d in b.drives where replace || seen.insert("\(d.startTimeMillis)-\(d.endTimeMillis)").inserted {
            var copy = d
            copy.id = newId()
            copy.appliedRuleId = d.appliedRuleId.flatMap { ruleIds[$0] }
            data.drives.append(copy)
            if let rows = byDrive[d.id] { routes.setRoute(copy.id, rows.map(\.point).sorted { $0.timestampMillis < $1.timestampMillis }) }
            added += 1
        }
        for o in b.odometer where !data.odometer.contains(where: { $0.timestampMillis == o.timestampMillis && $0.reading == o.reading }) {
            var copy = o
            copy.id = newId()
            data.odometer.append(copy)
        }
        return added
    }
}
