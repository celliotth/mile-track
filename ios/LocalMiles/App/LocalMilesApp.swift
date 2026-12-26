import SwiftUI
import UIKit

/// Everything the screens share. Created at launch, also when iOS starts the app in the background.
@MainActor
final class AppModel: ObservableObject {
    static let shared = AppModel()

    let store: Store
    let pro: ProStore
    let log = DetectionLog()
    let tracker: Tracker
    let backups: BackupFolder
    /// Set when a notification asks to show a trip.
    @Published var openDrive: Int64?

    private init() {
        // Unit tests run inside the app; keep them away from real files and permissions.
        let testing = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
        store = Demo.isOn || testing ? Store(demo: Demo.ledger()) : Store(disk: Disk())
        pro = ProStore(demo: Demo.isOn || testing)
        tracker = Tracker(store: store, log: log)
        backups = BackupFolder(store: store)
        let pro = pro, store = store
        store.isPro = { pro.isPro }
        guard store.disk != nil else {
            if Demo.argument("-tab") == nil { tracker.showDemoDrive() }
            return
        }
        var reviewed: (Int, Bool)?
        store.onChange = { [unowned store] in
            let now = (store.unclassifiedCount, store.settings.weeklyReminderEnabled)
            guard reviewed == nil || reviewed! != now else { return }
            reviewed = now
            Notifier.scheduleWeekly(on: now.1, toReview: now.0)
        }
        Notifier.shared.onSort = { id, category in store.setCategory(id, category) }
        Notifier.shared.onOpen = { [weak self] id in self?.openDrive = id }
        Notifier.shared.start()
    }

    func opened() {
        store.load()
        tracker.refresh(reason: "app opened")
        Task {
            await store.fillAddresses()
            await pro.refresh()
            await backups.backUpIfDue()
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        AppModel.shared.tracker.refresh(reason: options?[.location] != nil ? "iOS noticed movement" : "app started")
        return true
    }

    func applicationProtectedDataDidBecomeAvailable(_ application: UIApplication) {
        AppModel.shared.tracker.refresh(reason: "phone unlocked")
    }
}

@main
struct LocalMilesApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @Environment(\.scenePhase) private var phase
    @StateObject private var model = AppModel.shared

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(model.store)
                .environmentObject(model.pro)
                .environmentObject(model.tracker)
                .environmentObject(model.backups)
                .environmentObject(model.log)
        }
        .onChange(of: phase) { _, now in
            if now == .active { model.opened() }
        }
    }
}
