import Charts
import SwiftUI

struct SummaryView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var pro: ProStore
    @Environment(\.accent) private var accent
    var review: () -> Void
    @State private var period = ReportingPeriod(.month, containing: Date())
    @State private var showExport = Demo.argument("-screen") == "export"
    @State private var showRates = ["rates", "addrate"].contains(Demo.argument("-screen"))

    private var units: Units { Units(metric: store.settings.useMetric) }

    var body: some View {
        let data = Dashboard(period, drives: store.data.drives, places: store.data.places, rates: store.settings.mileageRates)
        VStack(spacing: 0) {
            PageHeader(title: "Summary", subtitle: "Your mileage at a glance")
            ScrollView {
                VStack(spacing: 14) {
                    picker
                    if data.totals.driveCount == 0 {
                        Card {
                            Text("No drives in \(period.label)").font(.headline)
                            Text("Trips you take will show up here with charts and totals.").font(.subheadline).foregroundStyle(Color.muted)
                        }
                    } else {
                        total(data)
                        chart(data)
                        categories(data)
                        tiles(data)
                        destinations(data)
                    }
                    Button { showExport = true } label: { Label("Export report", systemImage: "square.and.arrow.up") }.buttonStyle(MainButton())
                }
                .padding(16)
            }
        }
        .page()
        .sheet(isPresented: $showExport) { NavigationStack { ExportView(period: period) } }
        .sheet(isPresented: $showRates) {
            NavigationStack {
                RatesView().toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { showRates = false } } }
            }
        }
    }

    private var picker: some View {
        VStack(spacing: 10) {
            Picker("Period", selection: Binding(get: { period.kind }, set: { period = ReportingPeriod($0, containing: min(period.end.addingTimeInterval(-1), max(period.start, Date()))) })) {
                ForEach(PeriodKind.allCases) { Text($0.rawValue).tag($0) }
            }
            .pickerStyle(.segmented)
            HStack {
                HeaderButton(icon: "chevron.left", label: "Previous") { period = period.shifted(-1) }
                Spacer()
                Text(period.label).font(.headline)
                Spacer()
                HeaderButton(icon: "chevron.right", label: "Next") { period = period.shifted(1) }.disabled(period.end > Date()).opacity(period.end > Date() ? 0.35 : 1)
            }
        }
    }

    private func total(_ data: Dashboard) -> some View {
        Card(highlighted: true, padding: 20) {
            Label2("Total distance")
            HStack(alignment: .firstTextBaseline) {
                Text(units.text(data.totals.total)).font(.system(.largeTitle, design: .rounded).bold()).minimumScaleFactor(0.6).lineLimit(1)
                Spacer()
                if let delta = data.deltaPercent {
                    Text("\(delta >= 0 ? "▲" : "▼") \(Int(abs(delta).rounded()))% vs last").font(.subheadline.weight(.semibold))
                }
            }
            let trips = data.totals.driveCount
            Text("\(trips) \(trips == 1 ? "trip" : "trips")").font(.subheadline)
            ForEach(MileageRates.categories.filter { data.totals.amounts[$0] != nil }) { c in
                HStack {
                    Text("\(c.label) amount")
                    Spacer()
                    Text(Formats.money(data.totals.amounts[c] ?? 0)).monospacedDigit()
                }
                .font(.subheadline)
            }
            if store.settings.mileageRates.isEmpty {
                Button("Add your own rates to see dollar amounts") { showRates = true }.font(.subheadline.weight(.semibold)).frame(minHeight: 44)
            }
        }
        .foregroundStyle(accent.onContainer)
    }

    private func chart(_ data: Dashboard) -> some View {
        let perWhat = [PeriodKind.day: "by hour", .week: "per day", .month: "per day", .quarter: "per month", .year: "per month"][period.kind]!
        // Keep the axis readable: about six labels however many bars there are.
        let every = max(data.bars.count / 6, 1)
        return Card {
            Text("\(units.metric ? "Kilometers" : "Miles") \(perWhat)").font(.headline)
            Chart {
                ForEach(data.bars) { bar in
                    ForEach(DriveCategory.displayOrder) { c in
                        if let miles = bar.miles[c], miles > 0 {
                            BarMark(x: .value("When", bar.id), y: .value("Distance", units.value(miles)), width: .fixed(min(28, 210 / CGFloat(data.bars.count)))).foregroundStyle(c.color)
                        }
                    }
                }
            }
            .chartXScale(domain: -0.5...(Double(data.bars.count) - 0.5))
            .chartXAxis {
                AxisMarks(values: data.bars.map(\.id).filter { data.bars.count <= 12 || $0 % every == 0 }) { value in
                    AxisValueLabel { if let i = value.as(Int.self), data.bars.indices.contains(i) { Text(data.bars[i].label) } }
                }
            }
            .frame(height: 180)
            .accessibilityLabel("\(units.name) \(perWhat)")
        }
    }

    private func categories(_ data: Dashboard) -> some View {
        Card {
            Text("Where the miles went").font(.headline)
            ForEach(DriveCategory.displayOrder.filter { data.totals[$0] > 0 }) { c in
                let share = data.totals[c] / data.totals.total
                VStack(alignment: .leading, spacing: 5) {
                    HStack {
                        Text(c.label).font(.subheadline.weight(.semibold))
                        Spacer()
                        Text(units.text(data.totals[c])).font(.subheadline.monospacedDigit())
                    }
                    GeometryReader { g in
                        Capsule().fill(Color.field)
                        Capsule().fill(c.color).frame(width: max(g.size.width * share, 6))
                    }
                    .frame(height: 8)
                    .accessibilityHidden(true)
                    Text("\(Int((share * 100).rounded()))% · \(note(c, data))").font(.caption).foregroundStyle(Color.muted)
                }
            }
        }
    }

    private func note(_ c: DriveCategory, _ data: Dashboard) -> String {
        if c == .unclassified { return "Needs a category" }
        return data.totals.amounts[c].map { "\(Formats.money($0)) at your rate" } ?? "No rate set"
    }

    private func tiles(_ data: Dashboard) -> some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 14), GridItem(.flexible())], spacing: 14) {
            tile("car.fill", "Trips", "\(data.totals.driveCount)", data.busiestDay.map { "Busiest: \($0)" } ?? "this period")
            tile("point.topleft.down.to.point.bottomright.curvepath.fill", "Average trip", data.average.map { units.text($0) } ?? "None", "per trip")
            tile("trophy.fill", "Longest", data.longest.map { units.text($0) } ?? "None", "single trip")
            Button(action: review) {
                tile("tray.fill", "To review", "\(store.unclassifiedCount)", store.unclassifiedCount > 0 ? "Tap to sort" : "All caught up")
            }
            .buttonStyle(.plain)
        }
    }

    private func tile(_ icon: String, _ title: String, _ value: String, _ note: String) -> some View {
        Card {
            Label(title, systemImage: icon).font(.subheadline).foregroundStyle(Color.muted).lineLimit(1).minimumScaleFactor(0.8)
            Text(value).font(.title2.bold()).lineLimit(1).minimumScaleFactor(0.7).foregroundStyle(Color.ink)
            Text(note).font(.caption).foregroundStyle(Color.muted).lineLimit(1)
        }
    }

    private func destinations(_ data: Dashboard) -> some View {
        Card {
            Text("Top destinations").font(.headline)
            ForEach(Array(data.topDestinations.enumerated()), id: \.offset) { i, d in
                HStack {
                    Text("\(i + 1)").font(.subheadline.bold()).foregroundStyle(accent.color).frame(width: 22)
                    Text(d.name).font(.subheadline).lineLimit(1)
                    Spacer()
                    Text(units.text(d.miles)).font(.subheadline.monospacedDigit()).foregroundStyle(Color.muted)
                }
            }
        }
    }
}

struct ExportView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var pro: ProStore
    @Environment(\.dismiss) private var dismiss
    var period: ReportingPeriod
    @State private var pdf = true
    @State private var detail = ReportDetail.full
    @State private var filter = ReportFilter()
    @State private var share: ShareFile?

    var body: some View {
        Form {
            if pro.isPro {
                Section {
                    Picker("File type", selection: $pdf) {
                        Text("PDF").tag(true)
                        Text("Spreadsheet (CSV)").tag(false)
                    }
                    .pickerStyle(.segmented)
                    Picker("What to include", selection: $detail) { ForEach(ReportDetail.allCases) { Text($0.rawValue).tag($0) } }
                } header: { Text(period.label) } footer: { Text(detail.about) }
                if detail == .full {
                    Section {
                        Picker("Miles or amounts", selection: store.binding(\.amountsOnReports)) {
                            Text("Total miles only").tag(false)
                            Text("Miles with your rate").tag(true)
                        }
                        .pickerStyle(.inline)
                        .labelsHidden()
                    } header: { Text("Miles or amounts") } footer: {
                        Text(!store.settings.amountsOnReports ? "No rates or dollar amounts."
                            : store.settings.mileageRates.isEmpty ? "Add your rates in Settings first, or only miles will show." : "Adds your rate and the dollar amount.")
                    }
                }
                Section {
                    ForEach(DriveCategory.displayOrder) { c in
                        Toggle(c.label, isOn: Binding(get: { filter.categories.contains(c) }, set: { on in
                            if on { filter.categories.insert(c) } else if filter.categories.count > 1 { filter.categories.remove(c) }
                        }))
                    }
                    if !store.organizations.isEmpty {
                        Picker("Organization or client", selection: $filter.organization) {
                            Text("All").tag(String?.none)
                            ForEach(store.organizations, id: \.self) { Text($0).tag(String?.some($0)) }
                        }
                    }
                } header: { Text("Trips to include") } footer: { Text("Sending it to an employer? Pick Business only.") }
                Section { Button("Share, save or print", action: export) }
            } else {
                Section { ProCard() }
                Section { Text("Full reports turn any month or year into a PDF or spreadsheet you can send or print. You can always share a plain list of your last 30 days from Settings, Backup and reports.").font(.subheadline) }
            }
        }
        .formPage("Export report")
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        .sheet(item: $share) { ShareSheet(file: $0) }
    }

    private func export() {
        let report = MileageReport(period, drives: store.data.drives, places: store.data.places, rates: store.reportRates, filter: filter)
        let bytes = pdf ? PDFReport(report, detail, accent: store.settings.accentColor.print).data() : Data(Csv.report(report, detail).utf8)
        share = ShareFile(name: report.fileName(pdf ? "pdf" : "csv", detail), bytes: bytes)
    }
}

/// A file waiting in the temporary folder for the share sheet.
struct ShareFile: Identifiable {
    var url: URL
    var id: String { url.path }

    init?(name: String, bytes: Data) {
        url = FileManager.default.temporaryDirectory.appendingPathComponent(name)
        do { try bytes.write(to: url, options: [.atomic, .completeFileProtection]) } catch { return nil }
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    var file: ShareFile
    func makeUIViewController(context: Context) -> UIActivityViewController {
        let sheet = UIActivityViewController(activityItems: [file.url], applicationActivities: nil)
        let url = file.url
        sheet.completionWithItemsHandler = { _, _, _, _ in try? FileManager.default.removeItem(at: url) }
        return sheet
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
