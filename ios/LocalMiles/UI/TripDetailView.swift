import MapKit
import SwiftUI

/// Shows and edits one trip, or adds one by hand when `drive` is nil.
struct TripDetailView: View {
    @EnvironmentObject private var store: Store
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accent) private var accent

    private let original: Drive?
    @State private var d: Drive
    @State private var start: Date
    @State private var end: Date
    @State private var distance: String = ""
    @State private var route: [RoutePoint] = []
    @State private var savingPlace: Place?
    @State private var showSplit = false
    @State private var askDelete = false

    init(drive: Drive?) {
        original = drive
        let now = Date().millis
        let d = drive ?? Drive(startTimeMillis: now - 30 * 60_000, endTimeMillis: now, startLatitude: 0, startLongitude: 0, endLatitude: 0,
                               endLongitude: 0, startAddress: "", endAddress: "", distanceMiles: 0, category: .business)
        _d = State(initialValue: d)
        _start = State(initialValue: d.startDate)
        _end = State(initialValue: d.endDate)
    }

    private var units: Units { Units(metric: store.settings.useMetric) }
    private var miles: Double? {
        let v = Double(distance.trimmed.replacingOccurrences(of: ",", with: "."))
        return v.map { units.metric ? $0 / 1.609344 : $0 }.flatMap { $0 > 0 && $0 < 10_000 ? $0 : nil }
    }

    var body: some View {
        Form {
            if route.count >= 2 {
                RouteMap(points: route).frame(height: 240).listRowInsets(EdgeInsets())
            }
            Section {
                Picker("Category", selection: $d.category) {
                    ForEach(DriveCategory.displayOrder) { Text($0.label).tag($0) }
                }
                LabeledContent(units.metric ? "Kilometers" : "Miles") {
                    TextField("0.0", text: $distance).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                }
                DatePicker("Start", selection: $start)
                DatePicker("End", selection: $end, in: start...)
            }
            Section("From") { endpoint(start: true) }
            Section("To") { endpoint(start: false) }
            Section {
                TextField("Purpose or notes", text: $d.purposeNotes, axis: .vertical)
                TextField("Organization or client", text: $d.organization)
                let known = store.organizations.filter { $0 != d.organization }
                if !known.isEmpty {
                    Menu("Use a recent one") { ForEach(known, id: \.self) { o in Button(o) { d.organization = o } } }
                }
            } header: { Text("Details") } footer: {
                Text("For taxes, the IRS wants the date, miles, places and purpose of each trip, and the charity's name for volunteer driving.")
            }
            if original != nil {
                Section {
                    if TripSplit.canSplit(route) { Button("Split into two trips") { showSplit = true } }
                    if original?.isManual == false { Button("I was a passenger, remove it") { askDelete = true } }
                    Button("Delete trip", role: .destructive) { askDelete = true }
                }
            }
        }
        .formPage(original == nil ? "Add trip" : "Trip")
        .toolbar {
            if original == nil { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            ToolbarItem(placement: .confirmationAction) { Button("Save", action: save).bold().disabled(miles == nil) }
        }
        .onAppear {
            guard distance.isEmpty else { return }
            if let original {
                distance = String(format: "%.1f", units.value(original.distanceMiles))
                route = store.route(original.id)
            }
        }
        .sheet(item: $savingPlace) { p in NavigationStack { PlaceEditor(place: p) } }
        .sheet(isPresented: $showSplit) {
            if let original { NavigationStack { SplitView(drive: original, points: route) { dismiss() } }.presentationDetents([.large]) }
        }
        .alert("Delete this trip?", isPresented: $askDelete) {
            Button("Delete", role: .destructive) {
                if let original { store.delete(original.id) }
                dismiss()
            }
            Button("Cancel", role: .cancel) {}
        }
    }

    @ViewBuilder private func endpoint(start: Bool) -> some View {
        let lat = start ? d.startLatitude : d.endLatitude, lon = start ? d.startLongitude : d.endLongitude
        let name = PlaceNames.name(at: lat, lon, store.data.places)
        if let name { Label(name, systemImage: "mappin.circle.fill").foregroundStyle(accent.color) }
        TextField("Address", text: start ? $d.startAddress : $d.endAddress, axis: .vertical)
        if name == nil, lat != 0 || lon != 0 {
            Button("Save as a place") {
                let address = start ? d.startAddress : d.endAddress
                savingPlace = Place(name: "", formattedAddress: address, latitude: lat, longitude: lon)
            }
        }
        if original?.isManual != false, !store.data.places.isEmpty {
            Menu("Choose a saved place") {
                ForEach(store.data.places.sorted { $0.name < $1.name }) { p in
                    Button(p.name) {
                        if start {
                            (d.startLatitude, d.startLongitude, d.startAddress) = (p.latitude, p.longitude, p.formattedAddress)
                        } else {
                            (d.endLatitude, d.endLongitude, d.endAddress) = (p.latitude, p.longitude, p.formattedAddress)
                        }
                        if d.organization.isEmpty { d.organization = p.organization }
                    }
                }
            }
        }
    }

    private func save() {
        guard let miles else { return }
        var new = d
        if let original {
            // Only what was changed here: an address may have arrived while this was open.
            new = store.drive(original.id) ?? original
            if d.startAddress != original.startAddress { new.startAddress = d.startAddress }
            if d.endAddress != original.endAddress { new.endAddress = d.endAddress }
            (new.startLatitude, new.startLongitude, new.endLatitude, new.endLongitude) = (d.startLatitude, d.startLongitude, d.endLatitude, d.endLongitude)
            new.purposeNotes = d.purposeNotes
            // The shown miles are rounded, so keep the exact ones unless they were edited.
            if String(format: "%.1f", units.value(original.distanceMiles)) != distance.trimmed { new.distanceMiles = miles }
        } else {
            new.distanceMiles = miles
        }
        new.organization = d.organization.trimmed
        if start != original?.startDate { new.startTimeMillis = start.millis }
        if end != original?.endDate { new.endTimeMillis = max(end, start).millis }
        let id = store.change { $0.upsertManual(new) }
        if d.category != original?.category { store.setCategory(id, d.category) }
        dismiss()
    }
}

struct RouteMap: View {
    @Environment(\.accent) private var accent
    var points: [RoutePoint]
    var marked: Int?

    var body: some View {
        let line = points.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) }
        Map(interactionModes: [.pan, .zoom]) {
            MapPolyline(coordinates: line).stroke(accent.color, style: StrokeStyle(lineWidth: 5, lineCap: .round, lineJoin: .round))
            if let first = line.first { Marker("Start", systemImage: "circle", coordinate: first).tint(.green) }
            if let last = line.last { Marker("End", systemImage: "flag.checkered", coordinate: last).tint(accent.color) }
            if let marked { Marker("Split", systemImage: "scissors", coordinate: line[marked]).tint(.red) }
        }
    }
}

struct SplitView: View {
    @EnvironmentObject private var store: Store
    @Environment(\.dismiss) private var dismiss
    var drive: Drive
    var points: [RoutePoint]
    var done: () -> Void
    @State private var index = 1.0

    var body: some View {
        let i = Int(index)
        let miles = TripSplit.miles(points, at: i, total: drive.distanceMiles)
        let units = Units(metric: store.settings.useMetric)
        VStack(alignment: .leading, spacing: 16) {
            Text("Use this when one trip was really two. Slide to where the first trip ended. It starts at your longest stop.").font(.subheadline).foregroundStyle(Color.muted)
            RouteMap(points: points, marked: i).clipShape(RoundedRectangle(cornerRadius: 18))
            Text("Split at \(Date(millis: points[i].timestampMillis).formatted(date: .omitted, time: .shortened))").font(.headline)
            // A slider needs a real range, and three points leave only one place to split.
            if points.count > 3 { Slider(value: $index, in: 1...Double(points.count - 2), step: 1).accessibilityLabel("Where to split") }
            LabeledContent("First trip", value: units.text(miles.first))
            LabeledContent("Second trip", value: units.text(miles.second))
            Button("Split trip") {
                _ = store.change { $0.split(drive.id, at: i) }
                Task { await store.fillAddresses() }
                dismiss()
                done()
            }
            .buttonStyle(MainButton())
        }
        .padding(20)
        .formPage("Split trip")
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        .onAppear { index = Double(TripSplit.suggestedIndex(points)) }
    }
}
