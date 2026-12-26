import SwiftUI
import UniformTypeIdentifiers

struct SettingsView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker
    @EnvironmentObject private var pro: ProStore
    @EnvironmentObject private var backups: BackupFolder
    @Environment(\.accent) private var accent
    @State private var open: Set<String> = Demo.isOn ? ["Driving"] : []
    @State private var picking: Picking?
    @State private var showPicker = false
    @State private var restoring: BackupFile?
    @State private var share: ShareFile?
    @State private var message: String?
    @State private var rate = ""

    private enum Picking { case folder, restore, otherPhone }
    private var s: UserSettings { store.settings }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                PageHeader(title: "Settings", subtitle: "Changes save by themselves")
                ScrollView {
                    VStack(spacing: 12) {
                        TrackingProblems()
                        if !pro.isPro { Card { ProCard() } }
                        driving
                        mileage
                        help
                        look
                        backup
                        about
                    }
                    .padding(16)
                }
                .scrollDismissesKeyboard(.immediately)
            }
            .page()
        }
        .fileImporter(isPresented: $showPicker, allowedContentTypes: picking == .folder ? [.folder] : [.json, .data], onCompletion: picked)
        .confirmationDialog("Restore backup", isPresented: Binding(get: { restoring != nil }, set: { if !$0 { restoring = nil } }), titleVisibility: .visible, presenting: restoring) { file in
            Button("Merge: add what's missing") { finishRestore(file, replace: false) }
            Button("Replace everything on this iPhone", role: .destructive) { finishRestore(file, replace: true) }
            Button("Cancel", role: .cancel) {}
        } message: { file in
            Text("This backup has \(file.drives.count) trips. Merge keeps what you have and adds the backup's trips. Replace erases this iPhone's trips first.")
        }
        .sheet(item: $share) { ShareSheet(file: $0) }
        .alert("LocalMiles", isPresented: Binding(get: { message != nil || backups.message != nil }, set: { if !$0 { message = nil; backups.message = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(message ?? backups.message ?? "") }
    }

    // MARK: Groups

    private func group<C: View>(_ title: String, _ icon: String, _ summary: String, @ViewBuilder _ content: () -> C) -> some View {
        let isOpen = open.contains(title)
        return Card {
            Button {
                withAnimation(.snappy) { if isOpen { open.remove(title) } else { open.insert(title) } }
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: icon).foregroundStyle(accent.color).frame(width: 36, height: 36).background(accent.color.opacity(0.16), in: Circle())
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title).font(.headline)
                        Text(summary).font(.caption).foregroundStyle(Color.muted).lineLimit(1)
                    }
                    Spacer()
                    Image(systemName: "chevron.down").rotationEffect(.degrees(isOpen ? 180 : 0)).foregroundStyle(Color.muted)
                }
                .foregroundStyle(Color.ink)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(isOpen ? "Open" : "Closed")
            if isOpen { VStack(alignment: .leading, spacing: 16) { content() }.padding(.top, 6) }
        }
    }

    private func toggle(_ title: String, _ note: String, _ value: Binding<Bool>) -> some View {
        Toggle(isOn: value) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                Text(note).font(.caption).foregroundStyle(Color.muted)
            }
        }
    }

    private var driving: some View {
        group("Driving", "car.fill", s.trackingEnabled ? "Tracking on, ends after \(StopTimeout.label(s.stopTimeoutMinutes)) stopped" : "Tracking off") {
            toggle("Track drives in the background", "Records drives while the app is closed", Binding(get: { s.trackingEnabled }, set: { on in
                store.change { $0.data.settings.trackingEnabled = on }
                tracker.refresh(reason: "setting changed")
            }))
            VStack(alignment: .leading, spacing: 4) {
                Text("End a trip after \(StopTimeout.label(s.stopTimeoutMinutes)) stopped")
                Slider(value: Binding(get: { s.stopTimeoutMinutes }, set: { v in
                    store.change { $0.data.settings.stopTimeoutMinutes = StopTimeout.clean(v) }
                    tracker.updateStopTime()
                }), in: StopTimeout.minMinutes...StopTimeout.maxMinutes, step: 0.5)
                .accessibilityLabel("Minutes stopped before a trip ends")
            }
            LabeledContent("Ignore stops shorter than") {
                Picker("Ignore stops shorter than", selection: store.binding(\.joinStopsMinutes)) {
                    Text("Off").tag(0)
                    ForEach([5, 10, 15, 20, 30], id: \.self) { Text("\($0) min").tag($0) }
                    if ![0, 5, 10, 15, 20, 30].contains(s.joinStopsMinutes) { Text("\(s.joinStopsMinutes) min").tag(s.joinStopsMinutes) }
                }
                .labelsHidden()
            }
            toggle("Keep road trips together", "Gas, food and snack stops up to 45 minutes", store.binding(\.joinRoadTrips))
        }
    }

    private var mileage: some View {
        group("Mileage and work", "briefcase.fill", s.useIrsRates ? "IRS rate, \(s.useMetric ? "kilometers" : "miles")" : String(format: "$%.3f per mile", s.mileageRate)) {
            let now = Date()
            toggle("Use the IRS rate", String(format: "Each business trip uses the IRS rate in effect that day. Now: $%.3f a mile since %@", IrsRates.businessRate(on: now),
                                              IrsRates.effectiveFrom(now).formatted(date: .abbreviated, time: .omitted)), store.binding(\.useIrsRates))
            if !s.useIrsRates {
                LabeledContent("Your rate per mile") {
                    TextField("0.67", text: $rate).keyboardType(.decimalPad).multilineTextAlignment(.trailing).textFieldStyle(.roundedBorder).frame(width: 90)
                        .onAppear { rate = String(format: "%.3f", s.mileageRate) }
                        .onChange(of: rate) { _, text in
                            if let v = Double(text.replacingOccurrences(of: ",", with: ".")), v >= 0, v < 100 { store.change { $0.data.settings.mileageRate = v } }
                        }
                }
            }
            toggle("Use kilometers", "Off shows miles", store.binding(\.useMetric))
            if pro.isPro {
                toggle("Work hours count as Business", "Weekday trips your rules haven't sorted", store.binding(\.workHoursEnabled))
                if s.workHoursEnabled {
                    DatePicker("From", selection: time(\.workHoursStart), displayedComponents: .hourAndMinute)
                    DatePicker("To", selection: time(\.workHoursEnd), displayedComponents: .hourAndMinute)
                }
            }
            NavigationLink { RulesView() } label: { row("Rules", "wand.and.stars") }
            toggle("Weekly reminder", "Sunday evening, if trips need sorting", store.binding(\.weeklyReminderEnabled))
            NavigationLink { OdometerView() } label: { row("Odometer readings", "gauge.with.dots.needle.50percent") }
        }
    }

    private func time(_ key: WritableKeyPath<UserSettings, ClockTime>) -> Binding<Date> {
        Binding(get: { Calendar.current.startOfDay(for: Date()).addingTimeInterval(Double(s[keyPath: key].minutes) * 60) }, set: { date in
            let c = Calendar.current.dateComponents([.hour, .minute], from: date)
            store.change { $0.data.settings[keyPath: key] = ClockTime(c.hour ?? 0, c.minute ?? 0) }
        })
    }

    private var help: some View {
        let n = s.helpContacts.count
        return group("I need help", "exclamationmark.triangle.fill", n == 0 ? "No contacts yet" : "\(n) \(n == 1 ? "contact" : "contacts")") { HelpSettings() }
    }

    private var look: some View {
        group("Look and colors", "paintpalette.fill", "\(s.themeMode.label), \(s.accentColor.label.lowercased())") {
            Picker("Appearance", selection: store.binding(\.themeMode)) { ForEach(ThemeMode.allCases) { Text($0.label).tag($0) } }.pickerStyle(.segmented)
            Wrap(spacing: 10) {
                ForEach(AccentChoice.allCases) { a in
                    Button { store.change { $0.data.settings.accentColor = a } } label: {
                        Circle().fill(a.color).frame(width: 44, height: 44)
                            .overlay { if a == s.accentColor { Image(systemName: "checkmark").bold().foregroundStyle(a.onColor) } }
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(a.label)
                    .accessibilityAddTraits(a == s.accentColor ? .isSelected : [])
                }
            }
        }
    }

    private var backup: some View {
        let last = s.lastBackupMillis == 0 ? "Never backed up" : "Last backup \(Date(millis: s.lastBackupMillis).formatted(date: .abbreviated, time: .shortened))"
        return group("Backup and reports", "externaldrive.fill", last) {
            Text(backups.name.map { "Backups go to \($0). \(last)." } ?? "Pick a folder in iCloud Drive, Google Drive or on this iPhone. Your trips are saved there so you can bring them back on a new phone.")
                .font(.subheadline).foregroundStyle(Color.muted)
            if backups.name != nil {
                Button("Back up now") { Task { await backups.backUp() } }.buttonStyle(SoftButton()).disabled(backups.busy)
                toggle("Back up every day", "When you open or leave the app", store.binding(\.autoBackup))
            }
            Button(backups.name == nil ? "Choose backup folder" : "Change folder") { pick(.folder) }.buttonStyle(SoftButton())
            Button("Restore a backup") { pick(.restore) }.buttonStyle(SoftButton())
            NavigationLink { SafetyCopiesView() } label: { row("Bring back missing trips", "clock.arrow.circlepath") }
            Divider()
            Button("Share last 30 days (CSV)", action: shareMonth).buttonStyle(SoftButton())
            if pro.isPro {
                Button("Combine this year with another phone") { pick(.otherPhone) }.buttonStyle(SoftButton())
                Text("Pick a backup from the other phone, iPhone or Android. You get one spreadsheet with both phones' trips. Nothing is imported.").font(.caption).foregroundStyle(Color.muted)
            }
        }
    }

    private var about: some View {
        group("Help and about", "questionmark.circle.fill", "Version \(Store.version)") {
            Link(destination: supportLink) { row("Email support", "envelope.fill") }
            Link(destination: URL(string: "https://crcdigital.me/localmiles/privacy/")!) { row("Privacy policy", "hand.raised.fill") }
            NavigationLink { LogView() } label: { row("Trip detection log", "list.bullet.rectangle") }
            ProCard()
            Text("Tip: leave LocalMiles in the app switcher. Swiping it closed can stop iOS from waking it when you drive.").font(.caption).foregroundStyle(Color.muted)
            Text("LocalMiles \(Store.version) (\(Store.build)) by CRC Digital Cooperative LLC").font(.caption).foregroundStyle(Color.muted)
        }
    }

    /// Opens Mail with the version and permission details filled in; no trips or places.
    private var supportLink: URL {
        var c = URLComponents()
        c.scheme = "mailto"
        c.path = "crcdigitalcoop@gmail.com"
        let access = tracker.authorization == .authorizedAlways ? "Always" : tracker.canUseLocation ? "While using" : "Off"
        c.queryItems = [URLQueryItem(name: "subject", value: "LocalMiles for iPhone"), URLQueryItem(name: "body", value: """


        ---
        LocalMiles \(Store.version) (\(Store.build)), iOS \(UIDevice.current.systemVersion)
        Location: \(access), precise: \(tracker.preciseLocation ? "on" : "off")
        """)]
        return c.url!
    }

    private func row(_ title: String, _ icon: String) -> some View {
        HStack {
            Label(title, systemImage: icon)
            Spacer()
            Image(systemName: "chevron.right").font(.footnote).foregroundStyle(Color.muted)
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }

    // MARK: Files

    private func pick(_ what: Picking) {
        picking = what
        showPicker = true
    }

    private func picked(_ result: Result<URL, Error>) {
        guard case .success(let url) = result, let picking else { return }
        if picking == .folder {
            Task { await backups.choose(url) }
            return
        }
        do {
            let file = try BackupFolder.read(url)
            if picking == .restore { restoring = file } else {
                let period = ReportingPeriod(.year, containing: Date())
                let csv = Csv.combined(mine: store.data.drives, theirs: file.drives, period: period, rates: store.rates)
                share = ShareFile(name: "LocalMiles-Both-phones-\(period.label).csv", bytes: Data(csv.utf8))
            }
        } catch {
            message = error.localizedDescription
        }
    }

    private func finishRestore(_ file: BackupFile, replace: Bool) {
        let n = store.restore(file, replace: replace)
        tracker.refresh(reason: "backup restored")
        message = n == 0 ? "Every trip in that backup was already here." : "Restored \(n) \(n == 1 ? "trip" : "trips")."
    }

    private func shareMonth() {
        let from = Calendar.current.date(byAdding: .day, value: -30, to: Date())!
        let rows = store.data.drives.filter { $0.startDate >= from }.map { (drive: $0, phone: "") }
        share = ShareFile(name: "LocalMiles-last-30-days.csv", bytes: Data(Csv.trips(rows, rates: store.rates).utf8))
    }
}

struct OdometerView: View {
    @EnvironmentObject private var store: Store
    @State private var reading = ""
    @State private var note = ""

    var body: some View {
        let year = ReportingPeriod(.year, containing: Date())
        let odometer = OdometerYear(store.data.odometer, from: year.start.millis, to: year.end.millis)
        Form {
            Section {
                TextField("Miles on the odometer", text: $reading).keyboardType(.decimalPad)
                TextField("Note (optional)", text: $note)
                Button("Save reading") {
                    guard let value else { return }
                    store.change { $0.addOdometer(value, at: Date(), note: note) }
                    reading = ""
                    note = ""
                }
                .disabled(value == nil)
            } footer: { Text("Write one down at the start and end of each year. The IRS asks for total miles driven, not only business miles.") }
            if let driven = odometer.milesDriven { Section(year.label) { LabeledContent("Miles driven", value: driven.formatted(.number.precision(.fractionLength(0)))) } }
            Section("Readings") {
                ForEach(store.data.odometer.sorted { $0.timestampMillis > $1.timestampMillis }) { r in
                    VStack(alignment: .leading) {
                        Text("\(r.reading.formatted(.number.precision(.fractionLength(0)))) mi")
                        Text([Date(millis: r.timestampMillis).formatted(date: .abbreviated, time: .omitted), r.note].filter { !$0.isEmpty }.joined(separator: " · "))
                            .font(.caption).foregroundStyle(Color.muted)
                    }
                    .swipeActions { Button("Delete", role: .destructive) { store.change { $0.data.odometer.removeAll { $0.id == r.id } } } }
                }
            }
        }
        .formPage("Odometer")
        .toolbar(.visible, for: .navigationBar)
    }

    private var value: Double? { Double(reading.replacingOccurrences(of: ",", with: "")).flatMap { $0 > 0 && $0 < 10_000_000 ? $0 : nil } }
}

struct SafetyCopiesView: View {
    @EnvironmentObject private var store: Store
    @State private var copies: [Disk.Copy] = []
    @State private var message: String?

    var body: some View {
        Form {
            Section {
                if copies.isEmpty { Text("No copies yet. One is made each day you use the app.").foregroundStyle(Color.muted) }
                ForEach(copies) { c in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(c.id)
                            Text("\(c.data.drives.count) trips").font(.caption).foregroundStyle(Color.muted)
                        }
                        Spacer()
                        Button("Restore") {
                            let n = store.restore(c)
                            message = n == 0 ? "Nothing was missing." : "Brought back \(n) \(n == 1 ? "trip" : "trips")."
                        }
                    }
                }
            } footer: { Text("LocalMiles keeps a copy of your trips on this iPhone for each of the last seven days. Restoring adds missing trips and keeps the ones you have.") }
        }
        .formPage("Missing trips")
        .toolbar(.visible, for: .navigationBar)
        .onAppear { copies = store.disk?.copies() ?? [] }
        .alert("Missing trips", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) { Button("OK", role: .cancel) {} } message: { Text(message ?? "") }
    }
}

struct LogView: View {
    @EnvironmentObject private var log: DetectionLog

    var body: some View {
        ScrollView {
            Text(log.lines.isEmpty ? "Nothing yet. This fills in as LocalMiles looks for drives." : log.lines.reversed().joined(separator: "\n"))
                .font(.caption.monospaced())
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
                .textSelection(.enabled)
        }
        .formPage("Trip detection log")
        .toolbar(.visible, for: .navigationBar)
        .toolbar { ShareLink(item: log.text) }
    }
}
