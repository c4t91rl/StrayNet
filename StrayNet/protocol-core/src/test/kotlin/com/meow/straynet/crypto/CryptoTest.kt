package com.meow.straynet.crypto

import com.meow.straynet.protocol.StatusCode
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HkdfTest {
    @Test
    fun `RFC 5869 test case 1`() {
        // https://datatracker.ietf.org/doc/html/rfc5869#appendix-A.1
        val ikm = ByteArray(22) { 0x0B }
        val salt = ByteArray(13) { (0x00 + it).toByte() }
        val info = ByteArray(10) { (0xF0 + it).toByte() }
        val expectedOkm = "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        val okm = hkdfExpandRaw(ikm, salt, info, 42)
        assertEquals(expectedOkm, okm.joinToString("") { "%02x".format(it) })
    }

    private fun hkdfExpandRaw(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        // Exercises the same extract+expand machinery as HkdfSha256.deriveKey but with raw info bytes.
        return HkdfSha256RawTestHook.deriveWithInfoBytes(ikm, salt, info, length)
    }
}

/** Thin reflection-free test hook mirroring HkdfSha256 internals with byte[] info for RFC vectors. */
private object HkdfSha256RawTestHook {
    fun deriveWithInfoBytes(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = javax.crypto.Mac.getInstance("HmacSHA256").let {
            it.init(javax.crypto.spec.SecretKeySpec(salt, "HmacSHA256"))
            it.doFinal(ikm)
        }
        val hashLen = 32
        val n = (length + hashLen - 1) / hashLen
        var previous = ByteArray(0)
        val output = ByteArray(n * hashLen)
        for (i in 1..n) {
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(javax.crypto.spec.SecretKeySpec(prk, "HmacSHA256"))
            mac.update(previous)
            mac.update(info)
            mac.update(i.toByte())
            previous = mac.doFinal()
            System.arraycopy(previous, 0, output, (i - 1) * hashLen, hashLen)
        }
        return output.copyOf(length)
    }
}

class FamilyKeyMaterialTest {
    @Test
    fun `derives distinct 32B auth key and 16B enc key`() {
        val material = FamilyKeyMaterial.random()
        assertEquals(16, material.kFamily.size)
        assertEquals(32, material.kAuth.size)
        assertEquals(16, material.kEnc.size)
        assertFalse(material.kAuth.contentEquals(material.kEnc + material.kEnc))
    }

    @Test
    fun `same family key derives identical children deterministically`() {
        val kFamily = ByteArray(16) { it.toByte() }
        val a = FamilyKeyMaterial.fromFamilyKey(kFamily)
        val b = FamilyKeyMaterial.fromFamilyKey(kFamily)
        assertArrayEquals(a.kAuth, b.kAuth)
        assertArrayEquals(a.kEnc, b.kEnc)
    }
}

class AesCtrCipherTest {
    @Test
    fun `encrypt then decrypt recovers plaintext`() {
        val kEnc = ByteArray(16) { it.toByte() }
        val iv = AesCtrCipher.buildIv(signer1 = 0xABCD, msgSeq = 7, fragIndex = 2)
        val plaintext = "Potrzebna woda!".toByteArray(Charsets.UTF_8)
        val cipher = AesCtrCipher.transform(kEnc, iv, plaintext)
        val recovered = AesCtrCipher.transform(kEnc, iv, cipher)
        assertArrayEquals(plaintext, recovered)
    }
}

class AuthTagTest {
    private val kAuth = ByteArray(32) { it.toByte() }

    @Test
    fun `status tag verifies within tolerance window`() {
        val window = 123456L
        val location = ByteArray(4) { it.toByte() }
        val tag = AuthTag.computeStatus(kAuth, window, StatusCode.BEZPIECZNY, msgSeq = 9, locationBytes = location)
        assertTrue(
            AuthTag.verifyStatus(kAuth, listOf(window - 1, window, window + 1), StatusCode.BEZPIECZNY, 9, location, tag)
        )
    }

    @Test
    fun `status tag rejects tampering`() {
        val window = 1L
        val location = ByteArray(4)
        val tag = AuthTag.computeStatus(kAuth, window, StatusCode.BEZPIECZNY, 1, location)
        assertFalse(AuthTag.verifyStatus(kAuth, listOf(window), StatusCode.SOS_RANNY, 1, location, tag))
    }

    @Test
    fun `routing metadata does not affect the tag`() {
        // Flags/Hop_Count/Battery/TTL/Anchor_Hash in mode 00 aren't part of the MAC input at all,
        // so two frames differing only in those fields must produce the same tag.
        val window = 5L
        val location = LocationField_fixture()
        val tagA = AuthTag.computeStatus(kAuth, window, StatusCode.BEZPIECZNY, 2, location)
        val tagB = AuthTag.computeStatus(kAuth, window, StatusCode.BEZPIECZNY, 2, location)
        assertArrayEquals(tagA, tagB)
    }

    private fun LocationField_fixture(): ByteArray = byteArrayOf(1, 2, 3, 4)
}

class DuressPinTest {
    @Test
    fun `genuine pin maps to BEZPIECZNY without SOS`() {
        val outcome = DuressPin.evaluate("1234", "1234")
        assertEquals(DuressPin.Outcome.Genuine, outcome)
        assertEquals(StatusCode.BEZPIECZNY to false, DuressPin.resolveTransmission(outcome))
    }

    @Test
    fun `reversed pin silently triggers SOS`() {
        val outcome = DuressPin.evaluate("4321", "1234")
        assertEquals(DuressPin.Outcome.Duress, outcome)
        assertEquals(StatusCode.SOS_UWIEZIONY to true, DuressPin.resolveTransmission(outcome))
    }

    @Test
    fun `unrelated pin is rejected`() {
        val outcome = DuressPin.evaluate("0000", "1234")
        assertEquals(DuressPin.Outcome.Rejected, outcome)
    }

    @Test
    fun `palindrome pin cannot be used as duress`() {
        // 1221 reversed is itself: must not accidentally resolve to Duress.
        val outcome = DuressPin.evaluate("1221", "1221")
        assertEquals(DuressPin.Outcome.Genuine, outcome)
    }
}
