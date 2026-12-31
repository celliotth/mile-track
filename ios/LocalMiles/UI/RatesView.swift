import SwiftUI

/// Rates are kept per mile and shown in the unit the user picked.
struct RateUnit {
    var metric: Bool
    var name: String { metric ? "kilometer" : "mile" }
    func label(_ perMile: Double) -> String { "\(MileageRates.format(metric ? perMile / MileageRates.kmPerMile : perMile)) a \(name)" }
    func perMile(_ typed: String) -> Double? {
        guard let v = Double(typed.trimmed.replacingOccurrences(of: ",", with: ".")) else { return nil }
        let rate = metric ? v * MileageRates.kmPerMile : v
        return MileageRates.isValid(rate) ? rate : nil
    }
}

/// The user's own rate for each category. The app never fills one in or says what it should be.
struct RatesView: View {
    @EnvironmentObject private var store: Store
    @State private var adding: DriveCategory? = Demo.argument("-screen") == "addrate" ? .business : nil

    private var unit: RateUnit { RateUnit(metric: store.settings.useMetric) }

    static func summary(_ rates: MileageRates) -> String {
        switch rates.used.count {
        case 0: return "Add your rates"
        case 1: return "\(rates.used[0].label) rate set"
        default: return "\(rates.used.count) rates set"
        }
    }

    var body: some View {
        Form {
            Section { Text(MileageRates.advice).font(.subheadline) }
            ForEach(MileageRates.categories) { c in
                let rates = store.settings.mileageRates[c]
                Section {
                    ForEach(Array(rates.enumerated()), id: \.element) { i, rate in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(unit.label(rate.perMile))
                                Text(dates(rate, next: i + 1 < rates.count ? rates[i + 1] : nil)).font(.caption).foregroundStyle(Color.muted)
                            }
                            Spacer()
                            Button { store.change { $0.data.settings.mileageRates.remove(c, rate) } } label: { Image(systemName: "trash").frame(width: 44, height: 44) }
                                .buttonStyle(.borderless)
                                .accessibilityLabel("Delete \(unit.label(rate.perMile))")
                        }
                    }
                    Button(rates.isEmpty ? "Add \(c.label.lowercased()) rate" : "Change \(c.label.lowercased()) rate") { adding = c }
                } header: { Text(c.label) } footer: {
                    if rates.isEmpty { Text("Not set, so \(c.label.lowercased()) trips show no dollar amount.") }
                }
            }
        }
        .formPage("Your mileage rates")
        .toolbar(.visible, for: .navigationBar)
        .sheet(item: $adding) { c in NavigationStack { AddRateView(category: c) } }
    }

    private func dates(_ rate: MileageRate, next: MileageRate?) -> String {
        func text(_ date: Date?) -> String { date?.formatted(date: .abbreviated, time: .omitted) ?? "" }
        let from = rate.from.map { text(MileageRate.date($0)) }
        let until = next?.from.map { text(MileageRate.date($0).flatMap { Calendar.current.date(byAdding: .day, value: -1, to: $0) }) }
        switch (from, until) {
        case let (from?, until?): return from == until ? from : "\(from) to \(until)"
        case let (from?, nil): return "Trips from \(from) on"
        case let (nil, until?): return "Trips through \(until)"
        case (nil, nil): return "All trips"
        }
    }
}

struct AddRateView: View {
    @EnvironmentObject private var store: Store
    @Environment(\.dismiss) private var dismiss
    var category: DriveCategory
    @State private var typed = ""
    /// Nil until picked: a first rate covers every trip, a later one starts today.
    @State private var pickedAll: Bool?
    @State private var from = Date()

    var body: some View {
        let unit = RateUnit(metric: store.settings.useMetric)
        let hasRates = !store.settings.mileageRates[category].isEmpty
        let allTrips = pickedAll ?? !hasRates
        let perMile = unit.perMile(typed)
        Form {
            Section {
                LabeledContent("Dollars per \(unit.name)") {
                    TextField("0.00", text: $typed).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                }
            } footer: { Text(MileageRates.advice) }
            Section {
                Picker("Use for", selection: Binding(get: { allTrips }, set: { pickedAll = $0 })) {
                    Text("All trips").tag(true)
                    Text("From a date on").tag(false)
                }
                .pickerStyle(.segmented)
                if !allTrips { DatePicker("Starts", selection: $from, displayedComponents: .date) }
            } footer: {
                Text(allTrips ? (hasRates ? "Replaces the \(category.label.lowercased()) rates you have now." : "Every \(category.label.lowercased()) trip uses this rate.")
                    : (hasRates ? "Older trips keep their rate." : "Older trips show no amount."))
            }
        }
        .formPage("\(category.label) rate")
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            ToolbarItem(placement: .confirmationAction) {
                Button("Save") {
                    guard let perMile else { return }
                    store.change { $0.data.settings.mileageRates.add(category, perMile, from: allTrips ? nil : MileageRate.day(from)) }
                    dismiss()
                }
                .bold()
                .disabled(perMile == nil)
            }
        }
    }
}
