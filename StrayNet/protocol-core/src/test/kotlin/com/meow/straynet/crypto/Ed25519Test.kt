package com.meow.straynet.crypto

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Ed25519Test {
    @Test
    fun `sign then verify round trip succeeds`() {
        val keyPair = Ed25519Util.generateKeyPair()
        val message = "ZWERYFIKOWANO: SZTAB KRYZYSOWY".toByteArray(Charsets.UTF_8)
        val signature = Ed25519Util.sign(message, keyPair.privateKeySeed)
        assertTrue(Ed25519Util.verify(message, signature, keyPair.publicKey))
    }

    @Test
    fun `tampered message is rejected`() {
        val keyPair = Ed25519Util.generateKeyPair()
        val message = "SCHRON OTWARTY: Politechnika".toByteArray(Charsets.UTF_8)
        val signature = Ed25519Util.sign(message, keyPair.privateKeySeed)
        val tampered = "SCHRON OTWARTY: Dworzec".toByteArray(Charsets.UTF_8)
        assertFalse(Ed25519Util.verify(tampered, signature, keyPair.publicKey))
    }

    @Test
    fun `tampered signature is rejected`() {
        val keyPair = Ed25519Util.generateKeyPair()
        val message = "ALERT".toByteArray(Charsets.UTF_8)
        val signature = Ed25519Util.sign(message, keyPair.privateKeySeed)
        signature[0] = signature[0].inc()
        assertFalse(Ed25519Util.verify(message, signature, keyPair.publicKey))
    }

    @Test
    fun `wrong public key is rejected`() {
        val keyPair = Ed25519Util.generateKeyPair()
        val impostor = Ed25519Util.generateKeyPair()
        val message = "ALERT".toByteArray(Charsets.UTF_8)
        val signature = Ed25519Util.sign(message, keyPair.privateKeySeed)
        assertFalse(Ed25519Util.verify(message, signature, impostor.publicKey))
    }

    @Test
    fun `demo trusted key pair is internally consistent`() {
        val message = "Punkt zbiorki: Hala Sportowa".toByteArray(Charsets.UTF_8)
        val signature = Ed25519Util.sign(message, TrustedOfficialKeys.DEMO_PRIVATE_KEY_SEED_ONLY_FOR_TESTS)
        assertTrue(Ed25519Util.verify(message, signature, TrustedOfficialKeys.TRUSTED_PUBLIC_KEY))
    }
}

class OfficialCryptoPayloadTest {
    @Test
    fun `linking digest verifies and detects tampering`() {
        val keyPair = Ed25519Util.generateKeyPair()
        val payload = OfficialCryptoPayload.signedPayload(
            officialAnchorOrIncidentId = 42L,
            statusCode = com.meow.straynet.protocol.StatusCode.OFFICIAL_ALERT,
            msgSeq = 7,
            window = 1000L,
        )
        val signature = Ed25519Util.sign(payload, keyPair.privateKeySeed)
        val digest = OfficialCryptoPayload.linkingDigest(payload, signature)
        assertTrue(OfficialCryptoPayload.verifyLinkingDigest(payload, signature, digest))

        val tamperedSignature = signature.copyOf().also { it[0] = it[0].inc() }
        assertFalse(OfficialCryptoPayload.verifyLinkingDigest(payload, tamperedSignature, digest))
    }
}
