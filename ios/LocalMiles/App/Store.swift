import CoreLocation
import SwiftUI
import UIKit

/// The app's state: what the screens show, saved after every change.
@MainActor
final class Store: ObservableObject {
    @Published private(set) var data: AppData
    /// False until the saved trips have been read. Nothing is written before then.
    @Published private(set) var isLoaded = false
    @Published var lastDeleted: DeletedDrive?
    @Published var saveFailed = false

    let disk: Disk?
    private let ledger: Ledger
    private var pending: [CompletedDrive] = []
    private var isFillingAddresses = false

    /// Whether Pro features apply to new trips.
    var isPro: () -> Bool = { false }
    var onChange: () -> Void = {}

    init(disk: Disk) {
        self.disk = disk
        ledger = Ledger(routes: disk)
        data = ledger.data
        load()
    }

    /// Sample data that is never written anywhere, for screenshots and previews.
    init(demo: Ledger) {
        disk = nil
        ledger = demo
        data = demo.data
        isLoaded = true
    }

    func load() {
        guard !isLoaded, let disk else { return }
        guard case .ready(let loaded) = disk.load() else { return }
        ledger.data = loaded
        data = loaded
        isLoaded = true
        disk.keepDailyCopy(loaded)
        let waiting = pending
        pending = []
        waiting.forEach { finish($0) }
    }

    @discardableResult
    func change<T>(_ work: (Ledger) -> T) -> T {
        let result = work(ledger)
        data = ledger.data
        if isLoaded, let disk { saveFailed = !disk.save(data) }
        onChange()
        return result
    }

    var settings: UserSettings { data.settings }

    func binding<V>(_ key: WritableKeyPath<UserSettings, V>) -> Binding<V> {
        Binding(get: { self.data.settings[keyPath: key] }, set: { v in self.change { $0.data.settings[keyPath: key] = v } })
    }

    /// Rates for a report: none when the user wants total miles only.
    var reportRates: MileageRates { settings.amountsOnReports ? settings.mileageRates : MileageRates() }
    var drivesNewestFirst: [Drive] { data.drives.sorted { $0.startTimeMillis > $1.startTimeMillis } }
    var unclassifiedCount: Int { data.drives.filter { $0.category == .unclassified }.count }
    var organizations: [String] { ledger.organizations }
    var roadTripSuggestions: [[Drive]] { ledger.roadTripSuggestions() }

    func route(_ id: Int64) -> [RoutePoint] { ledger.routes.route(id) }
    func drive(_ id: Int64) -> Drive? { data.drives.first { $0.id == id } }

    // MARK: Finished drives

    /// Saves a trip the phone detected. Returns nil when it wasn't kept (riding as a passenger).
    @discardableResult
    func finish(_ drive: CompletedDrive) -> SavedDrive? {
        guard isLoaded else {
            pending.append(drive)
            return nil
        }
        let passenger = settings.passenger
        let discard = passenger.shouldDiscard(start: drive.startTimeMillis, end: drive.endTimeMillis)
        if passenger.oneRide { change { $0.data.settings.passenger = .off } }
        if discard { return nil }
        let saved = change { $0.save(drive, pro: isPro()) }
        Task { await fillAddresses() }
        Notifier.driveSaved(saved, useMetric: settings.useMetric)
        return saved
    }

    func setCategory(_ id: Int64, _ category: DriveCategory) {
        change { $0.setCategory(id, category, pro: isPro()) }
        Notifier.clearDrive(id)
    }

    func delete(_ id: Int64) {
        lastDeleted = change { $0.delete(id) }
        Notifier.clearDrive(id)
    }

    func undoDelete() {
        guard let lastDeleted else { return }
        change { $0.undo(lastDeleted) }
        self.lastDeleted = nil
    }

    // MARK: Addresses

    /// Looks up addresses still missing. Trips recorded without signal get theirs next time.
    func fillAddresses() async {
        guard disk != nil, isLoaded, !isFillingAddresses else { return }
        isFillingAddresses = true
        defer { isFillingAddresses = false }
        let geocoder = CLGeocoder()
        // Newest first, a few at a time: Apple limits how often an app may ask.
        for id in drivesNewestFirst.filter({ Self.needsAddress($0) }).prefix(15).map(\.id) {
            for atStart in [true, false] {
                guard let d = drive(id) else { break }
                let lat = atStart ? d.startLatitude : d.endLatitude, lon = atStart ? d.startLongitude : d.endLongitude
                guard (atStart ? d.startAddress : d.endAddress).isEmpty, lat != 0 || lon != 0 else { continue }
                do {
                    let marks = try await geocoder.reverseGeocodeLocation(CLLocation(latitude: lat, longitude: lon))
                    set(marks.first.map(Self.address) ?? "", id, atStart, lat, lon)
                } catch let error as CLError where error.code == .geocodeFoundNoResult || error.code == .geocodeFoundPartialResult {
                    set("", id, atStart, lat, lon)
                } catch {
                    return // no signal, or too many requests: try again later
                }
            }
        }
    }

    private static func needsAddress(_ d: Drive) -> Bool {
        (d.startAddress.isEmpty && (d.startLatitude != 0 || d.startLongitude != 0)) || (d.endAddress.isEmpty && (d.endLatitude != 0 || d.endLongitude != 0))
    }

    private func set(_ address: String, _ id: Int64, _ atStart: Bool, _ lat: Double, _ lon: Double) {
        let text = address.isEmpty ? String(format: "%.5f, %.5f", lat, lon) : address
        change { ledger in
            guard let i = ledger.data.drives.firstIndex(where: { $0.id == id }) else { return }
            // The trip may have been joined onto while the lookup ran.
            if atStart, ledger.data.drives[i].startLatitude == lat, ledger.data.drives[i].startLongitude == lon {
                ledger.data.drives[i].startAddress = text
            } else if !atStart, ledger.data.drives[i].endLatitude == lat, ledger.data.drives[i].endLongitude == lon {
                ledger.data.drives[i].endAddress = text
            }
        }
    }

    static func address(_ p: CLPlacemark) -> String {
        let street = [p.subThoroughfare, p.thoroughfare].compactMap { $0 }.joined(separator: " ")
        let region = [p.administrativeArea, p.postalCode].compactMap { $0 }.joined(separator: " ")
        var parts = [street.isEmpty ? (p.name ?? "") : street, p.locality ?? "", region].filter { !$0.isEmpty }
        if parts.count >= 2, parts[0] == parts[1] { parts.removeFirst() }
        return parts.joined(separator: ", ")
    }

    // MARK: Backup

    static let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
    static let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"

    func makeBackup() -> BackupFile { ledger.backup(appVersion: "\(Self.version) (iPhone)") }

    func restore(_ backup: BackupFile, replace: Bool) -> Int {
        // Keep today's trips in a safety copy first, in case this was the wrong file.
        disk?.keepDailyCopy(data)
        return change { $0.restore(backup, replace: replace) }
    }

    func restore(_ copy: Disk.Copy) -> Int {
        let d = copy.data
        let file = BackupFile(exportedAtMillis: 0, appVersion: "", drives: d.drives, places: d.places, rules: d.rules,
                              settings: d.settings, odometer: d.odometer)
        return change { $0.restore(file, replace: false) }
    }
}
