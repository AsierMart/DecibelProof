package com.asiermart.decibelproof.billing

import android.app.Activity
import android.content.Context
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages DecibelProof Pro entitlements via Google Play Billing v8.0.0:
 * - Subscription `decibelproof_pro` (base plans `weekly` and `annual` with 3-day free trial)
 * - Lifetime one-time INAPP `decibelproof_pro_lifetime`
 *
 * Strictly NO demo unlock buttons in release builds. Communicates with Google Play Store via
 * local IPC without requiring `android.permission.INTERNET`.
 */
class EntitlementManager(context: Context) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val apkCertSha256 = AppIntegrityVerifier.getApkSigningCertSha256(appContext)
    private val deviceBindingId = AppIntegrityVerifier.getDeviceBindingId(appContext)

    private var hasVerifiedSubsPurchase = false
    private var hasVerifiedLifetimePurchase = false
    private var playEntitled: Boolean = loadVerifiedCachedPro()

    private var cachedSubsDetails: ProductDetails? = null
    private var cachedLifetimeDetails: ProductDetails? = null

    private val _isPro = MutableStateFlow(computeEffectivePro())
    val isPro: StateFlow<Boolean> = _isPro.asStateFlow()

    private val _offerPrices = MutableStateFlow(BillingOfferPrices())
    val offerPrices: StateFlow<BillingOfferPrices> = _offerPrices.asStateFlow()

    private val _billingReady = MutableStateFlow(false)
    val billingReady: StateFlow<Boolean> = _billingReady.asStateFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    fun startConnection() {
        if (billingClient.isReady) {
            refreshEntitlementsAndPrices()
            return
        }
        runCatching {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        _billingReady.value = true
                        refreshEntitlementsAndPrices()
                    } else {
                        _billingReady.value = false
                        Log.d(TAG, "Play Billing unavailable (${result.responseCode}): ${result.debugMessage}")
                    }
                }

                override fun onBillingServiceDisconnected() {
                    _billingReady.value = false
                }
            })
        }
    }

    fun restorePurchases() {
        if (billingClient.isReady) {
            queryAllExistingPurchases()
        } else {
            startConnection()
        }
    }

    fun launchPurchase(activity: Activity, plan: ProPlanOption): Boolean {
        if (!billingClient.isReady) {
            startConnection()
            return false
        }

        val productParams = when (plan) {
            ProPlanOption.LIFETIME -> {
                val details = cachedLifetimeDetails ?: return false
                val builder = BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(details)
                val otpOfferToken = details.oneTimePurchaseOfferDetailsList
                    ?.firstOrNull()
                    ?.offerToken
                if (!otpOfferToken.isNullOrBlank()) {
                    builder.setOfferToken(otpOfferToken)
                }
                builder.build()
            }
            ProPlanOption.WEEKLY -> {
                val details = cachedSubsDetails ?: return false
                val offer = findBestOffer(details, BillingProducts.BASE_PLAN_WEEKLY) ?: return false
                BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(details)
                    .setOfferToken(offer.offerToken)
                    .build()
            }
            ProPlanOption.ANNUAL -> {
                val details = cachedSubsDetails ?: return false
                val offer = findBestOffer(details, BillingProducts.BASE_PLAN_ANNUAL) ?: return false
                BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(details)
                    .setOfferToken(offer.offerToken)
                    .build()
            }
        }

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        val result = billingClient.launchBillingFlow(activity, flowParams)
        return result.responseCode == BillingClient.BillingResponseCode.OK
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            processPurchases(purchases, isDeltaUpdate = true)
        }
    }

    private fun refreshEntitlementsAndPrices() {
        queryAllExistingPurchases()
        querySubsDetails()
        queryLifetimeDetails()
    }

    private fun queryAllExistingPurchases() {
        val subsParams = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        billingClient.queryPurchasesAsync(subsParams) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                hasVerifiedSubsPurchase = findValidPurchase(purchases) != null
                processPurchases(purchases, isDeltaUpdate = false)
                reconcileQueryResults()
            }
        }

        val inAppParams = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        billingClient.queryPurchasesAsync(inAppParams) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                hasVerifiedLifetimePurchase = findValidPurchase(purchases) != null
                processPurchases(purchases, isDeltaUpdate = false)
                reconcileQueryResults()
            }
        }
    }

    private fun querySubsDetails() {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(BillingProducts.SUBSCRIPTION_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()
        billingClient.queryProductDetailsAsync(params) { result, detailsResult ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = detailsResult.productDetailsList
                    .firstOrNull { it.productId == BillingProducts.SUBSCRIPTION_PRODUCT_ID }
                cachedSubsDetails = details
                if (details != null) {
                    val weeklyOffer = findBestOffer(details, BillingProducts.BASE_PLAN_WEEKLY)
                    val annualOffer = findBestOffer(details, BillingProducts.BASE_PLAN_ANNUAL)
                    val weeklyPrice = extractRecurringPrice(weeklyOffer)
                    val annualPrice = extractRecurringPrice(annualOffer)
                    val hasTrial = annualOffer?.pricingPhases?.pricingPhaseList
                        ?.any { it.priceAmountMicros == 0L } ?: true
                    _offerPrices.value = _offerPrices.value.copy(
                        weeklyPrice = weeklyPrice,
                        annualPrice = annualPrice,
                        annualHasFreeTrial = hasTrial
                    )
                }
            }
        }
    }

    private fun queryLifetimeDetails() {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(BillingProducts.LIFETIME_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()
        billingClient.queryProductDetailsAsync(params) { result, detailsResult ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = detailsResult.productDetailsList
                    .firstOrNull { it.productId == BillingProducts.LIFETIME_PRODUCT_ID }
                cachedLifetimeDetails = details
                val lifetimeFormattedPrice = details?.oneTimePurchaseOfferDetailsList
                    ?.firstOrNull()
                    ?.formattedPrice
                    ?: details?.oneTimePurchaseOfferDetails?.formattedPrice
                _offerPrices.value = _offerPrices.value.copy(
                    lifetimePrice = lifetimeFormattedPrice
                )
            }
        }
    }

    private fun findBestOffer(
        details: ProductDetails,
        basePlanId: String
    ): ProductDetails.SubscriptionOfferDetails? {
        val matching = details.subscriptionOfferDetails
            ?.filter { it.basePlanId == basePlanId }
            .orEmpty()
        if (matching.isEmpty()) return null
        // Prefer offers with an introductory free trial if eligible
        return matching.firstOrNull { offer ->
            offer.pricingPhases.pricingPhaseList.any { it.priceAmountMicros == 0L }
        } ?: matching.first()
    }

    private fun extractRecurringPrice(offer: ProductDetails.SubscriptionOfferDetails?): String? {
        val phases = offer?.pricingPhases?.pricingPhaseList ?: return null
        return phases.lastOrNull { it.priceAmountMicros > 0L }?.formattedPrice
            ?: phases.lastOrNull()?.formattedPrice
    }

    private fun findValidPurchase(purchases: List<Purchase>): Purchase? {
        return purchases.firstOrNull { purchase ->
            purchase.products.any { it in BillingProducts.ALL_VALID_PRO_PRODUCT_IDS } &&
                purchase.purchaseState == Purchase.PurchaseState.PURCHASED &&
                PlayPurchaseVerifier.verifyPurchase(
                    originalJson = purchase.originalJson,
                    signatureBase64 = purchase.signature,
                    expectedPackageName = appContext.packageName
                )
        }
    }

    private fun processPurchases(purchases: List<Purchase>, isDeltaUpdate: Boolean) {
        if (!AppIntegrityVerifier.isReleaseIntegrityValid(appContext)) {
            clearCachedReceipt()
            return
        }

        val valid = findValidPurchase(purchases)
        if (valid != null) {
            if (!valid.isAcknowledged) {
                val ack = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(valid.purchaseToken)
                    .build()
                billingClient.acknowledgePurchase(ack) { ackRes ->
                    if (ackRes.responseCode == BillingClient.BillingResponseCode.OK) {
                        persistVerifiedReceipt(valid.originalJson, valid.signature)
                    }
                }
            }
            persistVerifiedReceipt(valid.originalJson, valid.signature)
        } else if (isDeltaUpdate) {
            // Re-query authoritative Play state after a delta callback with no valid purchases
            queryAllExistingPurchases()
        }
    }

    private fun reconcileQueryResults() {
        if (!hasVerifiedSubsPurchase && !hasVerifiedLifetimePurchase) {
            clearCachedReceipt()
        }
    }

    private fun loadVerifiedCachedPro(): Boolean {
        if (!AppIntegrityVerifier.isReleaseIntegrityValid(appContext)) return false
        val json = prefs.getString(KEY_RECEIPT_JSON, null) ?: return false
        val sig = prefs.getString(KEY_RECEIPT_SIG, null) ?: return false
        val seal = prefs.getString(KEY_RECEIPT_SEAL, null) ?: return false

        val sealValid = PlayPurchaseVerifier.verifyReceiptSeal(
            originalJson = json,
            signatureBase64 = sig,
            expectedSeal = seal,
            apkCertSha256 = apkCertSha256,
            deviceBindingId = deviceBindingId
        )
        if (!sealValid) {
            clearCachedReceipt()
            return false
        }

        return PlayPurchaseVerifier.verifyPurchase(
            originalJson = json,
            signatureBase64 = sig,
            expectedPackageName = appContext.packageName
        )
    }

    private fun persistVerifiedReceipt(originalJson: String, signatureBase64: String) {
        val seal = PlayPurchaseVerifier.computeReceiptSeal(
            originalJson = originalJson,
            signatureBase64 = signatureBase64,
            apkCertSha256 = apkCertSha256,
            deviceBindingId = deviceBindingId
        )
        playEntitled = true
        prefs.edit()
            .putString(KEY_RECEIPT_JSON, originalJson)
            .putString(KEY_RECEIPT_SIG, signatureBase64)
            .putString(KEY_RECEIPT_SEAL, seal)
            .apply()
        _isPro.value = computeEffectivePro()
    }

    private fun clearCachedReceipt() {
        playEntitled = false
        prefs.edit()
            .remove(KEY_RECEIPT_JSON)
            .remove(KEY_RECEIPT_SIG)
            .remove(KEY_RECEIPT_SEAL)
            .apply()
        _isPro.value = computeEffectivePro()
    }

    private fun computeEffectivePro(): Boolean {
        return playEntitled && AppIntegrityVerifier.isReleaseIntegrityValid(appContext)
    }

    companion object {
        private const val TAG = "EntitlementManager"
        private const val PREFS_NAME = "decibelproof_entitlements"
        private const val KEY_RECEIPT_JSON = "pro_receipt_json"
        private const val KEY_RECEIPT_SIG = "pro_receipt_sig"
        private const val KEY_RECEIPT_SEAL = "pro_receipt_seal"
    }
}
