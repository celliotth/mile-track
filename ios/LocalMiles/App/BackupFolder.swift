import SwiftUI

/// Backups in a folder the user picked in the Files app (iCloud Drive, Google Drive, On My iPhone).
@MainActor
final class BackupFolder: ObservableObject {
    @Published private(set) var name: String?
    @Published private(set) var busy = false
    @Published var message: String?

    private let store: Store
    private let key = "backupFolder"

    init(store: Store) {
        self.store = store
        name = folder()?.lastPathComponent
    }

    private func folder() -> URL? {
        guard let bookmark = UserDefaults.standard.data(forKey: key) else { return nil }
        var stale = false
        guard let url = try? URL(resolvingBookmarkData: bookmark, bookmarkDataIsStale: &stale) else { return nil }
        if stale { remember(url) }
        return url
    }

    private func remember(_ url: URL) {
        let open = url.startAccessingSecurityScopedResource()
        defer { if open { url.stopAccessingSecurityScopedResource() } }
        if let bookmark = try? url.bookmarkData() { UserDefaults.standard.set(bookmark, forKey: key) }
    }

    func choose(_ url: URL) async {
        remember(url)
        name = url.lastPathComponent
        store.change { $0.data.settings.autoBackup = true }
        await backUp()
    }

    /// Once a day, when the app is opened or closed.
    func backUpIfDue() async {
        let s = store.settings
        guard s.autoBackup, name != nil, store.isLoaded, !store.data.drives.isEmpty,
              Date().millis - s.lastBackupMillis > 24 * 3_600_000 else { return }
        await backUp(quiet: true)
    }

    func backUp(quiet: Bool = false) async {
        guard !busy, store.isLoaded else { return }
        guard let url = folder() else {
            message = "Choose a backup folder first."
            return
        }
        busy = true
        defer { busy = false }
        let file = store.makeBackup()
        do {
            try await Task.detached(priority: .utility) { try Self.write(file, into: url) }.value
            store.change { $0.data.settings.lastBackupMillis = Date().millis }
            if !quiet { message = "Backed up \(file.drives.count) trips to \(url.lastPathComponent)." }
        } catch {
            if !quiet { message = "The backup couldn't be saved. Try choosing the folder again. (\(error.localizedDescription))" }
        }
    }

    nonisolated private static func write(_ backup: BackupFile, into folder: URL) throws {
        let open = folder.startAccessingSecurityScopedResource()
        defer { if open { folder.stopAccessingSecurityScopedResource() } }
        let bytes = try backup.encoded()
        var problem: NSError?
        var failure: Error?
        NSFileCoordinator().coordinate(writingItemAt: folder.appendingPathComponent(BackupFile.fileName()), options: .forReplacing, error: &problem) { url in
            do { try bytes.write(to: url, options: .atomic) } catch { failure = error }
        }
        if let error = problem ?? failure { throw error }
        // Keep the newest 14.
        let mine = ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [])
            .filter { $0.lastPathComponent.hasPrefix(BackupFile.prefix) && $0.pathExtension == "json" }
            .sorted { $0.lastPathComponent > $1.lastPathComponent }
        for old in mine.dropFirst(14) { try? FileManager.default.removeItem(at: old) }
    }

    /// Reads a backup the user picked in the Files app.
    nonisolated static func read(_ url: URL) throws -> BackupFile {
        let open = url.startAccessingSecurityScopedResource()
        defer { if open { url.stopAccessingSecurityScopedResource() } }
        return try BackupFile.decode(Data(contentsOf: url))
    }
}
