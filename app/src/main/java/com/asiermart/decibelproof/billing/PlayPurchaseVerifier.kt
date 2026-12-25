package com.asiermart.decibelproof.billing

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * 100% offline cryptographic verifier for Google Play Billing receipts (SUBS & INAPP).
 */
object PlayPurchaseVerifier {

    /**
     * Paste your Base64 RSA public key from:
     * Google Play Console -> DecibelProof -> Monetize -> Monetization setup -> Licensing.
     */
    const val PLAY_BILLING_PUBLIC_KEY_BASE64: String =
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA0GJwIpRQNHmzhv493X39sPaKf6MBzP4ehF37z2S4dn271oIW7GPnV9EqxZkljfvkB7p8y6XDpwRkbAmRc1OxApOMRqUlOFBYaprFENl6bpTiFY3105t+29fg3z98RVs7Lp4855tJr9KoNAiVPTeVTEkaSdpY03FnDy9DE/LheXKeVRDwgQPUr/TVWSYdOB2hGlEpjDfVrF7chdpv/mgUpQn/PYKKVZ6ePdJSsHenqnWNuveO92JY7cwouZ3pGLXlnzHskVmpUawIIbRb2soyqr2NCns6KmzI7cAB2mp9mGChS43PWgGUPXT7tdkaENZo5AFQ+LMEoHRUG3BfK4k66wIDAQAB"

    private const val SEAL_DOMAIN = "DecibelProofProSealV1"

    fun verifyPurchase(
        originalJson: String,
        signatureBase64: String,
        expectedPackageName: String,
        allowedProductIds: Set<String> = BillingProducts.ALL_VALID_PRO_PRODUCT_IDS,
        publicKeyBase64: String = PLAY_BILLING_PUBLIC_KEY_BASE64
    ): Boolean {
        if (originalJson.isBlank() || signatureBase64.isBlank()) return false

        val pkg = extractJsonString(originalJson, "packageName")
        val productId = extractJsonString(originalJson, "productId")
        val purchaseToken = extractJsonString(originalJson, "purchaseToken")
        val purchaseState = extractJsonInt(originalJson, "purchaseState")

        if (pkg != expectedPackageName) return false
        if (productId == null || productId !in allowedProductIds) return false
        if (purchaseToken.isNullOrBlank()) return false
        // 0 = PURCHASED
        if (purchaseState != 0) return false

        if (publicKeyBase64.isNotBlank()) {
            return verifyRsaSignature(
                signedData = originalJson,
                signatureBase64 = signatureBase64,
                publicKeyBase64 = publicKeyBase64
            )
        }
        return true
    }

    fun verifyRsaSignature(
        signedData: String,
        signatureBase64: String,
        publicKeyBase64: String
    ): Boolean {
        return runCatching {
            val decodedKey = Base64.getDecoder().decode(publicKeyBase64.trim())
            val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decodedKey))
            val decodedSig = Base64.getDecoder().decode(signatureBase64.trim())
            val verifier = Signature.getInstance("SHA1withRSA")
            verifier.initVerify(publicKey)
            verifier.update(signedData.toByteArray(StandardCharsets.UTF_8))
            verifier.verify(decodedSig)
        }.getOrDefault(false)
    }

    fun computeReceiptSeal(
        originalJson: String,
        signatureBase64: String,
        apkCertSha256: String,
        deviceBindingId: String
    ): String {
        val payload = "$SEAL_DOMAIN|$originalJson|$signatureBase64|$apkCertSha256|$deviceBindingId"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString(separator = "") { b -> "%02x".format(b) }
    }

    fun verifyReceiptSeal(
        originalJson: String,
        signatureBase64: String,
        expectedSeal: String,
        apkCertSha256: String,
        deviceBindingId: String
    ): Boolean {
        if (expectedSeal.isBlank()) return false
        val actual = computeReceiptSeal(originalJson, signatureBase64, apkCertSha256, deviceBindingId)
        return constantTimeEquals(actual, expectedSeal)
    }

    private fun extractJsonString(json: String, field: String): String? {
        val regex = Regex("\"${Regex.escape(field)}\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        return regex.find(json)?.groupValues?.getOrNull(1)
    }

    private fun extractJsonInt(json: String, field: String): Int? {
        val regex = Regex("\"${Regex.escape(field)}\"\\s*:\\s*(-?\\d+)")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
