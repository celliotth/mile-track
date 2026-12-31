import Foundation

/// `[driveId, time, lat, lng]`
struct RouteRow: Codable, Equatable {
    var driveId: Int64
    var point: RoutePoint

    init(driveId: Int64, point: RoutePoint) {
        self.driveId = driveId
        self.point = point
    }

    init(from decoder: Decoder) throws {
        var c = try decoder.unkeyedContainer()
        driveId = try c.decode(Int64.self)
        point = RoutePoint(timestampMillis: try c.decode(Int64.self), latitude: try c.decode(Double.self), longitude: try c.decode(Double.self))
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.unkeyedContainer()
        try c.encode(driveId)
        try c.encode(point.timestampMillis)
        try c.encode(point.latitude)
        try c.encode(point.longitude)
    }
}

/// The Android app's backup file (MileTrackBackup.kt), so one can be restored on the other.
struct BackupFile: Codable, Equatable {
    static let schema = 1
    static let prefix = "localmiles-backup-"

    var schemaVersion = BackupFile.schema
    var exportedAtMillis: Int64
    var appVersion: String
    var drives: [Drive]
    var places: [Place]
    var rules: [Rule]
    var settings: UserSettings
    var routes: [RouteRow] = []
    var odometer: [OdometerReading] = []

    enum Problem: LocalizedError {
        case notABackup, tooNew
        var errorDescription: String? {
            switch self {
            case .notABackup: return "That file isn't a LocalMiles backup."
            case .tooNew: return "That backup was made by a newer version of LocalMiles. Update the app, then try again."
            }
        }
    }

    static func fileName(_ now: Date = Date()) -> String { prefix + Formats.date("yyyyMMdd-HHmmss").string(from: now) + ".json" }

    /// Settings that belong to this phone, such as emergency contacts, never leave it.
    private static let phoneOnly = ["passenger", "dismissedMerges", "onboarded", "helpName", "helpContacts", "autoBackup", "lastBackupMillis"]

    func encoded() throws -> Data {
        guard var root = try JSONSerialization.jsonObject(with: JSONEncoder().encode(self)) as? [String: Any],
              var settings = root["settings"] as? [String: Any] else { throw Problem.notABackup }
        Self.phoneOnly.forEach { settings[$0] = nil }
        root["settings"] = settings
        return try JSONSerialization.data(withJSONObject: root, options: [.sortedKeys])
    }

    static func decode(_ data: Data) throws -> BackupFile {
        struct Version: Decodable { var schemaVersion: Int }
        guard let version = try? JSONDecoder().decode(Version.self, from: data) else { throw Problem.notABackup }
        if version.schemaVersion > schema { throw Problem.tooNew }
        do { return try JSONDecoder().decode(BackupFile.self, from: data) } catch { throw Problem.notABackup }
    }
}

extension BackupFile {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schemaVersion = try c.decode(Int.self, forKey: .schemaVersion)
        exportedAtMillis = c.value(.exportedAtMillis, 0)
        appVersion = c.value(.appVersion, "")
        drives = try c.decode([Drive].self, forKey: .drives)
        places = try c.decode([Place].self, forKey: .places)
        rules = try c.decode([Rule].self, forKey: .rules)
        settings = c.value(.settings, UserSettings())
        routes = c.value(.routes, [])
        odometer = c.value(.odometer, [])
    }
}
