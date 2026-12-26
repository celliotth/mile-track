import SwiftUI

struct RulesView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var pro: ProStore
    @Environment(\.dismiss) private var dismiss
    @State private var adding = false
    @State private var message: String?

    var body: some View {
        let active = store.data.rules.filter { !$0.suggested }, suggested = store.data.rules.filter(\.suggested)
        Form {
            if !pro.isPro {
                Section { ProCard() } footer: { Text("You can set rules up now. They start working once Pro is unlocked.") }
            }
            if let message { Section { Label(message, systemImage: "checkmark.circle.fill") } }
            Section {
                if active.isEmpty {
                    Text(store.data.places.isEmpty ? "No rules yet. Rules work from saved places, so add one on the Places tab first." : "No rules yet. Tap Add rule to make one.")
                        .foregroundStyle(Color.muted)
                }
                ForEach(active) { r in
                    Toggle(isOn: Binding(get: { r.enabled }, set: { on in store.change { $0.setRuleEnabled(r.id, on) } })) { text(r) }
                        .swipeActions { Button("Delete", role: .destructive) { store.change { $0.deleteRule(r.id) } } }
                }
                Button("Add rule") { adding = true }.disabled(store.data.places.isEmpty)
            } header: { Text("Active rules") } footer: {
                Text("A rule sorts new trips that start or end at one of your places. For example, trips that end at the office are Business.")
            }
            if !suggested.isEmpty {
                Section("Suggested rules") {
                    ForEach(suggested) { r in
                        VStack(alignment: .leading, spacing: 10) {
                            text(r)
                            HStack {
                                Button("Turn on") { store.change { $0.setRuleEnabled(r.id, true) } }.buttonStyle(SoftButton())
                                Button("Dismiss") { store.change { $0.setRuleEnabled(r.id, false) } }.buttonStyle(SoftButton(tint: .muted))
                            }
                        }
                    }
                }
            }
        }
        .formPage("Rules")
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        .sheet(isPresented: $adding) { NavigationStack { AddRuleView { message = $0 } } }
    }

    private func text(_ r: Rule) -> some View {
        let name = store.data.places.first { $0.id == r.placeId }?.name ?? "a deleted place"
        let when = r.anchor == .start ? "Trips that start at \(name)" : r.anchor == .end ? "Trips that end at \(name)" : "Trips to or from \(name)"
        return VStack(alignment: .leading, spacing: 5) {
            Text(when)
            Pill(text: r.category.label, category: r.category)
        }
    }
}

private struct AddRuleView: View {
    @EnvironmentObject private var store: Store
    @Environment(\.dismiss) private var dismiss
    var done: (String) -> Void
    @State private var anchor = RuleAnchor.either
    @State private var placeId: Int64 = 0
    @State private var category = DriveCategory.business
    @State private var past = true

    var body: some View {
        Form {
            Section {
                Picker("When a trip", selection: $anchor) {
                    Text("Starts or ends at").tag(RuleAnchor.either)
                    Text("Starts at").tag(RuleAnchor.start)
                    Text("Ends at").tag(RuleAnchor.end)
                }
                Picker("This place", selection: $placeId) { ForEach(store.data.places) { Text($0.name).tag($0.id) } }
                Picker("Mark it as", selection: $category) { ForEach([DriveCategory.business, .personal, .volunteer]) { Text($0.label).tag($0) } }
            }
            Section { Toggle("Also sort my past trips that match and still need a category", isOn: $past) }
        }
        .formPage("Add rule")
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            ToolbarItem(placement: .confirmationAction) {
                Button("Save") {
                    let n = store.change { $0.addRule(placeId: placeId, anchor: anchor, category: category, applyToPastTrips: past) }
                    done(n == 0 ? "Rule added." : "Rule added. Sorted \(n) past \(n == 1 ? "trip" : "trips").")
                    dismiss()
                }
                .bold()
            }
        }
        .onAppear { if placeId == 0 { placeId = store.data.places.first?.id ?? 0 } }
    }
}

/// What Pro adds, with the price from the App Store.
struct ProCard: View {
    @EnvironmentObject private var pro: ProStore
    @Environment(\.accent) private var accent

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("LocalMiles Pro", systemImage: "star.fill").font(.headline).foregroundStyle(accent.color)
            if pro.isPro {
                Text("Pro is unlocked on this iPhone. Thank you!").font(.subheadline)
            } else {
                Text("Pay once, keep it. Pro adds rules that sort trips for you, work hours, rule suggestions, and full PDF and spreadsheet reports.").font(.subheadline)
                Button(pro.price.isEmpty ? "Unlock Pro" : "Unlock Pro for \(pro.price)") { Task { await pro.buy() } }.buttonStyle(MainButton()).disabled(pro.busy)
                Button("Restore purchase") { Task { await pro.restore() } }.buttonStyle(SoftButton()).disabled(pro.busy)
            }
        }
        .padding(.vertical, 6)
        .task { await pro.loadProduct() }
        .alert("LocalMiles Pro", isPresented: Binding(get: { pro.message != nil }, set: { if !$0 { pro.message = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(pro.message ?? "") }
    }
}
