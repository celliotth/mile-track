import Foundation
import UserNotifications

/// The "Drive saved" notification with its sort buttons, and the Sunday reminder.
final class Notifier: NSObject, UNUserNotificationCenterDelegate {
    static let shared = Notifier()
    /// Called on the main thread when a trip is sorted from its notification.
    var onSort: ((Int64, DriveCategory) -> Void)?
    var onOpen: ((Int64) -> Void)?

    private static let driveCategory = "drive"
    private static let weekly = "weekly"

    func start() {
        let center = UNUserNotificationCenter.current()
        center.delegate = self
        let actions = [DriveCategory.business, .personal, .volunteer].map {
            UNNotificationAction(identifier: $0.rawValue, title: $0.label, options: [])
        }
        center.setNotificationCategories([UNNotificationCategory(identifier: Self.driveCategory, actions: actions, intentIdentifiers: [])])
    }

    static func ask() async {
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
    }

    static func driveSaved(_ saved: SavedDrive, useMetric: Bool) {
        let content = UNMutableNotificationContent()
        content.title = saved.joinedPrevious ? "Trip continued" : "Trip saved"
        let distance = Units(metric: useMetric).text(saved.distanceMiles)
        if saved.category == .unclassified {
            content.body = "\(distance). Hold this to sort it."
            content.categoryIdentifier = driveCategory
        } else {
            content.body = "\(distance), sorted as \(saved.category.label)."
        }
        content.userInfo = ["drive": saved.id]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "drive-\(saved.id)", content: content, trigger: nil))
    }

    static func clearDrive(_ id: Int64) {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["drive-\(id)"])
    }

    /// Sunday at 6 PM, only while trips still need sorting.
    static func scheduleWeekly(on: Bool, toReview: Int) {
        let center = UNUserNotificationCenter.current()
        guard on, toReview > 0 else {
            center.removePendingNotificationRequests(withIdentifiers: [weekly])
            return
        }
        let content = UNMutableNotificationContent()
        content.title = "Trips to sort"
        content.body = toReview == 1 ? "1 trip still needs a category." : "\(toReview) trips still need a category."
        let when = UNCalendarNotificationTrigger(dateMatching: DateComponents(hour: 18, weekday: 1), repeats: false)
        center.add(UNNotificationRequest(identifier: weekly, content: content, trigger: when))
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let id = (response.notification.request.content.userInfo["drive"] as? NSNumber)?.int64Value
        let action = response.actionIdentifier
        DispatchQueue.main.async {
            if let id {
                if let category = DriveCategory(rawValue: action) { self.onSort?(id, category) } else { self.onOpen?(id) }
            }
            completionHandler()
        }
    }
}

/// Distances in the unit the user picked. Everything is stored in miles.
struct Units {
    var metric: Bool
    var name: String { metric ? "km" : "mi" }
    func value(_ miles: Double) -> Double { metric ? miles * 1.609344 : miles }
    func text(_ miles: Double, decimals: Int = 1) -> String { value(miles).formatted(.number.precision(.fractionLength(decimals))) + " " + name }
}
