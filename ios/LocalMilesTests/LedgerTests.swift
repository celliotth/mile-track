import XCTest
@testable import LocalMiles

private let chicago: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "America/Chicago")!
    return c
}()

private func date(_ y: Int, _ m: Int, _ d: Int, _ h: Int = 0, _ min: Int = 0) -> Date {
    chicago.date(from: DateComponents(year: y, month: m, day: d, hour: h, minute: min))!
}

private func trip(_ start: Date, _ miles: Double, _ category: DriveCategory = .unclassified, id: Int64 = 0, notes: String = "", org: String = "") -> Drive {
    Drive(id: id, startTimeMillis: start.millis, endTimeMillis: start.millis + 1_800_000, startLatitude: 35, startLongitude: -95, endLatitude: 36, endLongitude: -96,
          startAddress: "1 Home St", endAddress: "2 Office, Tulsa", distanceMiles: miles, category: category, purposeNotes: notes, organization: org)
}

private func completed(_ start: Int64, _ from: (Double, Double), _ to: (Double, Double), miles: Double = 5) -> CompletedDrive {
    CompletedDrive(startTimeMillis: start, endTimeMillis: start + 900_000, startLatitude: from.0, startLongitude: from.1, endLatitude: to.0, endLongitude: to.1, distanceMiles: miles,
                   path: [RoutePoint(timestampMillis: start, latitude: from.0, longitude: from.1), RoutePoint(timestampMillis: start + 400_000, latitude: (from.0 + to.0) / 2, longitude: from.1),
                          RoutePoint(timestampMillis: start + 900_000, latitude: to.0, longitude: to.1)])
}

final class LedgerTests: XCTestCase {
    private let home = (35.0, -95.0), office = (35.05, -95.0), shop = (35.0, -95.06)

    func testRulesSortNewTripsOnlyWithPro() {
        for pro in [true, false] {
            let ledger = Ledger()
            let id = ledger.savePlace(Place(name: "Office", latitude: office.0, longitude: office.1, organization: "Acme"))
            ledger.addRule(placeId: id, anchor: .end, category: .business, applyToPastTrips: false)
            let saved = ledger.save(completed(1_000_000, home, office), pro: pro)
            XCTAssertEqual(saved.category, pro ? .business : .unclassified)
            XCTAssertEqual(ledger.data.drives[0].organization, "Acme")
            XCTAssertEqual(ledger.routes.route(saved.id).count, 3)
        }
    }

    func testShortStopJoinsAndKeepsTheCategory() {
        let ledger = Ledger()
        let first = ledger.save(completed(0, home, office), pro: false)
        ledger.setCategory(first.id, .volunteer, pro: false)
        let second = ledger.save(completed(1_200_000, office, shop), pro: false)
        XCTAssertTrue(second.joinedPrevious)
        XCTAssertEqual(ledger.data.drives.count, 1)
        XCTAssertEqual(ledger.data.drives[0].distanceMiles, 10)
        XCTAssertEqual(ledger.data.drives[0].category, .volunteer)
        XCTAssertEqual(ledger.routes.route(first.id).count, 6)
        XCTAssertFalse(ledger.save(completed(9_000_000, shop, home), pro: false).joinedPrevious)
    }

    func testSplitMergeDeleteAndUndoKeepMilesAndRoutes() throws {
        let ledger = Ledger()
        let id = ledger.save(completed(0, home, office, miles: 9), pro: false).id
        let second = try XCTUnwrap(ledger.split(id, at: 1))
        XCTAssertEqual(ledger.data.drives.map(\.distanceMiles).reduce(0, +), 9, accuracy: 1e-9)
        XCTAssertEqual(ledger.routes.route(id).count, 2)
        XCTAssertEqual(ledger.routes.route(second).count, 2)
        ledger.mergeAll([id, second])
        XCTAssertEqual(ledger.data.drives.count, 1)
        XCTAssertEqual(ledger.data.drives[0].endLatitude, office.0)
        let before = ledger.data.drives[0]
        let deleted = try XCTUnwrap(ledger.delete(id))
        XCTAssertTrue(ledger.data.drives.isEmpty)
        ledger.undo(deleted)
        XCTAssertEqual(ledger.data.drives, [before])
        XCTAssertEqual(ledger.routes.route(id).count, 4)
    }

    func testRulesApplyToPastTripsAndAreSuggested() {
        let ledger = Ledger()
        let id = ledger.savePlace(Place(name: "Office", latitude: office.0, longitude: office.1))
        for i in 0..<3 {
            let saved = ledger.save(completed(Int64(i) * 100_000_000, home, office), pro: true)
            ledger.setCategory(saved.id, .business, pro: true)
        }
        XCTAssertEqual(ledger.data.rules.filter(\.suggested).count, 1)
        ledger.data.rules = []
        ledger.data.drives[0].category = .unclassified
        ledger.addRule(placeId: id, anchor: .start, category: .personal, applyToPastTrips: false)
        XCTAssertEqual(ledger.addRule(placeId: id, anchor: .either, category: .business, applyToPastTrips: true), 1)
        XCTAssertEqual(ledger.data.rules.count, 1, "to-or-from replaces the start rule")
        ledger.deletePlace(id)
        XCTAssertTrue(ledger.data.rules.isEmpty)
    }

    func testWorkHours() {
        func sort(_ c: DriveCategory?, _ d: Date) -> DriveCategory {
            RulesEngine.applyWorkHours(c, startMillis: d.millis, start: ClockTime(9, 0), end: ClockTime(17, 0), calendar: chicago)
        }
        XCTAssertEqual(sort(nil, date(2025, 6, 2, 10)), .business)
        XCTAssertEqual(sort(.volunteer, date(2025, 6, 2, 10)), .volunteer)
        XCTAssertEqual(sort(.unclassified, date(2025, 6, 3, 18, 30)), .unclassified)
        XCTAssertEqual(sort(nil, date(2025, 6, 7, 10)), .personal, "Saturday")
    }

    func testPassengerMode() {
        let nine = date(2026, 12, 3, 9)
        XCTAssertTrue(PassengerState.start(.thisRide, now: nine, calendar: chicago).shouldDiscard(start: 0, end: 1))
        let noon = PassengerState.start(.untilNoon, now: nine, calendar: chicago)
        XCTAssertTrue(noon.shouldDiscard(start: date(2026, 12, 3, 10).millis, end: date(2026, 12, 3, 11).millis))
        XCTAssertFalse(noon.shouldDiscard(start: date(2026, 12, 3, 13).millis, end: date(2026, 12, 3, 14).millis))
        XCTAssertFalse(noon.isOn(date(2026, 12, 3, 12, 1).millis))
        XCTAssertEqual(PassengerState.start(.restOfDay, now: nine, calendar: chicago).describe(nine, calendar: chicago), "the rest of today")
        XCTAssertFalse(PassengerState.off.shouldDiscard(start: 0, end: 1))
        XCTAssertFalse(PassengerChoice.at(date(2026, 12, 3, 14), calendar: chicago).contains(.untilNoon))
    }

    func testStopTimeout() {
        XCTAssertEqual([0, 4685, .nan, 3.5, 5.4].map(StopTimeout.clean), [3, 15, 5, 3.5, 5.5])
        XCTAssertEqual([5, 5.5].map(StopTimeout.label), ["5 min", "5.5 min"])
    }

    // MARK: The user's own rates

    func testRatesStartEmptyAndChangeFromADate() {
        let zone = chicago.timeZone
        var r = MileageRates()
        XCTAssertTrue(r.isEmpty)
        XCTAssertNil(r.perMile(.business, date(2026, 7, 1).millis, zone))
        r.add(.business, 0.5)
        r.add(.business, 0.6, from: "2026-07-01")
        r.add(.volunteer, 0.3, from: "2026-07-01")
        r.add(.unclassified, 0.4)
        r.add(.personal, 0)
        r.add(.personal, 300)
        XCTAssertEqual(r.used, [.business, .volunteer])
        XCTAssertEqual(r.perMile(.business, date(2026, 6, 30, 23, 59).millis, zone), 0.5)
        XCTAssertEqual(r.perMile(.business, date(2026, 7, 1).millis, zone), 0.6)
        XCTAssertNil(r.perMile(.volunteer, date(2026, 6, 30).millis, zone))
        XCTAssertEqual(r.encoded, "BUSINESS=0.5;BUSINESS=0.6@2026-07-01;VOLUNTEER=0.3@2026-07-01")
        XCTAssertEqual(MileageRates(encoded: r.encoded), r)
        XCTAssertEqual(MileageRates(encoded: "BUSINESS=x;NOPE=1;PERSONAL=0.2@2026-02-31;=;VOLUNTEER=0.3"), MileageRates([.volunteer: 0.3]))
        r.add(.business, 0.7, from: "2026-07-01")
        XCTAssertEqual(r[.business].map(\.perMile), [0.5, 0.7])
        r.remove(.business, r[.business][0])
        r.remove(.business, r[.business][0])
        XCTAssertEqual(r.used, [.volunteer])
        r.add(.volunteer, 0.1)
        XCTAssertEqual(r[.volunteer], [MileageRate(perMile: 0.1)], "a rate for all trips replaces the others")
        XCTAssertEqual([0.5, 0.505, 1].map(MileageRates.format), ["$0.50", "$0.505", "$1.00"])
    }

    func testRatesInBackups() throws {
        func settings(_ json: String) throws -> UserSettings { try JSONDecoder().decode(UserSettings.self, from: Data(json.utf8)) }
        XCTAssertTrue(try settings("{}").mileageRates.isEmpty)
        XCTAssertTrue(try settings("{\"useIrsRates\":true,\"mileageRate\":0.6}").mileageRates.isEmpty, "built-in rates don't carry over")
        XCTAssertEqual(try settings("{\"useIrsRates\":false,\"mileageRate\":0.6}").mileageRates, MileageRates([.business: 0.6]))
        let android = try settings("{\"mileageRates\":\"PERSONAL=0.2;BUSINESS=0.5@2026-07-01\",\"amountsOnReports\":false}")
        XCTAssertEqual(android.mileageRates.encoded, "BUSINESS=0.5@2026-07-01;PERSONAL=0.2")
        XCTAssertFalse(android.amountsOnReports)

        let ledger = Ledger()
        ledger.data.settings.mileageRates = MileageRates([.business: 0.5])
        let text = String(decoding: try ledger.backup(appVersion: "1.0").encoded(), as: UTF8.self)
        XCTAssertTrue(text.contains("\"mileageRates\":\"BUSINESS=0.5\""))
        XCTAssertFalse(text.lowercased().contains("irs"))
        let old = Ledger().backup(appVersion: "1.0")
        _ = ledger.restore(old, replace: true)
        XCTAssertEqual(ledger.data.settings.mileageRates, MileageRates([.business: 0.5]), "a backup without rates keeps the ones here")
    }

    // MARK: Backup

    func testBackupRoundTripWithoutPhoneOnlySettings() throws {
        let ledger = Ledger()
        ledger.savePlace(Place(name: "Office", latitude: office.0, longitude: office.1))
        ledger.data.settings.helpContacts = [EmergencyContact(name: "Sam", phone: "5550100")]
        ledger.data.settings.workHoursStart = ClockTime(8, 30)
        ledger.addRule(placeId: 1, anchor: .end, category: .business, applyToPastTrips: false)
        _ = ledger.save(completed(1_766_700_000_000, home, office), pro: true)
        ledger.addOdometer(41_000, at: date(2026, 1, 1), note: "Start")
        let bytes = try ledger.backup(appVersion: "1.0").encoded()
        let text = String(decoding: bytes, as: UTF8.self)
        XCTAssertFalse(text.contains("5550100"))
        XCTAssertTrue(text.contains("\"workHoursStart\":\"08:30\""))
        XCTAssertTrue(text.contains("1766700000000,"), "times stay whole numbers: Android reads them as longs")

        let other = Ledger()
        XCTAssertEqual(other.restore(try BackupFile.decode(bytes), replace: true), 1)
        XCTAssertEqual(other.data.drives[0].distanceMiles, 5)
        XCTAssertEqual(other.data.drives[0].appliedRuleId, other.data.rules[0].id)
        XCTAssertEqual(other.data.rules[0].placeId, other.data.places[0].id)
        XCTAssertEqual(other.routes.route(other.data.drives[0].id).count, 3)
        XCTAssertEqual(other.data.settings.workHoursStart, ClockTime(8, 30))
        XCTAssertEqual(other.restore(try BackupFile.decode(bytes), replace: false), 0, "merging the same backup adds nothing")
        XCTAssertEqual(other.data.places.count, 1)
        XCTAssertEqual(other.data.odometer.count, 1)
    }

    func testReadsAnAndroidBackup() throws {
        let json = """
        {"schemaVersion":1,"exportedAtMillis":1766700000000,"appVersion":"1.9.114",
         "drives":[{"id":7,"startTimeMillis":1766600000000,"endTimeMillis":1766603600000,"startLatitude":36,"startLongitude":-95.5,"endLatitude":36.1,"endLongitude":-95.6,
           "startAddress":"A","endAddress":"B","distanceMiles":12,"category":"BUSINESS","isManual":false,"appliedRuleId":null}],
         "places":[{"id":3,"name":"Office","latitude":36,"longitude":-95.5}],"rules":[],
         "settings":{"useMetric":false,"stopTimeoutMinutes":5.5,"workHoursStart":"09:00","workHoursEnd":"17:00","themeMode":"DARK","accentColor":"TEAL","mapDark":"x"},
         "routes":[[7,1766600000000,36.0,-95.5],[7,1766603600000,36.1,-95.6]]}
        """
        let b = try BackupFile.decode(Data(json.utf8))
        XCTAssertEqual(b.drives[0].category, .business)
        XCTAssertNil(b.drives[0].appliedRuleId)
        XCTAssertEqual(b.places[0].radiusMeters, 200)
        XCTAssertEqual(b.settings.accentColor, .teal)
        XCTAssertEqual(b.settings.stopTimeoutMinutes, 5.5)
        XCTAssertEqual(b.routes.count, 2)
        XCTAssertThrowsError(try BackupFile.decode(Data("{}".utf8)))
        XCTAssertThrowsError(try BackupFile.decode(Data("{\"schemaVersion\":2}".utf8)))
    }

    func testDiskSurvivesACorruptFile() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let disk = Disk(folder: folder)
        var data = AppData()
        data.drives = [trip(date(2026, 12, 1, 8), 4, id: 9)]
        XCTAssertTrue(disk.save(data))
        guard case .ready(let read) = disk.load() else { return XCTFail("not readable") }
        XCTAssertEqual(read.drives, data.drives)
        XCTAssertEqual(read.nextId, 10, "new ids never reuse an old one")
        disk.keepDailyCopy(read)
        try Data("not json".utf8).write(to: folder.appendingPathComponent("data.json"))
        guard case .ready(let rescued) = disk.load() else { return XCTFail("not readable") }
        XCTAssertEqual(rescued.drives, data.drives)
        disk.setRoute(9, [RoutePoint(timestampMillis: 5, latitude: 1.5, longitude: 2.5)])
        XCTAssertEqual(disk.route(9).count, 1)
        disk.setRoute(9, [])
        XCTAssertTrue(disk.route(9).isEmpty)
    }

    // MARK: Reports

    private let december = ReportingPeriod(.month, containing: date(2026, 12, 10), calendar: chicago)
    private let rates = MileageRates([.business: 0.70, .volunteer: 0.25])

    private func report(_ filter: ReportFilter = ReportFilter(), rates: MileageRates? = nil) -> MileageReport {
        let drives = [trip(date(2026, 12, 2, 6), 10, .volunteer, notes: "Troop meeting"), trip(date(2026, 12, 1, 8), 20, .business, org: "Acme"),
                      trip(date(2026, 12, 3, 2), 5, .personal), trip(date(2027, 1, 1), 99, .business)]
        return MileageReport(december, drives: drives, places: [Place(name: "Home", latitude: 35, longitude: -95)], rates: rates ?? self.rates, filter: filter, now: date(2027, 1, 1))
    }

    func testReportTotalsCsvAndNames() {
        let r = report()
        XCTAssertEqual(r.totalMiles, 35, accuracy: 0.001)
        XCTAssertEqual(r.amounts[.business] ?? 0, 14, accuracy: 0.001)
        XCTAssertEqual(r.amounts[.volunteer] ?? 0, 2.5, accuracy: 0.001)
        XCTAssertNil(r.amounts[.personal])
        XCTAssertEqual(r.totalAmount ?? 0, 16.5, accuracy: 0.001)
        XCTAssertEqual(r.rangeLabel, "Dec 1, 2026 – Dec 31, 2026")
        XCTAssertEqual(r.trips[0].from, "Home")
        let full = Csv.report(r, .full)
        XCTAssertTrue(full.contains("Business,1,20.0,$0.70 / mi,14.00"))
        XCTAssertTrue(full.contains("Volunteer,1,10.0,$0.25 / mi,2.50"))
        XCTAssertTrue(full.contains("Personal,1,5.0,No rate set,\n"))
        let list = Csv.report(r, .tripsOnly).split(separator: "\n")
        XCTAssertEqual(list.first, "Date,Start Time,End Time,From,To,Category,Miles")
        XCTAssertEqual(list.count, 5)
        XCTAssertTrue(list[1].contains("\"2 Office, Tulsa\""))
        XCTAssertEqual(r.fileName("pdf", .full), "LocalMiles-Report-Dec-2026.pdf")
        let acme = report(ReportFilter(categories: [.business], organization: "acme"))
        XCTAssertEqual(acme.trips.count, 1)
        XCTAssertEqual(acme.filterLabel, "Business trips · acme")
    }

    func testMilesOnlyReportHasNoMoney() {
        let r = report(rates: MileageRates())
        XCTAssertFalse(r.showsAmounts)
        XCTAssertNil(r.totalAmount)
        let csv = Csv.report(r, .full)
        XCTAssertTrue(csv.contains("Category,Trips,Miles\nBusiness,1,20.0\n"))
        XCTAssertFalse(csv.contains("$") || csv.contains("Rate") || csv.contains("Amount"))
        let plain = Csv.trips([(trip(date(2026, 12, 1, 8), 20, .business), "")], rates: MileageRates(), calendar: chicago)
        XCTAssertTrue(plain.contains("Business miles,20.00"))
        XCTAssertFalse(plain.contains("amount"))
    }

    func testReportWithARateThatChanged() {
        var changing = MileageRates()
        changing.add(.business, 0.5, from: "2026-12-02")
        let drives = [trip(date(2026, 12, 1, 8), 20, .business), trip(date(2026, 12, 2, 8), 10, .business)]
        let r = MileageReport(december, drives: drives, places: [], rates: changing)
        XCTAssertEqual(r.categories.first?.rateLabel, "Rate by date")
        XCTAssertEqual(r.totalAmount ?? 0, 5, accuracy: 0.001)
        XCTAssertNil(r.trips[0].amount)
    }

    func testPdfHasPages() {
        for rates in [nil, MileageRates(), MileageRates([.business: 1, .personal: 1, .volunteer: 1])] {
            for detail in ReportDetail.allCases {
                XCTAssertTrue(PDFReport(report(rates: rates), detail, accent: .orange).data().starts(with: Data("%PDF".utf8)))
            }
        }
    }

    func testDashboardAndPeriods() {
        let drives = [trip(date(2026, 12, 1, 8), 20, .business), trip(date(2026, 12, 1, 12), 10, .volunteer), trip(date(2026, 11, 5), 15, .business)]
        let d = Dashboard(december, drives: drives, places: [], rates: rates)
        XCTAssertEqual(d.totals.total, 30)
        XCTAssertEqual(d.totals.amounts[.business] ?? 0, 14, accuracy: 0.001)
        XCTAssertNil(d.totals.amounts[.personal])
        XCTAssertEqual(d.deltaPercent ?? 0, 100, accuracy: 0.001)
        XCTAssertEqual(d.bars.count, 31)
        XCTAssertEqual(d.bars[0].total, 30)
        XCTAssertEqual(d.busiestDay, "Tuesday")
        XCTAssertEqual(december.label, "Dec 2026")
        XCTAssertEqual(ReportingPeriod(.quarter, containing: date(2026, 12, 10), calendar: chicago).label, "Q4 2026")
        XCTAssertEqual(december.shifted(1).label, "Jan 2027")
        XCTAssertEqual(ReportingPeriod(.day, containing: date(2026, 12, 10, 9), calendar: chicago).start, date(2026, 12, 10))
    }

    func testTwoPhonesCountSharedTripsOnce() {
        let shared = trip(date(2026, 12, 1, 8), 20, .business)
        let csv = Csv.combined(mine: [shared], theirs: [shared, trip(date(2026, 12, 2, 8), 7, .personal)], period: december, rates: rates)
        XCTAssertEqual(csv.components(separatedBy: "This phone").count, 2)
        XCTAssertEqual(csv.components(separatedBy: "Other phone").count, 2)
        XCTAssertTrue(csv.contains("Business miles,20.00"))
        XCTAssertTrue(csv.contains("Business amount (@ $0.70/mi),14.00"))
    }

    func testOdometerYear() {
        func r(_ t: Int64, _ v: Double) -> OdometerReading { OdometerReading(timestampMillis: t, reading: v) }
        XCTAssertEqual(OdometerYear([r(900, 40_000), r(1_500, 45_000), r(1_900, 52_000)], from: 1_000, to: 2_000).milesDriven, 12_000)
        XCTAssertEqual(OdometerYear([r(1_100, 41_000), r(1_800, 50_000)], from: 1_000, to: 2_000).start, 41_000)
        XCTAssertNil(OdometerYear([], from: 1_000, to: 2_000).milesDriven)
    }

    func testHelpNumbers() {
        XCTAssertEqual(HelpAlert.normalize("(555) 123-4567"), "5551234567")
        XCTAssertEqual(HelpAlert.normalize("+1 555 123 4567"), "+15551234567")
        XCTAssertNil(HelpAlert.normalize("12"))
    }
}
