import SwiftUI
import UIKit

extension UIColor {
    convenience init(hex: UInt32) {
        self.init(red: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
    }

    func mixed(with other: UIColor, _ t: CGFloat) -> UIColor {
        var a: (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0), b = a
        getRed(&a.0, green: &a.1, blue: &a.2, alpha: &a.3)
        other.getRed(&b.0, green: &b.1, blue: &b.2, alpha: &b.3)
        return UIColor(red: a.0 + (b.0 - a.0) * t, green: a.1 + (b.1 - a.1) * t, blue: a.2 + (b.2 - a.2) * t, alpha: 1)
    }
}

extension Color {
    init(light: UInt32, dark: UInt32) {
        self.init(uiColor: UIColor { $0.userInterfaceStyle == .dark ? UIColor(hex: dark) : UIColor(hex: light) })
    }

    static let page = Color(light: 0xF3F4F8, dark: 0x0E0F12)
    static let card = Color(light: 0xFFFFFF, dark: 0x17181C)
    static let field = Color(light: 0xF0F1F5, dark: 0x22242A)
    static let ink = Color(light: 0x16181D, dark: 0xF1F1F4)
    static let muted = Color(light: 0x5E6470, dark: 0xA5A9B4)
    static let hairline = Color(light: 0xE6E8EE, dark: 0x2C2F36)
    static let danger = Color(light: 0xD93025, dark: 0xFF6B5E)
}

extension DriveCategory {
    var hex: UInt32 {
        switch self {
        case .business: return 0x2FB36B
        case .personal: return 0x9B5CF6
        case .volunteer: return 0x1EA7E0
        case .unclassified: return 0x9AA0A6
        }
    }

    var color: Color { Color(uiColor: UIColor(hex: hex)) }

    /// Dark enough to read as text on a light tint of the same color, and light enough on dark.
    var textColor: Color {
        let base = UIColor(hex: hex)
        return Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? base.mixed(with: .white, 0.45) : base.mixed(with: .black, 0.45) })
    }

    var icon: String {
        switch self {
        case .business: return "briefcase.fill"
        case .personal: return "house.fill"
        case .volunteer: return "heart.fill"
        case .unclassified: return "questionmark"
        }
    }
}

extension AccentChoice {
    /// light, light container, text on it, dark, text on dark, dark container, text on it, glow
    private var hexes: [UInt32] {
        switch self {
        case .orange: return [0xE85D04, 0xFFE3CF, 0x5A2300, 0xFF7A1A, 0x2B1000, 0x4A2410, 0xFFD9BF, 0xFFB020]
        case .blue: return [0x1E63D6, 0xDCE7FF, 0x0A2A66, 0x6EA4FF, 0x00214F, 0x16305C, 0xD6E3FF, 0x5AA0FF]
        case .green: return [0x1E8A4C, 0xD5F2E0, 0x07361C, 0x5FD49A, 0x00391C, 0x173D28, 0xC9F2D9, 0x7EDB9F]
        case .teal: return [0x00838F, 0xCFF1F4, 0x00363B, 0x4DD0DC, 0x00363B, 0x143B40, 0xC6F2F6, 0x5ED6E0]
        case .purple: return [0x6D3FD1, 0xE7DEFF, 0x26105E, 0xB59CFF, 0x2A1366, 0x30245A, 0xE7DEFF, 0xB39BFF]
        case .pink: return [0xC2185B, 0xFFD9E4, 0x4F0021, 0xFF7FAA, 0x4F0021, 0x4A1A2C, 0xFFD9E4, 0xFF8FB4]
        case .red: return [0xC62828, 0xFFDAD6, 0x5C0A0A, 0xFF7A70, 0x5C0A0A, 0x4A1A18, 0xFFDAD6, 0xFF8A80]
        case .graphite: return [0x455066, 0xE1E5EE, 0x1A2130, 0xAEB8CC, 0x1A2130, 0x2B3240, 0xE1E5EE, 0x9AA6BD]
        }
    }

    var color: Color { Color(light: hexes[0], dark: hexes[3]) }
    var onColor: Color { Color(light: 0xFFFFFF, dark: hexes[4]) }
    var container: Color { Color(light: hexes[1], dark: hexes[5]) }
    var onContainer: Color { Color(light: hexes[2], dark: hexes[6]) }
    var glow: Color { Color(light: hexes[7], dark: hexes[0]) }
    /// For printed reports, which are always on white.
    var print: UIColor { UIColor(hex: hexes[0]) }
}

private struct AccentKey: EnvironmentKey { static let defaultValue = AccentChoice.orange }

extension EnvironmentValues {
    var accent: AccentChoice {
        get { self[AccentKey.self] }
        set { self[AccentKey.self] = newValue }
    }
}

// MARK: Building blocks

/// Rounded panel used for every card in the app.
struct Card<Content: View>: View {
    @Environment(\.accent) private var accent
    var highlighted = false
    var padding: CGFloat = 16
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .background(highlighted ? accent.container : Color.card, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(highlighted ? accent.color : Color.hairline, lineWidth: highlighted ? 2 : 1))
    }
}

/// Big bold title over a warm glow, with buttons on the right.
struct PageHeader<Actions: View>: View {
    @Environment(\.accent) private var accent
    @Environment(\.colorScheme) private var scheme
    var title: String
    var subtitle: String?
    @ViewBuilder var actions: Actions

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 6) {
                Text(title).font(.title.bold()).foregroundStyle(Color.ink).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 8)
                actions
            }
            .frame(minHeight: 44)
            if let subtitle { Text(subtitle).font(.subheadline).foregroundStyle(Color.muted) }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 10)
        .background(alignment: .bottom) {
            LinearGradient(colors: [accent.glow.opacity(scheme == .dark ? 0.26 : 0.18), accent.color.opacity(0.05), .page], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea(edges: .top)
        }
    }
}

extension PageHeader where Actions == EmptyView {
    init(title: String, subtitle: String? = nil) { self.init(title: title, subtitle: subtitle) { EmptyView() } }
}

struct Pill: View {
    var text: String
    var category: DriveCategory
    var body: some View {
        Text(text)
            .font(.caption.weight(.semibold))
            .foregroundStyle(category.textColor)
            .padding(.horizontal, 10)
            .padding(.vertical, 4)
            .background(category.color.opacity(0.16), in: Capsule())
            .lineLimit(1)
    }
}

struct Label2: View {
    var text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text.uppercased()).font(.caption.weight(.semibold)).kerning(0.8).foregroundStyle(Color.muted)
    }
}

/// The app's main button.
struct MainButton: ButtonStyle {
    @Environment(\.accent) private var accent
    @Environment(\.isEnabled) private var enabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .foregroundStyle(accent.onColor)
            .frame(maxWidth: .infinity, minHeight: 50)
            .padding(.horizontal, 16)
            .background(accent.color, in: Capsule())
            .opacity(enabled ? (configuration.isPressed ? 0.8 : 1) : 0.4)
    }
}

struct SoftButton: ButtonStyle {
    @Environment(\.accent) private var accent
    @Environment(\.isEnabled) private var enabled
    var tint: Color?
    var wide = true
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(tint ?? accent.color)
            .frame(maxWidth: wide ? .infinity : nil, minHeight: 44)
            .padding(.horizontal, 14)
            .background((tint ?? accent.color).opacity(0.13), in: Capsule())
            .opacity(enabled ? (configuration.isPressed ? 0.7 : 1) : 0.4)
    }
}

/// A round button for a screen's top corner.
struct HeaderButton: View {
    @Environment(\.accent) private var accent
    var icon: String
    var label: String
    var on = false
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.body.weight(.semibold))
                .foregroundStyle(on ? accent.onColor : accent.color)
                .frame(width: 44, height: 44)
                .background(on ? accent.color : Color.card, in: Circle())
        }
        .accessibilityLabel(label)
    }
}

/// Chips that wrap onto more lines when they don't fit.
struct Wrap: Layout {
    var spacing: CGFloat = 8

    private func rows(_ width: CGFloat, _ subviews: Subviews) -> [[(Int, CGSize)]] {
        var rows: [[(Int, CGSize)]] = [[]]
        var used: CGFloat = 0
        for (i, v) in subviews.enumerated() {
            let size = v.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if used > 0, used + spacing + size.width > width {
                rows.append([])
                used = 0
            }
            used += (used > 0 ? spacing : 0) + size.width
            rows[rows.count - 1].append((i, size))
        }
        return rows
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let all = rows(width, subviews)
        let height = all.reduce(0) { $0 + ($1.map(\.1.height).max() ?? 0) } + spacing * CGFloat(max(all.count - 1, 0))
        let natural = all.map { $0.reduce(0) { $0 + $1.1.width } + spacing * CGFloat(max($0.count - 1, 0)) }.max() ?? 0
        return CGSize(width: width.isFinite ? width : natural, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in rows(bounds.width, subviews) {
            var x = bounds.minX
            let height = row.map(\.1.height).max() ?? 0
            for (i, size) in row {
                subviews[i].place(at: CGPoint(x: x, y: y + (height - size.height) / 2), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += height + spacing
        }
    }
}

struct Chip: View {
    @Environment(\.accent) private var accent
    var text: String
    var on: Bool
    var tint: Color?
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(text)
                .font(.subheadline.weight(on ? .semibold : .regular))
                .foregroundStyle(on ? accent.onContainer : Color.ink)
                .padding(.horizontal, 14)
                .frame(minHeight: 40)
                .background(on ? (tint?.opacity(0.25) ?? accent.container) : Color.card, in: Capsule())
                .overlay(Capsule().strokeBorder(on ? (tint ?? accent.color) : Color.hairline))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

extension View {
    /// The page color behind a scrolling screen, and room above the tab bar.
    func page() -> some View {
        background(Color.page.ignoresSafeArea()).toolbar(.hidden, for: .navigationBar)
    }

    /// A pushed or sheet form in the app's colors.
    func formPage(_ title: String) -> some View {
        scrollContentBackground(.hidden)
            .background(Color.page.ignoresSafeArea())
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
    }
}
