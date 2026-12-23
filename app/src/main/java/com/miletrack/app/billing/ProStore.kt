package com.miletrack.app.billing

import android.app.Activity
import android.content.Context
import android.os.Build
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.miletrack.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the Pro section in Settings shows. */
data class ProStatus(
    /** Bought (through Google Play, or later an unlock code). */
    val owned: Boolean = false,
    /** Paid with a slow method (cash at a store, etc.); unlocks when Google confirms. */
    val pending: Boolean = false,
    /** Local price from Google Play, e.g. "$19.99". Null until the store answers. */
    val price: String? = null,
    /** False on phones without the Play Store (GrapheneOS without Play, some tablets). */
    val storeAvailable: Boolean = false,
    /** True once we've heard back from the store at least once (available or not). */
    val checked: Boolean = false,
    /** A short line to show after a purchase attempt. */
    val message: String? = null,
)

/**
 * MileTrack Pro, bought once through Google Play ([PRODUCT_ID], a one-time product).
 *
 * The app has no accounts: Google Play keeps the purchase on the buyer's Google account, so a new
 * phone gets Pro back with "Restore purchase". The last known answer is cached on the phone so Pro
 * features keep working offline and right after start-up.
 */
class ProStore(context: Context) : PurchasesUpdatedListener {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("miletrack_pro", Context.MODE_PRIVATE)
    private var playOwned = prefs.getBoolean(KEY_OWNED, false)
    private var codeAccess = prefs.getBoolean(KEY_CODE_ACCESS, false)
    private val _status = MutableStateFlow(ProStatus(owned = playOwned || codeAccess))
    val status: StateFlow<ProStatus> = _status.asStateFlow()

    private var productDetails: ProductDetails? = null
    private var client: BillingClient? = null

    /** Cached answer, safe to call from anywhere (used to unlock features). */
    fun isOwned(): Boolean = _status.value.owned

    /** Connects to Google Play and refreshes the purchase. Safe to call more than once. */
    fun connect() {
        if (Build.FINGERPRINT == "robolectric") return
        val existing = client
        if (existing != null && existing.isReady) {
            refresh()
            return
        }
        val c = existing ?: BillingClient.newBuilder(appContext)
            .setListener(this)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
            .also { client = it }
        try {
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        _status.update { it.copy(storeAvailable = true, checked = true) }
                        refresh()
                    } else {
                        Log.i(TAG, "Google Play billing unavailable: ${result.responseCode} ${result.debugMessage}")
                        _status.update { it.copy(storeAvailable = false, checked = true) }
                    }
                }

                override fun onBillingServiceDisconnected() {
                    // enableAutoServiceReconnection() reconnects on the next call.
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "Billing connection failed", e)
            _status.update { it.copy(storeAvailable = false, checked = true) }
        }
    }

    /** "Restore purchase": asks Google Play again what this account owns. */
    fun refresh() {
        val c = client ?: return connect()
        if (!c.isReady) return connect()
        c.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePurchases(purchases, fromQuery = true)
            }
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        c.queryProductDetailsAsync(params) { result, details ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val product = details.productDetailsList.firstOrNull { it.productId == PRODUCT_ID }
                productDetails = product
                _status.update { it.copy(price = product?.oneTimePurchaseOfferDetails?.formattedPrice) }
            }
        }
    }

    /** Opens Google Play's purchase sheet. Returns false (with a message) if it can't. */
    fun buy(activity: Activity): Boolean {
        val c = client
        val product = productDetails
        if (c == null || !c.isReady || product == null) {
            _status.update {
                it.copy(
                    message = if (it.storeAvailable) {
                        "Google Play isn't ready yet. Try again in a moment."
                    } else {
                        "Google Play isn't available on this phone."
                    },
                )
            }
            connect()
            return false
        }
        val offerToken = product.oneTimePurchaseOfferDetails?.offerToken
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(product)
            .apply { if (offerToken != null) setOfferToken(offerToken) }
            .build()
        val result = c.launchBillingFlow(
            activity,
            BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(productParams)).build(),
        )
        return result.responseCode == BillingClient.BillingResponseCode.OK
    }

    fun clearMessage() = _status.update { it.copy(message = null) }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> handlePurchases(purchases.orEmpty(), fromQuery = false)
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                setOwned(true)
                _status.update { it.copy(message = "You already own Pro. It's unlocked.") }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            else -> _status.update { it.copy(message = "The purchase didn't go through. Nothing was charged.") }
        }
    }

    private fun handlePurchases(purchases: List<Purchase>, fromQuery: Boolean) {
        val pro = purchases.filter { PRODUCT_ID in it.products }
        val purchased = pro.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val pending = pro.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        if (purchased != null) {
            val wasOwned = _status.value.owned
            setOwned(true)
            if (!fromQuery && !wasOwned) _status.update { it.copy(message = "Thank you! LocalMiles Pro is unlocked.") }
            if (!purchased.isAcknowledged) acknowledge(purchased)
        } else if (fromQuery) {
            // Google Play is the source of truth: a refunded purchase drops off this list.
            setOwned(false)
        }
        _status.update {
            it.copy(
                pending = purchased == null && pending,
                message = if (!fromQuery && purchased == null && pending) {
                    "Payment is pending. Pro unlocks as soon as Google confirms it."
                } else {
                    it.message
                },
            )
        }
    }

    /** Google refunds a purchase that isn't acknowledged within 3 days. */
    private fun acknowledge(purchase: Purchase) {
        val c = client ?: return
        c.acknowledgePurchase(
            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build(),
        ) { result ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                Log.w(TAG, "Acknowledge failed: ${result.responseCode} ${result.debugMessage}")
            }
        }
    }

    private fun setOwned(owned: Boolean) {
        playOwned = owned
        prefs.edit().putBoolean(KEY_OWNED, owned).apply()
        _status.update { it.copy(owned = playOwned || codeAccess) }
    }

    /**
     * Unlocks Pro with an access code typed in Settings. Today the only code is the one given to
     * Google Play's app reviewers in Play Console (App content › App access), who can't buy Pro.
     * Only its SHA-256 is in this public repository; the code itself is kept by CRC Digital.
     * Returns true when the code matched.
     */
    fun redeemAccessCode(code: String): Boolean {
        val ok = accessCodeMatches(code)
        if (ok) {
            codeAccess = true
            prefs.edit().putBoolean(KEY_CODE_ACCESS, true).apply()
            _status.update { it.copy(owned = true, message = "LocalMiles Pro is unlocked with your access code.") }
        } else {
            _status.update { it.copy(message = "That code didn't work. Check it and try again.") }
        }
        return ok
    }

    companion object {
        /** One-time product ID to create in Play Console › Monetize › One-time products. */
        const val PRODUCT_ID = "miletrack_pro"
        private const val KEY_OWNED = "owned_play"
        private const val KEY_CODE_ACCESS = "owned_access_code"

        /** SHA-256 of the reviewer access code, upper-cased with dashes and spaces removed. */
        private const val REVIEW_CODE_SHA256 = "09196664b58437cbf45533cde044529dc3fcb5d34a0b09613a435a13b6d80d3b"

        fun accessCodeMatches(code: String): Boolean {
            val normalized = code.uppercase().filter { it.isLetterOrDigit() }
            if (normalized.isEmpty()) return false
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
            return digest.joinToString("") { "%02x".format(it) } == REVIEW_CODE_SHA256
        }
        private const val TAG = "ProStore"

        /** Test builds keep every Pro feature on so testing isn't interrupted. */
        val allUnlockedForTesting: Boolean get() = BuildConfig.PRO_UNLOCKED_FOR_TESTING

        /** Buying on crcdigital.me and typing in a code; hidden until the website is ready. */
        val webCodesEnabled: Boolean get() = BuildConfig.PRO_WEB_CODES_ENABLED
    }
}
