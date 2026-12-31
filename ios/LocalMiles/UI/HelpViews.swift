import CoreLocation
import MessageUI
import SwiftUI

enum HelpAlert {
    static let maxContacts = 5

    /// Keeps the digits and one leading "+"; nil when that can't be a phone number.
    static func normalize(_ raw: String) -> String? {
        let digits = raw.filter { $0.isASCII && $0.isNumber }
        guard (3...15).contains(digits.count) else { return nil }
        return raw.trimmed.hasPrefix("+") ? "+" + digits : digits
    }

    static func message(name: String, location: CLLocation?) -> String {
        let who = name.trimmed.isEmpty ? "Someone who listed you as their emergency contact" : name.trimmed
        var place = "Their phone couldn't get a location."
        if let location {
            let time = location.timestamp.formatted(date: .omitted, time: .shortened)
            place = String(format: "Their location at %@: https://maps.apple.com/?ll=%.6f,%.6f", time, location.coordinate.latitude, location.coordinate.longitude)
        }
        return "LocalMiles alert: \(who) pressed \"I need help\" while driving. \(place) Please call them now. If you can't reach them, call 911."
    }
}

struct HelpSettings: View {
    @EnvironmentObject private var store: Store
    @State private var name = ""
    @State private var phone = ""
    @State private var problem: String?

    var body: some View {
        Text("While a drive is on, the Trips screen shows an \"I need help\" button. It writes a text to these people with a map link to where you are, and you tap Send. iPhones don't let apps send texts by themselves.")
            .font(.subheadline).foregroundStyle(Color.muted)
        TextField("Your name (shown in the text)", text: store.binding(\.helpName)).textFieldStyle(.roundedBorder).textContentType(.name)
        ForEach(store.settings.helpContacts) { c in
            HStack {
                VStack(alignment: .leading) {
                    Text(c.displayName)
                    if !c.name.isEmpty { Text(c.phone).font(.caption).foregroundStyle(Color.muted) }
                }
                Spacer()
                Button { store.change { $0.data.settings.helpContacts.removeAll { $0.phone == c.phone } } } label: { Image(systemName: "trash").frame(width: 44, height: 44) }
                    .tint(.danger)
                    .accessibilityLabel("Remove \(c.displayName)")
            }
        }
        if store.settings.helpContacts.count < HelpAlert.maxContacts {
            TextField("Contact's name", text: $name).textFieldStyle(.roundedBorder)
            TextField("Phone number", text: $phone).textFieldStyle(.roundedBorder).keyboardType(.phonePad)
            if let problem { Text(problem).font(.caption).foregroundStyle(Color.danger) }
            Button("Add contact", action: add).buttonStyle(SoftButton()).disabled(phone.isEmpty)
        }
    }

    private func add() {
        guard let number = HelpAlert.normalize(phone) else {
            problem = "Enter a valid phone number."
            return
        }
        if store.settings.helpContacts.contains(where: { $0.phone == number }) {
            problem = "That number is already on the list."
            return
        }
        store.change { $0.data.settings.helpContacts.append(EmergencyContact(name: name.trimmed, phone: number)) }
        name = ""
        phone = ""
        problem = nil
    }
}

struct HelpAlertView: View {
    @EnvironmentObject private var store: Store
    @EnvironmentObject private var tracker: Tracker
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var writing = false

    var body: some View {
        let contacts = store.settings.helpContacts
        VStack(spacing: 16) {
            Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 56)).foregroundStyle(Color.danger).padding(.top, 40)
            Text("I need help").font(.largeTitle.bold())
            Button("Call 911") { call("911") }.buttonStyle(BigHelpButton(filled: true))
            if contacts.isEmpty {
                Text("Add people to text and call in Settings, under I need help.").multilineTextAlignment(.center).foregroundStyle(Color.muted)
            } else {
                if MFMessageComposeViewController.canSendText() {
                    Button(contacts.count == 1 ? "Text \(contacts[0].displayName) my location" : "Text my \(contacts.count) contacts my location") { writing = true }
                        .buttonStyle(BigHelpButton(filled: false))
                }
                Button("Call \(contacts[0].displayName)") { call(contacts[0].phone) }.buttonStyle(BigHelpButton(filled: false))
            }
            Spacer()
            Button("I'm OK, close") { dismiss() }.font(.headline).frame(minHeight: 56)
        }
        .padding(24)
        .frame(maxWidth: .infinity)
        .background(Color.page.ignoresSafeArea())
        .sheet(isPresented: $writing) {
            MessageSheet(to: contacts.map(\.phone), text: HelpAlert.message(name: store.settings.helpName, location: tracker.lastLocation)).ignoresSafeArea()
        }
    }

    private func call(_ number: String) { if let url = URL(string: "tel:\(number)") { openURL(url) } }
}

private struct BigHelpButton: ButtonStyle {
    var filled: Bool
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.title3.bold())
            .foregroundStyle(filled ? Color.white : Color.danger)
            .frame(maxWidth: .infinity, minHeight: 64)
            .background(filled ? Color(uiColor: UIColor(hex: 0xC62828)) : Color.danger.opacity(0.13), in: RoundedRectangle(cornerRadius: 22))
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

private struct MessageSheet: UIViewControllerRepresentable {
    @Environment(\.dismiss) private var dismiss
    var to: [String]
    var text: String

    final class Coordinator: NSObject, MFMessageComposeViewControllerDelegate {
        var close: () -> Void
        init(_ close: @escaping () -> Void) { self.close = close }
        func messageComposeViewController(_ controller: MFMessageComposeViewController, didFinishWith result: MessageComposeResult) { close() }
    }

    func makeCoordinator() -> Coordinator { Coordinator { dismiss() } }

    func makeUIViewController(context: Context) -> MFMessageComposeViewController {
        let sheet = MFMessageComposeViewController()
        sheet.recipients = to
        sheet.body = text
        sheet.messageComposeDelegate = context.coordinator
        return sheet
    }

    func updateUIViewController(_ controller: MFMessageComposeViewController, context: Context) {}
}
