import StoreKit
import SwiftUI

/// LocalMiles Pro, a one-time purchase through the App Store.
@MainActor
final class ProStore: ObservableObject {
    static let productId = "miletrack_pro"

    @Published private(set) var isPro: Bool
    @Published private(set) var product: Product?
    @Published private(set) var busy = false
    @Published var message: String?

    private let demo: Bool
    private var updates: Task<Void, Never>?

    init(demo: Bool = false) {
        self.demo = demo
        // Remembered so trips recorded with no signal are still sorted by the user's rules.
        isPro = demo || UserDefaults.standard.bool(forKey: "isPro")
        guard !demo else { return }
        updates = Task { [weak self] in
            for await result in Transaction.updates {
                if case .verified(let transaction) = result { await transaction.finish() }
                await self?.refresh()
            }
        }
        Task {
            await refresh()
            await loadProduct()
        }
    }

    deinit { updates?.cancel() }

    var price: String { product?.displayPrice ?? "" }

    func loadProduct() async {
        guard !demo, product == nil else { return }
        product = try? await Product.products(for: [Self.productId]).first
    }

    func refresh() async {
        guard !demo else { return }
        var owned = false
        for await result in Transaction.currentEntitlements {
            if case .verified(let t) = result, t.productID == Self.productId, t.revocationDate == nil { owned = true }
        }
        isPro = owned
        UserDefaults.standard.set(owned, forKey: "isPro")
    }

    func buy() async {
        await loadProduct()
        guard let product else {
            message = "The App Store can't be reached right now. Please try again in a little while."
            return
        }
        busy = true
        defer { busy = false }
        do {
            switch try await product.purchase() {
            case .success(.verified(let transaction)):
                await transaction.finish()
                await refresh()
            case .success(.unverified):
                message = "The App Store couldn't confirm this purchase. You can try Restore purchase."
            case .pending:
                message = "Your purchase is waiting for approval. Pro unlocks as soon as it's approved."
            case .userCancelled:
                break
            @unknown default:
                break
            }
        } catch {
            message = "The purchase didn't go through. \(error.localizedDescription)"
        }
    }

    func restore() async {
        busy = true
        defer { busy = false }
        do { try await AppStore.sync() } catch { return }
        await refresh()
        message = isPro ? "Pro is unlocked on this iPhone." : "No Pro purchase was found for this Apple Account."
    }
}
