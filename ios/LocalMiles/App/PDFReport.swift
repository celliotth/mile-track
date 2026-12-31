import UIKit

/// Lays a report out as US Letter pages. Same layout as the Android app's PdfReportRenderer.
final class PDFReport {
    private struct Block {
        enum Kind { case plain, tableHeader, tableRow }
        var height: CGFloat
        var keepWithNext = false
        var kind = Kind.plain
        var draw: (CGFloat) -> Void
    }

    private let report: MileageReport
    private let detail: ReportDetail
    private let accent: UIColor

    private let page = CGRect(x: 0, y: 0, width: 612, height: 792)
    private let margin: CGFloat = 40
    private var right: CGFloat { page.width - margin }
    private var width: CGFloat { page.width - margin * 2 }
    private let firstTop: CGFloat = 136
    private let laterTop: CGFloat = 58
    private let bottom: CGFloat = 740

    private let ink = UIColor(hex: 0x1C1E24)
    private let muted = UIColor(hex: 0x6B7280)
    private let line = UIColor(hex: 0xD9DCE1)
    private let softLine = UIColor(hex: 0xEDEFF2)
    private let stripe = UIColor(hex: 0xF6F7F9)

    init(_ report: MileageReport, _ detail: ReportDetail, accent: UIColor) {
        self.report = report
        self.detail = detail
        self.accent = accent
    }

    func data() -> Data {
        let pages = paginate(blocks())
        let format = UIGraphicsPDFRendererFormat()
        format.documentInfo = [kCGPDFContextTitle as String: title, kCGPDFContextCreator as String: "LocalMiles"]
        return UIGraphicsPDFRenderer(bounds: page, format: format).pdfData { context in
            for (i, blocks) in pages.enumerated() {
                context.beginPage()
                var y = i == 0 ? firstHeader() : runningHeader()
                for block in blocks {
                    block.draw(y)
                    y += block.height
                }
                footer(i, of: pages.count)
            }
        }
    }

    private var title: String { detail == .full ? "Mileage Report" : "Trip Log" }

    private func paginate(_ blocks: [Block]) -> [[Block]] {
        var pages: [[Block]] = []
        var current: [Block] = []
        var room = bottom - firstTop
        var header: Block?
        for (i, b) in blocks.enumerated() {
            // Keep section titles and table headers with the row after them.
            let needed = b.keepWithNext && i + 1 < blocks.count ? b.height + blocks[i + 1].height : b.height
            if needed > room, !current.isEmpty {
                pages.append(current)
                current = []
                room = bottom - laterTop
                if b.kind == .tableRow, let header {
                    current.append(header)
                    room -= header.height
                }
            }
            if b.kind == .tableHeader { header = b }
            current.append(b)
            room -= b.height
        }
        if !current.isEmpty || pages.isEmpty { pages.append(current) }
        return pages
    }

    private func blocks() -> [Block] {
        var out: [Block] = []
        if detail == .full {
            out += [tiles(), space(22), sectionTitle("Miles by category"), categoryTable()]
            if report.totalAmount != nil { out.append(note(MileageRates.reportNote)) }
            out += [space(18), sectionTitle("Trip details")]
        } else {
            out += [note("\(report.trips.count) trips  ·  \(miles(report.totalMiles)) total", size: 11, color: ink), space(10)]
        }
        if report.trips.isEmpty {
            out.append(note("No trips in this period.", size: 11))
        } else {
            out.append(tripHeader())
            out += report.trips.enumerated().map { tripRow($0.element, striped: $0.offset % 2 == 1) }
            out.append(tripTotal())
        }
        if detail == .full { out += [space(28), signature()] }
        return out
    }

    // MARK: Header and footer

    private func firstHeader() -> CGFloat {
        fill(CGRect(x: 0, y: 0, width: page.width, height: 8), accent)
        text("LOCALMILES", margin, 40, 9, accent, bold: true, spacing: 1.1)
        text(title, margin, 68, 24, ink, bold: true)
        text(report.periodLabel, margin, 90, 13, ink)
        text(report.rangeLabel + (report.filterLabel.map { "   ·   \($0)" } ?? ""), margin, 106, 10, muted)
        text(report.generatedLabel, right, 40, 9, muted, alignRight: true)
        rule(120, line, 1)
        return firstTop
    }

    private func runningHeader() -> CGFloat {
        fill(CGRect(x: 0, y: 0, width: page.width, height: 4), accent)
        text("LocalMiles  ·  \(title)  ·  \(report.periodLabel)", margin, 34, 9, muted)
        rule(44, line, 1)
        return laterTop
    }

    private func footer(_ index: Int, of count: Int) {
        let y = page.height - 28
        rule(y - 14, line, 0.8)
        text("Created with LocalMiles", margin, y, 8, muted)
        text("Page \(index + 1) of \(count)", right, y, 8, muted, alignRight: true)
    }

    // MARK: Blocks

    private func space(_ h: CGFloat) -> Block { Block(height: h) { _ in } }

    private func sectionTitle(_ s: String) -> Block {
        Block(height: 26, keepWithNext: true) { [self] top in text(s, margin, top + 14, 13, ink, bold: true) }
    }

    private func note(_ body: String, size: CGFloat = 8.5, color: UIColor? = nil) -> Block {
        let style = NSMutableParagraphStyle()
        style.lineSpacing = size * 0.25
        let s = NSAttributedString(string: body, attributes: [.font: UIFont.systemFont(ofSize: size), .foregroundColor: color ?? muted, .paragraphStyle: style])
        let h = s.boundingRect(with: CGSize(width: width, height: .greatestFiniteMagnitude), options: .usesLineFragmentOrigin, context: nil).height
        return Block(height: h + 8) { [self] top in s.draw(in: CGRect(x: margin, y: top + 2, width: width, height: h + 4)) }
    }

    private func tiles() -> Block {
        var items = [("TOTAL DISTANCE", miles(report.totalMiles)), ("TRIPS", "\(report.trips.count)")]
        for c in MileageRates.categories {
            if let amount = report.amounts[c] { items.append(("\(c.label.uppercased()) AMOUNT", money(amount))) }
        }
        let gap: CGFloat = 10
        let w = (width - gap * CGFloat(items.count - 1)) / CGFloat(items.count)
        return Block(height: 58) { [self] top in
            for (i, item) in items.enumerated() {
                let left = margin + CGFloat(i) * (w + gap)
                (i == 0 ? accent.mixed(with: .white, 0.9) : stripe).setFill()
                UIBezierPath(roundedRect: CGRect(x: left, y: top, width: w, height: 58), cornerRadius: 8).fill()
                text(item.0, left + 10, top + 18, 7, muted, bold: true, spacing: 0.5)
                text(item.1, left + 10, top + 42, items.count > 4 ? 12.5 : 16, i == 0 ? accent.mixed(with: .black, 0.25) : ink, bold: true)
            }
        }
    }

    private func categoryTable() -> Block {
        let cols: [CGFloat] = report.showsAmounts ? [170, 60, 80, 112, 110] : [352, 80, 100]
        let ends = cols.indices.map { margin + cols[...$0].reduce(0, +) - 4 }
        let rowHeight: CGFloat = 22
        return Block(height: rowHeight * CGFloat(report.categories.count + 2) + 4) { [self] top in
            text("CATEGORY", margin + 4, top + 14, 7.5, muted, bold: true, spacing: 0.4)
            for (i, h) in ["TRIPS", "MILES", "RATE", "AMOUNT"].prefix(cols.count - 1).enumerated() {
                text(h, ends[i + 1], top + 14, 7.5, muted, bold: true, spacing: 0.4, alignRight: true)
            }
            var y = top + rowHeight
            rule(y, line, 1)
            for c in report.categories {
                dot(margin + 8, y + 11, 3.5, c.category)
                text(c.category.label, margin + 18, y + 15, 10, ink)
                text("\(c.trips)", ends[1], y + 15, 10, ink, alignRight: true)
                text(miles(c.miles), ends[2], y + 15, 10, ink, alignRight: true)
                if report.showsAmounts {
                    text(c.rateLabel, ends[3], y + 15, 9, muted, alignRight: true)
                    text(c.amount.map(money) ?? "—", ends[4], y + 15, 10, ink, alignRight: true)
                }
                y += rowHeight
                rule(y, softLine, 0.6)
            }
            rule(y, ink, 1)
            text("Total", margin + 18, y + 15, 10, ink, bold: true)
            text("\(report.trips.count)", ends[1], y + 15, 10, ink, bold: true, alignRight: true)
            text(miles(report.totalMiles), ends[2], y + 15, 10, ink, bold: true, alignRight: true)
            if report.showsAmounts { text(report.totalAmount.map(money) ?? "—", ends[4], y + 15, 10, ink, bold: true, alignRight: true) }
        }
    }

    // Full: Date | Time | Route | Category | Miles | Amount. Trips only: Date | Time | From | To | Category | Miles.
    private var amounts: Bool { detail == .full && report.showsAmounts }
    private var cols: [CGFloat] { amounts ? [70, 104, 196, 74, 40, 48] : detail == .full ? [70, 104, 244, 74, 40] : [70, 104, 124, 124, 70, 40] }
    private var heads: [String] {
        detail == .full ? ["DATE", "TIME", "FROM → TO", "CATEGORY", "MILES"] + (amounts ? ["AMOUNT"] : []) : ["DATE", "TIME", "FROM", "TO", "CATEGORY", "MILES"]
    }
    private func left(_ i: Int) -> CGFloat { margin + cols[..<i].reduce(0, +) }

    private func tripHeader() -> Block {
        Block(height: 24, keepWithNext: true, kind: .tableHeader) { [self] top in
            for (i, h) in heads.enumerated() {
                let alignRight = i >= heads.count - (amounts ? 2 : 1)
                text(h, alignRight ? left(i) + cols[i] - 4 : left(i) + 4, top + 15, 7.5, muted, bold: true, spacing: 0.4, alignRight: alignRight)
            }
            rule(top + 23, line, 1)
        }
    }

    private func tripRow(_ t: ReportTrip, striped: Bool) -> Block {
        var extra: [String] = []
        if detail == .full {
            if !t.fromAddress.isEmpty, t.fromAddress != t.from { extra.append("From: \(t.fromAddress)") }
            if !t.toAddress.isEmpty, t.toAddress != t.to { extra.append("To: \(t.toAddress)") }
            let purpose = [t.organization, t.notes].filter { !$0.trimmed.isEmpty }.joined(separator: " · ")
            if !purpose.isEmpty { extra.append("Purpose: \(purpose)") }
        }
        let h = 22 + CGFloat(extra.count) * 11
        // "Thu, Jan 2, 2026" shortened to "Thu Jan 2" to fit its column.
        let day = t.dateLabel.components(separatedBy: ", ").prefix(2).joined(separator: " ")
        return Block(height: h, kind: .tableRow) { [self] top in
            if striped { fill(CGRect(x: margin, y: top, width: width, height: h), stripe) }
            let base = top + 15
            text(day, margin + 4, base, 9.5, ink)
            text("\(t.startTime) – \(t.endTime)", left(1) + 4, base, 8.5, ink, maxWidth: cols[1] - 6)
            let category: Int
            if detail == .full {
                category = 3
                text("\(t.from)  →  \(t.to)", left(2) + 4, base, 9.5, ink, bold: true, maxWidth: cols[2] - 8)
                for (i, l) in extra.enumerated() {
                    text(l, left(2) + 4, base + 12 + CGFloat(i) * 11, 8, muted, maxWidth: cols[2] + cols[3] - 8)
                }
            } else {
                category = 4
                text(t.from, left(2) + 4, base, 9.5, ink, maxWidth: cols[2] - 8)
                text(t.to, left(3) + 4, base, 9.5, ink, maxWidth: cols[3] - 8)
            }
            dot(left(category) + 7, base - 3.5, 3, t.category)
            text(t.category.label, left(category) + 14, base, 9, ink)
            text(String(format: "%.1f", t.miles), left(category + 2) - 4, base, 9.5, ink, alignRight: true)
            if amounts { text(t.amount.map(money) ?? "—", right - 4, base, 9, ink, alignRight: true) }
        }
    }

    private func tripTotal() -> Block {
        Block(height: 26) { [self] top in
            rule(top + 2, ink, 1)
            text("Total  ·  \(report.trips.count) trips", margin + 4, top + 18, 10, ink, bold: true)
            let total = String(format: "%.1f", report.totalMiles)
            text(total, detail == .full ? left(5) - 4 : right - 4, top + 18, 10, ink, bold: true, alignRight: true)
            if amounts { text(report.totalAmount.map(money) ?? "—", right - 4, top + 18, 9.5, ink, bold: true, alignRight: true) }
        }
    }

    private func signature() -> Block {
        Block(height: 52) { [self] top in
            var x = margin
            for (label, w) in [("Prepared by", CGFloat(200)), ("Signature", 200), ("Date", 112)] {
                stroke(CGPoint(x: x, y: top + 30), CGPoint(x: x + w - 16, y: top + 30), ink, 0.8)
                text(label, x, top + 42, 8, muted)
                x += w + 10
            }
        }
    }

    // MARK: Drawing

    /// Draws one line with its baseline at `y`, shortened with "…" to fit `maxWidth`.
    private func text(_ s: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ color: UIColor, bold: Bool = false,
                      spacing: CGFloat = 0, alignRight: Bool = false, maxWidth: CGFloat? = nil) {
        let font = UIFont.systemFont(ofSize: size, weight: bold ? .bold : .regular)
        let style = NSMutableParagraphStyle()
        style.lineBreakMode = .byTruncatingTail
        let a = NSAttributedString(string: s, attributes: [.font: font, .foregroundColor: color, .kern: spacing, .paragraphStyle: style])
        let natural = ceil(a.size().width) + 1
        let w = min(natural, maxWidth ?? natural)
        a.draw(with: CGRect(x: alignRight ? x - w : x, y: y - font.ascender, width: w, height: font.lineHeight + 1),
               options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], context: nil)
    }

    private func fill(_ r: CGRect, _ color: UIColor) {
        color.setFill()
        UIRectFill(r)
    }

    private func stroke(_ a: CGPoint, _ b: CGPoint, _ color: UIColor, _ w: CGFloat) {
        let p = UIBezierPath()
        p.move(to: a)
        p.addLine(to: b)
        p.lineWidth = w
        color.setStroke()
        p.stroke()
    }

    private func rule(_ y: CGFloat, _ color: UIColor, _ w: CGFloat) { stroke(CGPoint(x: margin, y: y), CGPoint(x: right, y: y), color, w) }

    private func dot(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ c: DriveCategory) {
        UIColor(hex: c.hex).setFill()
        UIBezierPath(ovalIn: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)).fill()
    }

    private func miles(_ v: Double) -> String { String(format: "%.1f mi", v) }
    private func money(_ v: Double) -> String { "$" + v.formatted(.number.precision(.fractionLength(2)).locale(Locale(identifier: "en_US"))) }
}
