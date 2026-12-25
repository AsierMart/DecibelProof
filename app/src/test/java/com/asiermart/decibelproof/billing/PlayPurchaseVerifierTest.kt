package com.asiermart.decibelproof.billing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class PlayPurchaseVerifierTest {

    @Test
    fun verifyPurchase_acceptsValidSignedSubscriptionAndLifetimeReceiptsAndRejectsTampering() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pubKeyBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        fun sign(data: String): String {
            val signer = Signature.getInstance("SHA1withRSA")
            signer.initSign(keyPair.private)
            signer.update(data.toByteArray(StandardCharsets.UTF_8))
            return Base64.getEncoder().encodeToString(signer.sign())
        }

        val subsJson = """{"packageName":"com.asiermart.decibelproof","productId":"decibelproof_pro","purchaseToken":"tok_sub_123","purchaseState":0}"""
        val subsSig = sign(subsJson)
        assertTrue(
            PlayPurchaseVerifier.verifyPurchase(
                originalJson = subsJson,
                signatureBase64 = subsSig,
                expectedPackageName = "com.asiermart.decibelproof",
                publicKeyBase64 = pubKeyBase64
            )
        )

        val lifetimeJson = """{"packageName":"com.asiermart.decibelproof","productId":"decibelproof_pro_lifetime","purchaseToken":"tok_life_456","purchaseState":0}"""
        val lifetimeSig = sign(lifetimeJson)
        assertTrue(
            PlayPurchaseVerifier.verifyPurchase(
                originalJson = lifetimeJson,
                signatureBase64 = lifetimeSig,
                expectedPackageName = "com.asiermart.decibelproof",
                publicKeyBase64 = pubKeyBase64
            )
        )

        // Tampered JSON fails RSA verification
        val tamperedJson = subsJson.replace("tok_sub_123", "tok_forged_999")
        assertFalse(
            PlayPurchaseVerifier.verifyPurchase(
                originalJson = tamperedJson,
                signatureBase64 = subsSig,
                expectedPackageName = "com.asiermart.decibelproof",
                publicKeyBase64 = pubKeyBase64
            )
        )

        // Canceled / pending purchaseState != 0 must fail
        val pendingJson = """{"packageName":"com.asiermart.decibelproof","productId":"decibelproof_pro","purchaseToken":"tok_sub_123","purchaseState":2}"""
        assertFalse(
            PlayPurchaseVerifier.verifyPurchase(
                originalJson = pendingJson,
                signatureBase64 = sign(pendingJson),
                expectedPackageName = "com.asiermart.decibelproof",
                publicKeyBase64 = pubKeyBase64
            )
        )

        // Receipt seal binds to APK cert + device ID
        val seal = PlayPurchaseVerifier.computeReceiptSeal(subsJson, subsSig, "cert_abc", "dev_1")
        assertTrue(PlayPurchaseVerifier.verifyReceiptSeal(subsJson, subsSig, seal, "cert_abc", "dev_1"))
        assertFalse(PlayPurchaseVerifier.verifyReceiptSeal(subsJson, subsSig, seal, "cert_other", "dev_1"))
        assertFalse(PlayPurchaseVerifier.verifyReceiptSeal(subsJson, subsSig, seal, "cert_abc", "dev_2"))
    }
}
