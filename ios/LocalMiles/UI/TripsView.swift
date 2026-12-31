import SwiftUI

struct TripsView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker
    @Environment(\.accent) private var accent

    @State private var path: [Int64] = []
    @State private var filter: DriveCategory?
    @State private var merging = false
    @State private var picked: [Int64] = []
    @State private var showAdd = false
    @State private var showRules = Demo.argument("-screen") == "rules"
    @State private var showPassenger = false
    @State private var askDelete: Drive?

    private var units: Units { Units(metric: store.settings.useMetric) }

    var body: some View {
        let drives = store.drivesNewestFirst.filter { filter == nil || $0.category == filter }
        NavigationStack(path: $path) {
            VStack(spacing: 0) {
                header(drives)
                List {
                    Group {
                        if !merging { banners }
                        if !store.data.drives.isEmpty { filters }
                        if drives.isEmpty { empty } else {
                            ForEach(drives) { d in
                                TripCard(drive: d, picked: merging ? picked.contains(d.id) : nil) { open(d) }
                                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                                        if !merging { Button("Delete") { askDelete = d }.tint(.red) }
                                    }
                            }
                        }
                    }
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                    .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
            }
            .page()
            .navigationDestination(for: Int64.self) { id in
                if let d = store.drive(id) { TripDetailView(drive: d) }
            }
            .overlay(alignment: .bottom) { undo }
        }
        .sheet(isPresented: $showAdd) { NavigationStack { TripDetailView(drive: nil) } }
        .sheet(isPresented: $showRules) { NavigationStack { RulesView() } }
        .passengerDialog($showPassenger)
        .alert("Delete this trip?", isPresented: Binding(get: { askDelete != nil }, set: { if !$0 { askDelete = nil } }), presenting: askDelete) { d in
            Button("Delete", role: .destructive) { withAnimation { store.delete(d.id) } }
            Button("Cancel", role: .cancel) {}
        } message: { d in
            Text("\(units.text(d.distanceMiles)) on \(d.startDate.formatted(date: .abbreviated, time: .shortened))")
        }
        .onAppear {
            openFromNotification()
            if Demo.argument("-screen") == "trip", let first = store.drivesNewestFirst.first(where: { $0.category == .business }) { path = [first.id] }
        }
        .onChange(of: model.openDrive) { _, _ in openFromNotification() }
    }

    private func openFromNotification() {
        guard let id = model.openDrive else { return }
        model.openDrive = nil
        if store.drive(id) != nil { path = [id] }
    }

    private func open(_ d: Drive) {
        guard merging else {
            path = [d.id]
            return
        }
        if let i = picked.firstIndex(of: d.id) { picked.remove(at: i) } else if picked.count < 2 { picked.append(d.id) }
    }

    private func header(_ drives: [Drive]) -> some View {
        let total = units.text(drives.reduce(0) { $0 + $1.distanceMiles }, decimals: 0)
        let review = filter == nil && store.unclassifiedCount > 0 ? " · \(store.unclassifiedCount) to review" : ""
        return PageHeader(title: merging ? "Pick 2 trips" : "Trips",
                          subtitle: merging ? "Tap two trips to merge them into one" : "\(drives.count) \(drives.count == 1 ? "trip" : "trips") · \(total)\(review)") {
            if merging {
                Button("Cancel") { endMerge() }.frame(minHeight: 44)
                Button("Merge") {
                    let ids = picked.compactMap(store.drive).sorted { $0.startTimeMillis < $1.startTimeMillis }.map(\.id)
                    store.change { $0.mergeAll(ids) }
                    endMerge()
                }
                .buttonStyle(SoftButton(wide: false))
                .disabled(picked.count != 2)
            } else {
                HeaderButton(icon: "figure.seated.seatbelt", label: "Passenger mode", on: store.settings.passenger.isOn(Date().millis)) { showPassenger = true }
                Menu {
                    Button("Rules", systemImage: "wand.and.stars") { showRules = true }
                    Button("Merge two trips", systemImage: "arrow.triangle.merge") { merging = true }.disabled(store.data.drives.count < 2)
                } label: {
                    Image(systemName: "ellipsis").font(.body.weight(.semibold)).frame(width: 44, height: 44).background(Color.card, in: Circle())
                }
                .accessibilityLabel("More")
                HeaderButton(icon: "plus", label: "Add trip") { showAdd = true }
            }
        }
    }

    private func endMerge() {
        merging = false
        picked = []
    }

    @ViewBuilder private var banners: some View {
        if let active = tracker.active { ActiveDriveCard(active: active, showPassenger: $showPassenger) }
        if tracker.active == nil, let span = store.settings.passenger.describe(Date()) {
            Card(highlighted: true) {
                HStack {
                    VStack(alignment: .leading) {
                        Text("Passenger mode is on").font(.headline)
                        Text(span.hasPrefix("until") ? "Trips aren't saved \(span)." : "Trips aren't saved for \(span).").font(.subheadline).foregroundStyle(Color.muted)
                    }
                    Spacer()
                    Button("Turn off") { store.change { $0.data.settings.passenger = .off } }.buttonStyle(SoftButton(wide: false))
                }
            }
        }
        TrackingProblems()
        if filter == nil, let group = store.roadTripSuggestions.first {
            Card(highlighted: true) {
                Text("Looks like one road trip").font(.headline)
                let miles = units.text(group.reduce(0) { $0 + $1.distanceMiles }, decimals: 0)
                Text("\(group.count) trips, \(miles), \(group.count - 1) \(group.count == 2 ? "stop" : "stops") · \(group[0].startDate.formatted(date: .abbreviated, time: .omitted))")
                    .font(.subheadline).foregroundStyle(Color.muted)
                HStack {
                    Button("Merge into one trip") { store.change { $0.mergeAll(group.map(\.id)) } }.buttonStyle(SoftButton())
                    Button("Keep separate") { store.change { $0.dismissSuggestion(group) } }.buttonStyle(SoftButton(tint: .muted))
                }
            }
        }
    }

    private var filters: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Chip(text: "All", on: filter == nil) { filter = nil }
                ForEach([DriveCategory.unclassified, .business, .personal, .volunteer]) { c in
                    Chip(text: c == .unclassified ? "To review" : c.label, on: filter == c, tint: c.color) { filter = filter == c ? nil : c }
                }
            }
            .padding(.horizontal, 1)
        }
    }

    private var empty: some View {
        VStack(spacing: 8) {
            Image(systemName: "road.lanes").font(.system(size: 44)).foregroundStyle(accent.color)
            Text(filter == nil ? "No trips yet" : "Nothing here").font(.title2.bold())
            Text(filter == nil ? "Take a drive and it will show up here by itself. You can also add one by hand with the plus button."
                : filter == .unclassified ? "Every trip is sorted." : "No \(filter!.label) trips yet.")
                .font(.subheadline).foregroundStyle(Color.muted).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 48)
    }

    @ViewBuilder private var undo: some View {
        if let deleted = store.lastDeleted {
            HStack {
                Text("Trip deleted")
                Spacer()
                Button("Undo") { withAnimation { store.undoDelete() } }.bold().frame(minHeight: 44)
            }
            .padding(.horizontal, 18)
            .foregroundStyle(Color.page)
            .background(Color.ink, in: RoundedRectangle(cornerRadius: 16))
            .padding(12)
            .task(id: deleted.drive.id) {
                try? await Task.sleep(nanoseconds: 7_000_000_000)
                if !Task.isCancelled { withAnimation { store.lastDeleted = nil } }
            }
        }
    }
}

struct TripCard: View {
    @EnvironmentObject private var store: Store
    @Environment(\.accent) private var accent
    var drive: Drive
    /// Non-nil while picking trips to merge.
    var picked: Bool?
    var open: () -> Void

    var body: some View {
        Card(highlighted: picked == true) {
            Button(action: open) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(alignment: .firstTextBaseline) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(drive.startDate.formatted(.dateTime.weekday(.abbreviated).month(.abbreviated).day())).font(.headline)
                            Text("\(drive.startDate.formatted(date: .omitted, time: .shortened)) to \(drive.endDate.formatted(date: .omitted, time: .shortened))")
                                .font(.subheadline).foregroundStyle(Color.muted)
                        }
                        Spacer()
                        VStack(alignment: .trailing, spacing: 6) {
                            Text(Units(metric: store.settings.useMetric).text(drive.distanceMiles)).font(.title3.bold().monospacedDigit())
                            if let picked { Text(picked ? "Selected" : "Tap to select").font(.caption).foregroundStyle(accent.color) } else {
                                Pill(text: drive.category == .unclassified ? "To review" : drive.category.label, category: drive.category)
                            }
                        }
                    }
                    HStack(alignment: .top, spacing: 10) {
                        VStack(spacing: 3) {
                            Circle().strokeBorder(accent.color, lineWidth: 2).frame(width: 10, height: 10)
                            Rectangle().fill(Color.hairline).frame(width: 2, height: 14)
                            Circle().fill(accent.color).frame(width: 10, height: 10)
                        }
                        .padding(.top, 5)
                        .accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 8) {
                            Text(store.placeText(drive, start: true)).lineLimit(1).accessibilityLabel("From \(store.placeText(drive, start: true))")
                            Text(store.placeText(drive, start: false)).lineLimit(1).accessibilityLabel("To \(store.placeText(drive, start: false))")
                        }
                        .font(.subheadline)
                    }
                    if !drive.organization.isEmpty || !drive.purposeNotes.isEmpty {
                        Text([drive.organization, drive.purposeNotes].filter { !$0.isEmpty }.joined(separator: " · "))
                            .font(.footnote).foregroundStyle(Color.muted).lineLimit(2)
                    }
                }
                .foregroundStyle(Color.ink)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if drive.category == .unclassified, picked == nil {
                HStack(spacing: 8) {
                    ForEach([DriveCategory.business, .personal, .volunteer]) { c in
                        Button(c.label) { withAnimation { store.setCategory(drive.id, c) } }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(c.textColor)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(c.color.opacity(0.16), in: Capsule())
                            .buttonStyle(.plain)
                    }
                }
            }
        }
    }
}

extension Store {
    /// A saved place's name, else the address, else the coordinates until the address is looked up.
    func placeText(_ d: Drive, start: Bool) -> String {
        let lat = start ? d.startLatitude : d.endLatitude, lon = start ? d.startLongitude : d.endLongitude
        if let name = PlaceNames.name(at: lat, lon, data.places) { return name }
        let address = start ? d.startAddress : d.endAddress
        if !address.isEmpty { return address }
        return lat == 0 && lon == 0 ? "No address" : "Looking up address…"
    }
}

struct ActiveDriveCard: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker
    @Environment(\.accent) private var accent
    var active: Tracker.Active
    @Binding var showPassenger: Bool
    @State private var showHelp = false

    var body: some View {
        let passenger = store.settings.passenger.isOn(Date().millis)
        Card(highlighted: true) {
            HStack(alignment: .firstTextBaseline) {
                Label(passenger ? "Riding as a passenger" : "Drive in progress", systemImage: "car.fill").font(.headline)
                Spacer()
                Text(Units(metric: store.settings.useMetric).text(active.miles)).font(.title2.bold().monospacedDigit())
            }
            TimelineView(.periodic(from: active.start, by: 60)) { context in
                Text("\(max(Int(context.date.timeIntervalSince(active.start) / 60), 0)) min so far" + (passenger ? " · this ride won't be saved" : ""))
                    .font(.subheadline).foregroundStyle(accent.onContainer)
            }
            HStack {
                Button(passenger ? "I'm driving" : "Passenger") {
                    if passenger { store.change { $0.data.settings.passenger = .off } } else { showPassenger = true }
                }
                .buttonStyle(SoftButton())
                Button(passenger ? "End ride" : "End drive") { tracker.endDrive() }.buttonStyle(SoftButton())
            }
            Button { showHelp = true } label: { Label("I need help", systemImage: "exclamationmark.triangle.fill") }
                .buttonStyle(SoftButton(tint: .danger))
        }
        .fullScreenCover(isPresented: $showHelp) { HelpAlertView() }
    }
}

/// What stops drives from recording, each with a button that fixes it.
struct TrackingProblems: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker

    var body: some View {
        if store.disk != nil, let problem {
            Card {
                Label(problem.title, systemImage: "exclamationmark.triangle.fill").font(.headline).foregroundStyle(Color.danger)
                Text(problem.text).font(.subheadline).foregroundStyle(Color.muted)
                Button(problem.button, action: problem.fix).buttonStyle(SoftButton())
            }
        }
    }

    private var problem: (title: String, text: String, button: String, fix: () -> Void)? {
        if !store.settings.trackingEnabled {
            return ("Drive tracking is off", "New trips won't be recorded.", "Turn on", {
                store.change { $0.data.settings.trackingEnabled = true }
                tracker.refresh(reason: "turned on")
            })
        }
        switch tracker.authorization {
        case .authorizedAlways: break
        case .authorizedWhenInUse:
            return ("Trips only record while the app is open", "Set Location to Always so drives are recorded in the background.", "Allow all the time", tracker.askForLocation)
        case .notDetermined:
            return ("Location isn't allowed yet", "LocalMiles needs your location to record drives.", "Allow location", tracker.askForLocation)
        default:
            return ("Location is off", "In Settings, tap Location and choose Always so drives can be recorded.", "Open Settings", Tracker.openSettings)
        }
        if !tracker.preciseLocation {
            return ("Precise Location is off", "Without it, miles can't be measured. In Settings, tap Location and turn on Precise Location.", "Open Settings", Tracker.openSettings)
        }
        if UIApplication.shared.backgroundRefreshStatus == .denied {
            return ("Background App Refresh is off", "iOS won't wake LocalMiles when you start driving. Turn it on in Settings.", "Open Settings", Tracker.openSettings)
        }
        return nil
    }
}

extension View {
    func passengerDialog(_ shown: Binding<Bool>) -> some View { modifier(PassengerDialog(shown: shown)) }
}

private struct PassengerDialog: ViewModifier {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker
    @Binding var shown: Bool

    func body(content: Content) -> some View {
        content.confirmationDialog("Riding as a passenger?", isPresented: $shown, titleVisibility: .visible) {
            if store.settings.passenger.isOn(Date().millis) {
                Button("Turn passenger mode off") { store.change { $0.data.settings.passenger = .off } }
            }
            ForEach(PassengerChoice.at(Date())) { choice in
                Button(choice == .thisRide && tracker.active == nil ? "Just my next ride" : choice.rawValue) {
                    store.change { $0.data.settings.passenger = .start(choice, now: Date()) }
                }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Trips while passenger mode is on aren't saved. Pick how long:")
        }
    }
}
