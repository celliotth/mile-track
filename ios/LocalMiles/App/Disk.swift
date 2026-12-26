import Foundation

/// The app's own files. Trips stay on this iPhone unless the user makes a backup or shares a report.
final class Disk: RouteStore {
    enum Loaded {
        case ready(AppData)
        /// The phone hasn't been unlocked since it restarted, so nothing can be read yet.
        case locked
    }

    let folder: URL
    private var dataFile: URL { folder.appendingPathComponent("data.json") }
    private var routesFolder: URL { folder.appendingPathComponent("routes") }
    private var copiesFolder: URL { folder.appendingPathComponent("copies") }
    private var trackerFile: URL { folder.appendingPathComponent("tracker.json") }

    init(folder: URL? = nil) {
        let fm = FileManager.default
        self.folder = folder ?? fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("LocalMiles")
        for f in [self.folder, routesFolder, copiesFolder] { try? fm.createDirectory(at: f, withIntermediateDirectories: true) }
    }

    /// Location wakes the app while the phone is locked, so files must be usable after the first unlock.
    @discardableResult
    private func write(_ data: Data, to url: URL) -> Bool {
        do {
            try data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return true
        } catch {
            return false
        }
    }

    // MARK: Trips, places, rules, settings

    func load() -> Loaded {
        let fm = FileManager.default
        guard fm.fileExists(atPath: dataFile.path) else { return .ready(newestCopy() ?? AppData()) }
        guard let bytes = try? Data(contentsOf: dataFile) else { return .locked }
        if let data = try? JSONDecoder().decode(AppData.self, from: bytes) { return .ready(data) }
        // Unreadable contents: keep the file for support and go back to the newest good copy.
        try? fm.moveItem(at: dataFile, to: folder.appendingPathComponent("unreadable-\(Date().millis).json"))
        return .ready(newestCopy() ?? AppData())
    }

    @discardableResult
    func save(_ data: AppData) -> Bool {
        guard let bytes = try? JSONEncoder().encode(data) else { return false }
        return write(bytes, to: dataFile)
    }

    // MARK: Routes

    private func routeFile(_ id: Int64) -> URL { routesFolder.appendingPathComponent("\(id).json") }

    func route(_ driveId: Int64) -> [RoutePoint] {
        guard let bytes = try? Data(contentsOf: routeFile(driveId)) else { return [] }
        return (try? JSONDecoder().decode([RoutePoint].self, from: bytes)) ?? []
    }

    func setRoute(_ driveId: Int64, _ points: [RoutePoint]) {
        if points.isEmpty {
            try? FileManager.default.removeItem(at: routeFile(driveId))
        } else if let bytes = try? JSONEncoder().encode(points) {
            write(bytes, to: routeFile(driveId))
        }
    }

    // MARK: Safety copies

    struct Copy: Identifiable {
        var id: String
        var data: AppData
    }

    /// One copy a day, the last seven kept.
    func keepDailyCopy(_ data: AppData, now: Date = Date()) {
        guard !data.drives.isEmpty, let bytes = try? JSONEncoder().encode(data) else { return }
        let file = copiesFolder.appendingPathComponent(Formats.date("yyyy-MM-dd").string(from: now) + ".json")
        if FileManager.default.fileExists(atPath: file.path) { return }
        write(bytes, to: file)
        for old in copyFiles().dropFirst(7) { try? FileManager.default.removeItem(at: old) }
    }

    private func copyFiles() -> [URL] {
        ((try? FileManager.default.contentsOfDirectory(at: copiesFolder, includingPropertiesForKeys: nil)) ?? [])
            .filter { $0.pathExtension == "json" }
            .sorted { $0.lastPathComponent > $1.lastPathComponent }
    }

    func copies() -> [Copy] {
        copyFiles().compactMap { url in
            guard let bytes = try? Data(contentsOf: url), let data = try? JSONDecoder().decode(AppData.self, from: bytes) else { return nil }
            return Copy(id: url.deletingPathExtension().lastPathComponent, data: data)
        }
    }

    private func newestCopy() -> AppData? { copies().first?.data }

    // MARK: The drive in progress

    struct TrackerState: Codable {
        var drive: EngineSnapshot?
        /// Where the car was last seen parked.
        var parked: GpsSample?
    }

    func saveTracker(_ state: TrackerState) {
        if let bytes = try? JSONEncoder().encode(state) { write(bytes, to: trackerFile) }
    }

    func loadTracker() -> TrackerState? {
        (try? Data(contentsOf: trackerFile)).flatMap { try? JSONDecoder().decode(TrackerState.self, from: $0) }
    }
}
