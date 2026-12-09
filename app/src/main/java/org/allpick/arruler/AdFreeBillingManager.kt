package org.allpick.arruler

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.AcknowledgePurchaseResponseListener
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.ProductDetailsResponseListener
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesResponseListener
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import java.util.concurrent.CopyOnWriteArraySet

object AdFreeBillingManager {

    const val PRODUCT_ID_AD_FREE = "allpick_ad_free"
    const val BASE_PLAN_MONTHLY = "monthly"
    const val BASE_PLAN_YEARLY = "yearly"

    private const val PREFS_NAME = "allpick_billing_prefs"
    private const val KEY_IS_AD_FREE = "is_ad_free"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()
    private val lock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var isConnecting: Boolean = false

    @Volatile
    private var productDetails: ProductDetails? = null

    @Volatile
    private var monthlyOfferToken: String? = null

    @Volatile
    private var yearlyOfferToken: String? = null

    @Volatile
    private var monthlyFormattedPrice: String? = null

    @Volatile
    private var yearlyFormattedPrice: String? = null

    @Volatile
    private var pendingPurchaseCallback: ((String) -> Unit)? = null

    private fun isRobolectric(): Boolean =
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    fun isAdFree(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IS_AD_FREE, false)
    }

    fun setAdFree(context: Context, adFree: Boolean) {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previous = prefs.getBoolean(KEY_IS_AD_FREE, false)
        prefs.edit().putBoolean(KEY_IS_AD_FREE, adFree).apply()
        if (previous != adFree) {
            notifyListeners(adFree)
        }
    }

    fun addListener(listener: (Boolean) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }

    fun getMonthlyPriceText(context: Context): String {
        val price = monthlyFormattedPrice
        return if (!price.isNullOrBlank()) {
            "$price / ${context.getString(R.string.ad_free_period_month)}"
        } else {
            context.getString(R.string.ad_free_price_monthly_fallback)
        }
    }

    fun getYearlyPriceText(context: Context): String {
        val price = yearlyFormattedPrice
        return if (!price.isNullOrBlank()) {
            "$price / ${context.getString(R.string.ad_free_period_year)}"
        } else {
            context.getString(R.string.ad_free_price_yearly_fallback)
        }
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (isRobolectric()) return

        synchronized(lock) {
            if (billingClient == null) {
                val pendingParams = PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build()
                billingClient = BillingClient.newBuilder(appCtx)
                    .setListener(
                        PurchasesUpdatedListener { billingResult, purchases ->
                            handlePurchasesUpdated(appCtx, billingResult, purchases)
                        }
                    )
                    .enablePendingPurchases(pendingParams)
                    .build()
            }
        }
        ensureConnected(appCtx, null)
    }

    fun refreshPurchases(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (isRobolectric()) {
            postOnMain { onComplete?.invoke(isAdFree(appCtx)) }
            return
        }
        init(appCtx)
        ensureConnected(appCtx) { connected ->
            if (!connected) {
                postOnMain { onComplete?.invoke(isAdFree(appCtx)) }
                return@ensureConnected
            }
            if (productDetails == null) {
                queryProductDetails()
            }
            queryActivePurchases(appCtx, onComplete)
        }
    }

    fun launchSubscription(
        activity: Activity,
        basePlanId: String,
        onMessage: (String) -> Unit
    ) {
        init(activity)
        if (isRobolectric()) {
            postOnMain { onMessage(activity.getString(R.string.billing_not_ready)) }
            return
        }

        val client = billingClient
        val details = productDetails
        val offerToken = when (basePlanId) {
            BASE_PLAN_YEARLY -> yearlyOfferToken
            else -> monthlyOfferToken
        }

        if (client == null || !client.isReady || details == null || offerToken.isNullOrBlank()) {
            refreshPurchases(activity)
            postOnMain { onMessage(activity.getString(R.string.billing_not_ready)) }
            return
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        pendingPurchaseCallback = onMessage
        val result = try {
            client.launchBillingFlow(activity, flowParams)
        } catch (_: Throwable) {
            pendingPurchaseCallback = null
            postOnMain { onMessage(activity.getString(R.string.billing_error)) }
            return
        }

        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            pendingPurchaseCallback = null
            val msgRes = if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                refreshPurchases(activity)
                R.string.billing_already_owned
            } else {
                R.string.billing_not_ready
            }
            postOnMain { onMessage(activity.getString(msgRes)) }
        }
    }

    private fun ensureConnected(appCtx: Context, onReady: ((Boolean) -> Unit)?) {
        val client = billingClient ?: run {
            onReady?.invoke(false)
            return
        }
        if (client.isReady) {
            onReady?.invoke(true)
            return
        }
        synchronized(lock) {
            if (isConnecting) {
                if (onReady != null) {
                    mainHandler.postDelayed({ onReady.invoke(client.isReady) }, 600L)
                }
                return
            }
            isConnecting = true
        }
        try {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    isConnecting = false
                    val ok = billingResult.responseCode == BillingClient.BillingResponseCode.OK
                    if (ok) {
                        queryProductDetails()
                        queryActivePurchases(appCtx, null)
                    }
                    onReady?.invoke(ok)
                }

                override fun onBillingServiceDisconnected() {
                    isConnecting = false
                }
            })
        } catch (_: Throwable) {
            isConnecting = false
            onReady?.invoke(false)
        }
    }

    private fun queryProductDetails() {
        val client = billingClient ?: return
        if (!client.isReady) return

        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRODUCT_ID_AD_FREE)
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        client.queryProductDetailsAsync(
            params,
            ProductDetailsResponseListener { billingResult, queryResult ->
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) return@ProductDetailsResponseListener
                val productDetailsList = queryResult.productDetailsList
                val details = productDetailsList.firstOrNull { it.productId == PRODUCT_ID_AD_FREE }
                    ?: return@ProductDetailsResponseListener
                productDetails = details

                val offers = details.subscriptionOfferDetails.orEmpty()
                val monthlyOffer = offers.firstOrNull { it.basePlanId == BASE_PLAN_MONTHLY && it.offerId == null }
                    ?: offers.firstOrNull { it.basePlanId == BASE_PLAN_MONTHLY }
                val yearlyOffer = offers.firstOrNull { it.basePlanId == BASE_PLAN_YEARLY && it.offerId == null }
                    ?: offers.firstOrNull { it.basePlanId == BASE_PLAN_YEARLY }

                monthlyOfferToken = monthlyOffer?.offerToken
                monthlyFormattedPrice = monthlyOffer?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
                yearlyOfferToken = yearlyOffer?.offerToken
                yearlyFormattedPrice = yearlyOffer?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
            }
        )
    }

    private fun queryActivePurchases(appCtx: Context, onComplete: ((Boolean) -> Unit)?) {
        val client = billingClient ?: run {
            postOnMain { onComplete?.invoke(isAdFree(appCtx)) }
            return
        }
        if (!client.isReady) {
            postOnMain { onComplete?.invoke(isAdFree(appCtx)) }
            return
        }

        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        client.queryPurchasesAsync(
            params,
            PurchasesResponseListener { billingResult, purchases ->
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    postOnMain { onComplete?.invoke(isAdFree(appCtx)) }
                    return@PurchasesResponseListener
                }
                var hasActive = false
                for (purchase in purchases) {
                    if (PRODUCT_ID_AD_FREE in purchase.products &&
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                    ) {
                        hasActive = true
                        acknowledgeIfNeeded(purchase)
                    }
                }
                setAdFree(appCtx, hasActive)
                postOnMain { onComplete?.invoke(hasActive) }
            }
        )
    }

    private fun handlePurchasesUpdated(
        appCtx: Context,
        billingResult: BillingResult,
        purchases: List<Purchase>?
    ) {
        val callback = pendingPurchaseCallback
        pendingPurchaseCallback = null

        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases.orEmpty()
                var purchased = false
                var pending = false
                for (purchase in list) {
                    if (PRODUCT_ID_AD_FREE in purchase.products) {
                        when (purchase.purchaseState) {
                            Purchase.PurchaseState.PURCHASED -> {
                                purchased = true
                                acknowledgeIfNeeded(purchase)
                            }
                            Purchase.PurchaseState.PENDING -> {
                                pending = true
                            }
                        }
                    }
                }
                if (purchased) {
                    setAdFree(appCtx, true)
                    callback?.let { cb ->
                        postOnMain { cb(appCtx.getString(R.string.billing_purchase_success)) }
                    }
                } else if (pending) {
                    callback?.let { cb ->
                        postOnMain { cb(appCtx.getString(R.string.billing_purchase_pending)) }
                    }
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                queryActivePurchases(appCtx, null)
                callback?.let { cb ->
                    postOnMain { cb(appCtx.getString(R.string.billing_already_owned)) }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                // User dismissed Play Billing sheet; no error toast needed.
            }
            else -> {
                callback?.let { cb ->
                    postOnMain { cb(appCtx.getString(R.string.billing_error)) }
                }
            }
        }
    }

    private fun acknowledgeIfNeeded(purchase: Purchase) {
        if (purchase.isAcknowledged) return
        val client = billingClient ?: return
        if (!client.isReady) return

        val ackParams = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        client.acknowledgePurchase(
            ackParams,
            AcknowledgePurchaseResponseListener { _ -> }
        )
    }

    private fun notifyListeners(adFree: Boolean) {
        postOnMain {
            for (listener in listeners) {
                try {
                    listener(adFree)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun postOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
