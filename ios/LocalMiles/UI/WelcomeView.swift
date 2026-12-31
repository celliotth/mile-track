import SwiftUI

/// First run: what the app does with location, before iOS asks.
struct WelcomeView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker
    @Environment(\.accent) private var accent
    @State private var step = 0

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Image("Mark").resizable().frame(width: 84, height: 84).clipShape(RoundedRectangle(cornerRadius: 19, style: .continuous))
                    .accessibilityHidden(true)
                if step == 0 { intro } else { always }
            }
            .padding(24)
            .padding(.top, 24)
        }
        .safeAreaInset(edge: .bottom) { buttons.padding(24).background(Color.page) }
        .background(alignment: .top) {
            LinearGradient(colors: [accent.glow.opacity(0.22), .page], startPoint: .top, endPoint: .center).ignoresSafeArea()
        }
        .background(Color.page.ignoresSafeArea())
        .onChange(of: tracker.authorization) { _, now in
            if now != .notDetermined { step = now == .authorizedAlways ? 2 : 1 }
            if now == .authorizedAlways { finish() }
        }
    }

    private var intro: some View {
        Group {
            Text("Your miles, logged for you").font(.largeTitle.bold()).foregroundStyle(Color.ink)
            row("location.fill", "Trips record themselves", "LocalMiles uses your location to notice when you start driving, measure the miles, and note where you started and stopped. This happens even when the app is closed or not in use.")
            row("lock.fill", "Your trips stay on this iPhone", "There is no account and no LocalMiles server. To show street addresses, Apple's map service looks up where trips start and end.")
            row("doc.text.fill", "Ready for reports", "Sort trips as Business, Personal or Volunteer. Report total miles, or add your own rates to see dollar amounts.")
        }
    }

    private var always: some View {
        Group {
            Text("One more step: choose \"Always\"").font(.largeTitle.bold()).foregroundStyle(Color.ink)
            row("car.fill", "Why Always?", "Without it, iOS only lets LocalMiles see drives while the app is open on your screen.")
            row("hand.tap.fill", "What to tap", "Tap the button below, then choose \"Change to Always Allow\". If iOS doesn't ask, open Settings, tap Location, and choose Always. Keep Precise Location on.")
        }
    }

    private var buttons: some View {
        VStack(spacing: 10) {
            Button(step == 0 ? "Continue" : "Allow all the time") { tracker.askForLocation() }.buttonStyle(MainButton())
            if step > 0 { Button("Not now") { finish() }.frame(minHeight: 44) }
        }
    }

    private func finish() {
        store.change { $0.data.settings.onboarded = true }
        tracker.refresh(reason: "setup finished")
        Task { await Notifier.ask() }
    }

    private func row(_ icon: String, _ title: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 14) {
            Image(systemName: icon).font(.title3).foregroundStyle(accent.color).frame(width: 44, height: 44)
                .background(accent.color.opacity(0.14), in: Circle())
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.headline).foregroundStyle(Color.ink)
                Text(text).font(.subheadline).foregroundStyle(Color.muted)
            }
        }
    }
}
