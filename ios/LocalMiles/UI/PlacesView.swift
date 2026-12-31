import MapKit
import SwiftUI

struct PlacesView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker
    @Environment(\.accent) private var accent
    @State private var camera = MapCameraPosition.automatic
    @State private var query = ""
    @State private var results: [Place] = []
    @State private var searchFailed = false
    @State private var editing: Place?
    @State private var deleting: Place?

    var body: some View {
        let places = store.data.places.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        VStack(spacing: 0) {
            PageHeader(title: "Places", subtitle: "Name the spots you drive to") {
                HeaderButton(icon: "plus", label: "Add place") { editing = blank }
            }
            ScrollView {
                VStack(spacing: 14) {
                    search
                    Map(position: $camera) {
                        ForEach(places) { p in
                            Marker(p.name, coordinate: p.coordinate).tint(accent.color)
                            MapCircle(center: p.coordinate, radius: p.radiusMeters).foregroundStyle(accent.color.opacity(0.18))
                        }
                        if tracker.canUseLocation { UserAnnotation() }
                    }
                    .frame(height: 260)
                    .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                    if places.isEmpty {
                        Card {
                            Text("No saved places yet").font(.headline)
                            Text("Search above, or tap the plus button to add home, the office, or a client. Trips then show the name instead of an address.")
                                .font(.subheadline).foregroundStyle(Color.muted)
                        }
                    }
                    ForEach(places) { row($0) }
                }
                .padding(16)
            }
            .scrollDismissesKeyboard(.immediately)
        }
        .page()
        .sheet(item: $editing) { p in NavigationStack { PlaceEditor(place: p) } }
        .alert("Delete \(deleting?.name ?? "")?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), presenting: deleting) { p in
            Button("Delete", role: .destructive) { store.change { $0.deletePlace(p.id) } }
            Button("Cancel", role: .cancel) {}
        } message: { _ in
            Text("Trips already recorded stay as they are. Rules for this place are removed.")
        }
    }

    /// A new place starts where the user is, else near their last trip.
    private var blank: Place {
        if let here = tracker.lastLocation?.coordinate { return Place(name: "", latitude: here.latitude, longitude: here.longitude) }
        if let last = store.drivesNewestFirst.first(where: { $0.endLatitude != 0 }) {
            return Place(name: "", formattedAddress: last.endAddress, latitude: last.endLatitude, longitude: last.endLongitude)
        }
        return Place(name: "", latitude: 39.5, longitude: -98.35)
    }

    private var search: some View {
        VStack(spacing: 8) {
            HStack {
                Image(systemName: "magnifyingglass").foregroundStyle(Color.muted)
                TextField("Search an address or business", text: $query).submitLabel(.search).onSubmit { Task { await find() } }.autocorrectionDisabled()
                if !query.isEmpty {
                    Button {
                        query = ""
                        results = []
                        searchFailed = false
                    } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color.muted) }
                    .accessibilityLabel("Clear")
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            .background(Color.card, in: Capsule())
            .overlay(Capsule().strokeBorder(Color.hairline))
            if searchFailed { Text("Nothing found. Check the spelling or your connection.").font(.subheadline).foregroundStyle(Color.muted) }
            ForEach(Array(results.enumerated()), id: \.offset) { _, p in
                Button {
                    editing = p
                    query = ""
                    results = []
                } label: {
                    Card(padding: 12) {
                        Text(p.name).font(.subheadline.weight(.semibold)).foregroundStyle(Color.ink)
                        Text(p.formattedAddress).font(.caption).foregroundStyle(Color.muted)
                    }
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func find() async {
        guard !query.trimmed.isEmpty else { return }
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = query
        if let near = tracker.lastLocation?.coordinate {
            request.region = MKCoordinateRegion(center: near, latitudinalMeters: 80_000, longitudinalMeters: 80_000)
        }
        let items = (try? await MKLocalSearch(request: request).start())?.mapItems ?? []
        results = items.prefix(6).map {
            Place(name: $0.name ?? "", formattedAddress: Store.address($0.placemark), latitude: $0.placemark.coordinate.latitude, longitude: $0.placemark.coordinate.longitude)
        }
        searchFailed = results.isEmpty
    }

    private func row(_ p: Place) -> some View {
        Card {
            HStack {
                Button { withAnimation { camera = .camera(MapCamera(centerCoordinate: p.coordinate, distance: 2500)) } } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(p.name.isEmpty ? "Unnamed place" : p.name).font(.headline).foregroundStyle(Color.ink)
                        if !p.formattedAddress.isEmpty { Text(p.formattedAddress).font(.subheadline).foregroundStyle(Color.muted) }
                        if !p.organization.isEmpty { Text(p.organization).font(.caption).foregroundStyle(accent.color) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Menu {
                    Button("Edit", systemImage: "pencil") { editing = p }
                    Button("Directions", systemImage: "arrow.triangle.turn.up.right.diamond") {
                        let item = MKMapItem(placemark: MKPlacemark(coordinate: p.coordinate))
                        item.name = p.name
                        item.openInMaps(launchOptions: [MKLaunchOptionsDirectionsModeKey: MKLaunchOptionsDirectionsModeDriving])
                    }
                    Button("Delete", systemImage: "trash", role: .destructive) { deleting = p }
                } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44) }
                .accessibilityLabel("Actions for \(p.name)")
            }
        }
    }
}

extension Place {
    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: latitude, longitude: longitude) }
}

/// Adds or edits a place. The place is wherever the map is centered.
struct PlaceEditor: View {
    @EnvironmentObject private var store: Store
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accent) private var accent
    @State private var p: Place
    @State private var camera: MapCameraPosition
    private let started: CLLocationCoordinate2D

    init(place: Place) {
        _p = State(initialValue: place)
        started = place.coordinate
        let unknown = place.latitude == 39.5 && place.longitude == -98.35
        _camera = State(initialValue: .camera(MapCamera(centerCoordinate: place.coordinate, distance: unknown ? 5_000_000 : max(place.radiusMeters * 8, 1200))))
    }

    var body: some View {
        Form {
            Section {
                ZStack {
                    Map(position: $camera) {
                        MapCircle(center: p.coordinate, radius: p.radiusMeters).foregroundStyle(accent.color.opacity(0.2)).stroke(accent.color, lineWidth: 2)
                    }
                    .onMapCameraChange(frequency: .onEnd) { context in
                        // Ignore the map settling on the starting spot; only a real drag moves the place.
                        if Geo.meters(context.region.center.latitude, context.region.center.longitude, p.latitude, p.longitude) > 10 {
                            p.latitude = context.region.center.latitude
                            p.longitude = context.region.center.longitude
                        }
                    }
                    Image(systemName: "mappin").font(.system(size: 34)).foregroundStyle(accent.color).offset(y: -17).allowsHitTesting(false)
                }
                .frame(height: 260)
                .listRowInsets(EdgeInsets())
            } footer: { Text("Move the map so the pin sits on the right spot.") }
            Section {
                TextField("Name, such as Office", text: $p.name)
                TextField("Address", text: $p.formattedAddress, axis: .vertical)
                TextField("Organization or client (optional)", text: $p.organization)
            }
            Section {
                VStack(alignment: .leading) {
                    Text("Size: \(Int(p.radiusMeters * 3.28084 / 50) * 50) ft around the pin")
                    Slider(value: $p.radiusMeters, in: 50...1000, step: 25).accessibilityLabel("Size")
                }
            } footer: { Text("Trips that start or stop inside the circle use this place's name. Make it bigger for large parking lots.") }
        }
        .formPage(p.id == 0 ? "Add place" : "Edit place")
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            ToolbarItem(placement: .confirmationAction) { Button("Save", action: save).bold().disabled(p.name.trimmed.isEmpty) }
        }
    }

    private func save() {
        p.name = p.name.trimmed
        p.organization = p.organization.trimmed
        let id = store.change { $0.savePlace(p) }
        let moved = Geo.meters(started.latitude, started.longitude, p.latitude, p.longitude) > 30
        if p.formattedAddress.isEmpty || moved {
            let place = p
            Task {
                let marks = try? await CLGeocoder().reverseGeocodeLocation(CLLocation(latitude: place.latitude, longitude: place.longitude))
                guard let found = marks?.first else { return }
                store.change { ledger in
                    guard let i = ledger.data.places.firstIndex(where: { $0.id == id }), ledger.data.places[i].formattedAddress == place.formattedAddress else { return }
                    ledger.data.places[i].formattedAddress = Store.address(found)
                }
            }
        }
        dismiss()
    }
}
