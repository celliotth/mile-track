import SwiftUI

enum AppTab: String, CaseIterable {
    case trips = "Trips", summary = "Summary", places = "Places", settings = "Settings"

    var icon: String {
        switch self {
        case .trips: return "road.lanes"
        case .summary: return "chart.bar.fill"
        case .places: return "mappin.and.ellipse"
        case .settings: return "gearshape.fill"
        }
    }
}

struct RootView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var store: Store
    @State private var tab = AppTab(rawValue: Demo.argument("-tab") ?? "") ?? .trips

    var body: some View {
        Group {
            if !store.isLoaded {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.page)
            } else if !store.settings.onboarded || Demo.argument("-screen") == "welcome" {
                WelcomeView()
            } else {
                main
            }
        }
        .tint(store.settings.accentColor.color)
        .environment(\.accent, store.settings.accentColor)
        .preferredColorScheme(scheme)
        .alert("Couldn't save", isPresented: $store.saveFailed) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("This iPhone may be out of storage. Free some space so your trips keep saving.")
        }
    }

    private var scheme: ColorScheme? {
        if Demo.isOn { return Demo.argument("-look") == "dark" ? .dark : .light }
        switch store.settings.themeMode {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }

    private var main: some View {
        ZStack {
            switch tab {
            case .trips: TripsView()
            case .summary: SummaryView { tab = .trips }
            case .places: PlacesView()
            case .settings: SettingsView()
            }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { CarTabBar(tab: $tab) }
        .ignoresSafeArea(.keyboard, edges: .bottom)
        .onChange(of: model.openDrive) { _, id in if id != nil { tab = .trips } }
    }
}

/// Floating bar. The selected tab gets the front of a car whose headlights shine on its icon.
struct CarTabBar: View {
    @Environment(\.accent) private var accent
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Binding var tab: AppTab

    var body: some View {
        HStack(spacing: 0) {
            ForEach(AppTab.allCases, id: \.self) { item in
                let on = item == tab
                Button {
                    withAnimation(reduceMotion ? nil : .easeOut(duration: 0.24)) { tab = item }
                } label: {
                    VStack(spacing: 2) {
                        Spacer(minLength: 0)
                        Image(systemName: item.icon).font(.system(size: 20, weight: .semibold)).frame(height: 24)
                        Text(item.rawValue).font(.system(size: 12, weight: on ? .bold : .medium)).lineLimit(1)
                    }
                    .foregroundStyle(on ? accent.color : Color(light: 0x6F727A, dark: 0x9BA0A9))
                    .padding(.bottom, 9)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background { CarFront(accent: accent).opacity(on ? 1 : 0).offset(y: on ? 0 : -8) }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .frame(height: 76)
        .padding(.horizontal, 18)
        .background(Color(light: 0xFFFFFF, dark: 0x1C1F24), in: Capsule())
        .clipShape(Capsule())
        .overlay(Capsule().strokeBorder(Color.hairline.opacity(0.8)))
        .shadow(color: .black.opacity(0.14), radius: 8, y: 3)
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 4)
        .background(LinearGradient(colors: [.page.opacity(0), .page], startPoint: .top, endPoint: .center).ignoresSafeArea())
    }
}

/// Drawn on the same 208-wide grid as the Android app's tab bar.
struct CarFront: View {
    @Environment(\.colorScheme) private var scheme
    var accent: AccentChoice

    var body: some View {
        Canvas { g, size in
            let car = min(size.width * 0.62, 60)
            let u = car / 208, left = (size.width - car) / 2
            func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: left + x * u, y: y * u) }
            func r(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect { CGRect(origin: p(x, y), size: CGSize(width: w * u, height: h * u)) }
            func poly(_ points: [CGPoint]) -> Path {
                Path { path in
                    path.addLines(points)
                    path.closeSubpath()
                }
            }
            func round(_ rect: CGRect, _ radius: CGFloat) -> Path { Path(roundedRect: rect, cornerRadius: radius * u) }

            let body = GraphicsContext.Shading.color(accent.color)
            let beamColor = scheme == .dark ? Color(white: 0.85) : Color(red: 1, green: 0.70, blue: 0.48)
            let beam = GraphicsContext.Shading.linearGradient(Gradient(colors: [beamColor.opacity(0.55), beamColor.opacity(0)]),
                                                             startPoint: p(0, 60), endPoint: CGPoint(x: 0, y: size.height))
            let end = size.height / u
            g.fill(poly([p(22, 60), p(60, 60), p(84, end), p(-6, end)]), with: beam)
            g.fill(poly([p(148, 60), p(186, 60), p(214, end), p(124, end)]), with: beam)
            let tyre = GraphicsContext.Shading.color(Color(uiColor: UIColor(hex: 0x26282C)))
            g.fill(round(r(8, 56, 28, 24), 5), with: tyre)
            g.fill(round(r(172, 56, 28, 24), 5), with: tyre)
            g.fill(poly([p(14, 0), p(194, 0), p(200, 26), p(8, 26)]), with: body)
            g.fill(poly([p(32, 0), p(176, 0), p(164, 11), p(44, 11)]), with: .color(.white.opacity(0.35)))
            g.fill(round(r(0, 22, 208, 46), 14), with: body)
            g.fill(round(r(4, 56, 200, 10), 5), with: .color(.white.opacity(0.35)))
            g.fill(poly([p(72, 30), p(136, 30), p(130, 50), p(78, 50)]), with: .color(Color(uiColor: UIColor(hex: 0x2B2B2E))))
            for y in [37.0, 43.0] {
                g.stroke(Path { $0.move(to: p(83, y)); $0.addLine(to: p(125, y)) }, with: body, lineWidth: 2.5 * u)
            }
            for x in [40.0, 168.0] {
                let glow = Gradient(colors: [Color(red: 1, green: 0.95, blue: 0.69), Color(red: 1, green: 0.78, blue: 0.34).opacity(0.8), .clear])
                g.fill(Path(ellipseIn: r(x - 22, 18, 44, 44)), with: .radialGradient(glow, center: p(x, 40), startRadius: 0, endRadius: 22 * u))
                g.fill(Path(ellipseIn: r(x - 13, 36, 26, 8)), with: .color(.white))
            }
        }
        .accessibilityHidden(true)
    }
}
