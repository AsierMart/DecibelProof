package com.asiermart.decibelproof.billing

enum class ProPlanOption {
    WEEKLY,
    ANNUAL,
    LIFETIME
}

data class BillingOfferPrices(
    val weeklyPrice: String? = null,
    val annualPrice: String? = null,
    val annualHasFreeTrial: Boolean = true,
    val lifetimePrice: String? = null
)

object BillingProducts {
    /** Subscription product ID in Google Play Console (with base plans `weekly` and `annual`). */
    const val SUBSCRIPTION_PRODUCT_ID = "decibelproof_pro"
    const val BASE_PLAN_WEEKLY = "weekly"
    const val BASE_PLAN_ANNUAL = "annual"

    /** One-time lifetime INAPP product ID in Google Play Console. */
    const val LIFETIME_PRODUCT_ID = "decibelproof_pro_lifetime"

    /** Free tier allows full live calibrated dB meter + up to 5 logged incidents + watermarked PDF preview. */
    const val FREE_MAX_INCIDENTS = 5

    val ALL_VALID_PRO_PRODUCT_IDS: Set<String> = setOf(
        SUBSCRIPTION_PRODUCT_ID,
        LIFETIME_PRODUCT_ID
    )
}
