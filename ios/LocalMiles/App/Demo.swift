import Foundation

/// Made-up trips for screenshots (`-demo`). Nothing here is real, and nothing is saved.
enum Demo {
    static var isOn: Bool { ProcessInfo.processInfo.arguments.contains("-demo") }

    static func argument(_ name: String) -> String? {
        let args = ProcessInfo.processInfo.arguments
        guard let i = args.firstIndex(of: name), i + 1 < args.count else { return nil }
        return args[i + 1]
    }

    static func ledger(now: Date = Date(), calendar: Calendar = .current) -> Ledger {
        let ledger = Ledger()
        ledger.data.settings.onboarded = true
        // Round made-up numbers, only to show that amounts follow the rates someone types in.
        ledger.data.settings.mileageRates = MileageRates([.business: 0.5, .volunteer: 0.25])
        func place(_ name: String, _ address: String, _ lat: Double, _ lon: Double, _ org: String = "") -> Place {
            var p = Place(name: name, formattedAddress: address, latitude: lat, longitude: lon, radiusMeters: 200, organization: org)
            p.id = ledger.savePlace(p)
            return p
        }
        let home = place("Home", "12 Maple Ave, Springfield", 37.2030, -93.2850)
        let office = place("Office", "400 Main St, Springfield", 37.2089, -93.2923)
        let client = place("Riverside Supply", "88 Dock Rd, Springfield", 37.2410, -93.2480, "Riverside Supply")
        let food = place("Food Pantry", "210 Elm St, Springfield", 37.1795, -93.3170, "Springfield Food Pantry")
        let shop = place("Hardware Store", "55 Center Blvd, Springfield", 37.1700, -93.2600)
        let airport = place("Airport", "1 Airport Way, Springfield", 37.2430, -93.3900)

        let days: [(Int, Int, Int, Place, Place, Double, DriveCategory, String)] = [
            (0, 8, 5, home, office, 3.4, .business, ""),
            (0, 7, 10, shop, home, 4.9, .unclassified, ""),
            (1, 17, 32, office, home, 3.6, .personal, ""),
            (1, 13, 15, office, client, 9.8, .business, "Quarterly delivery review"),
            (1, 8, 2, home, office, 3.4, .business, ""),
            (2, 10, 20, home, food, 5.2, .volunteer, "Saturday sorting shift"),
            (3, 15, 40, client, office, 9.6, .business, ""),
            (3, 9, 12, home, airport, 14.7, .business, "Trade show"),
            (4, 18, 25, home, shop, 5.1, .personal, ""),
            (5, 8, 8, home, office, 3.5, .business, ""),
            (7, 11, 0, office, client, 9.9, .business, "Site visit"),
            (9, 14, 30, food, home, 5.3, .volunteer, ""),
            (12, 9, 45, home, airport, 14.6, .business, ""),
            (20, 16, 10, client, home, 11.2, .business, ""),
            (34, 9, 5, home, client, 11.4, .business, ""),
            (48, 12, 0, home, food, 5.2, .volunteer, ""),
        ]
        for (ago, hour, minute, from, to, miles, category, notes) in days {
            let day = calendar.date(byAdding: .day, value: -ago, to: now)!
            let start = calendar.date(bySettingHour: hour, minute: minute, second: 0, of: day)!
            let end = start.addingTimeInterval(miles / 27 * 3600 + 240)
            let id = ledger.upsertManual(Drive(
                startTimeMillis: start.millis, endTimeMillis: end.millis, startLatitude: from.latitude, startLongitude: from.longitude,
                endLatitude: to.latitude, endLongitude: to.longitude, startAddress: from.formattedAddress, endAddress: to.formattedAddress,
                distanceMiles: miles, category: category, purposeNotes: notes, organization: [from, to].map(\.organization).first { !$0.isEmpty } ?? ""
            ))
            ledger.routes.setRoute(id, route(from, to, start.millis, end.millis))
        }
        ledger.addRule(placeId: office.id, anchor: .either, category: .business, applyToPastTrips: false)
        ledger.addRule(placeId: food.id, anchor: .either, category: .volunteer, applyToPastTrips: false)
        ledger.addOdometer(41_250, at: calendar.date(byAdding: .month, value: -6, to: now)!, note: "Start of year")
        ledger.data.settings.helpContacts = [EmergencyContact(name: "Sam", phone: "5550100")]
        return ledger
    }

    /// A stepped line, like driving city blocks.
    private static func route(_ a: Place, _ b: Place, _ from: Int64, _ to: Int64) -> [RoutePoint] {
        let steps = 6
        var corners = [(a.latitude, a.longitude)]
        for i in 1...steps {
            let t = Double(i) / Double(steps), before = Double(i - 1) / Double(steps)
            let lat = a.latitude + (b.latitude - a.latitude) * t
            corners.append((lat, a.longitude + (b.longitude - a.longitude) * before))
            corners.append((lat, a.longitude + (b.longitude - a.longitude) * t))
        }
        return corners.enumerated().map { i, c in
            RoutePoint(timestampMillis: from + (to - from) * Int64(i) / Int64(corners.count - 1), latitude: c.0, longitude: c.1)
        }
    }
}
