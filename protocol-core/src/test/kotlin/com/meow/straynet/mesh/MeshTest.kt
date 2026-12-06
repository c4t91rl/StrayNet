package com.meow.straynet.mesh

import com.meow.straynet.crypto.Ed25519Util
import com.meow.straynet.crypto.FamilyKeyMaterial
import com.meow.straynet.crypto.OfficialCryptoPayload
import com.meow.straynet.crypto.RollingTimeWindow
import com.meow.straynet.protocol.DecodeResult
import com.meow.straynet.protocol.FrameCodec
import com.meow.straynet.protocol.FragmentFrame
import com.meow.straynet.protocol.LocationField
import com.meow.straynet.protocol.PacketMode
import com.meow.straynet.protocol.StatusCode
import com.meow.straynet.protocol.StatusFrame
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class SeenCacheTest {
    @Test
    fun `second observation of same key is a duplicate`() {
        val cache = SeenCache(capacity = 4)
        val key = CacheKey.Status(1, 2, 0, 0)
        assertTrue(cache.observe(key))
        assertTrue(!cache.observe(key))
    }

    @Test
    fun `capacity evicts oldest entries`() {
        val cache = SeenCache(capacity = 2)
        cache.observe(CacheKey.Status(1, 1, 0, 0))
        cache.observe(CacheKey.Status(2, 2, 0, 0))
        cache.observe(CacheKey.Status(3, 3, 0, 0)) // evicts the first
        assertTrue(cache.observe(CacheKey.Status(1, 1, 0, 0))) // no longer "seen"
    }
}

class MeshRelayTest {
    private fun sampleStatusBytes(hopCount: Int = 0, ttl: Int = 60): ByteArray {
        val frame = StatusFrame(
            packetMode = PacketMode.STATUS_ANCHOR,
            critSos = false,
            isMoving = false,
            hopCount = hopCount,
            statusCode = StatusCode.BEZPIECZNY,
            batteryNibble = 10,
            signer1 = 0x1111,
            msgSeq = 1,
            ttlMinutes = ttl,
            locationRaw = LocationField.AnchorHash(0).toBytes(),
            authTag = ByteArray(8),
        )
        return FrameCodec.encodeStatus(frame)
    }

    @Test
    fun `duplicate frame is dropped on second relay pass`() {
        val relay = MeshRelay(SeenCache())
        val bytes = sampleStatusBytes()
        val first = relay.process(bytes, meshRelayEnabled = true)
        val second = relay.process(bytes, meshRelayEnabled = true)
        assertTrue(first is RelayOutcome.Accepted)
        assertEquals(RelayOutcome.Duplicate, second)
    }

    @Test
    fun `relay increments hop count and keeps crc valid`() {
        val relay = MeshRelay(SeenCache(), random = Random(0))
        val outcome = relay.process(sampleStatusBytes(hopCount = 2), meshRelayEnabled = true) as RelayOutcome.Accepted
        val plan = outcome.rebroadcast!!
        val decoded = FrameCodec.decode(plan.frameBytes) as DecodeResult.StatusOk
        assertEquals(3, decoded.frame.hopCount)
        assertTrue(plan.jitterMillis in 50..250)
    }

    @Test
    fun `relay disabled never rebroadcasts`() {
        val relay = MeshRelay(SeenCache())
        val outcome = relay.process(sampleStatusBytes(), meshRelayEnabled = false) as RelayOutcome.Accepted
        assertEquals(null, outcome.rebroadcast)
    }

    @Test
    fun `hop count at 15 is not relayed further`() {
        val relay = MeshRelay(SeenCache())
        val outcome = relay.process(sampleStatusBytes(hopCount = 15), meshRelayEnabled = true) as RelayOutcome.Accepted
        assertEquals(null, outcome.rebroadcast)
    }

    @Test
    fun `corrupted crc is dropped before cache lookup`() {
        val relay = MeshRelay(SeenCache())
        val bytes = sampleStatusBytes()
        bytes[21] = (bytes[21] + 1).toByte()
        assertEquals(RelayOutcome.Dropped, relay.process(bytes, meshRelayEnabled = true))
    }
}

class TextFragmentRoundTripTest {
    @Test
    fun `encode and reassemble short message`() {
        val material = FamilyKeyMaterial.random()
        val window = RollingTimeWindow.currentWindow()
        val plaintext = "SOS, jestem pod gruzami!".toByteArray(Charsets.UTF_8)

        val fragments = TextFragmentEncoder.encode(
            plaintextUtf8 = plaintext,
            kAuth = material.kAuth,
            kEnc = material.kEnc,
            signer1 = 0xBEEF,
            msgSeq = 99,
            ttlMinutes = 60,
            window = window,
        )
        assertTrue(fragments.size in 1..8)

        val reassembler = FragmentReassembler()
        var result: FragmentReassembler.AddResult? = null
        for (fragment in fragments.shuffled(Random(42))) {
            result = reassembler.addFragment(fragment, material.kAuth, material.kEnc)
        }
        assertTrue(result is FragmentReassembler.AddResult.Complete)
        assertArrayEquals(plaintext, (result as FragmentReassembler.AddResult.Complete).plaintext)
    }

    @Test
    fun `wire round trip through FrameCodec preserves fragments`() {
        val material = FamilyKeyMaterial.random()
        val window = RollingTimeWindow.currentWindow()
        val plaintext = "Pomoc!".toByteArray(Charsets.UTF_8)
        val fragments = TextFragmentEncoder.encode(
            plaintextUtf8 = plaintext, kAuth = material.kAuth, kEnc = material.kEnc,
            signer1 = 1, msgSeq = 1, ttlMinutes = 10, window = window,
        )
        val decodedFragments: List<FragmentFrame> = fragments.map {
            val bytes = FrameCodec.encodeFragment(it)
            (FrameCodec.decode(bytes) as DecodeResult.FragmentOk).frame
        }
        val reassembler = FragmentReassembler()
        var result: FragmentReassembler.AddResult? = null
        decodedFragments.forEach { result = reassembler.addFragment(it, material.kAuth, material.kEnc) }
        assertArrayEquals(plaintext, (result as FragmentReassembler.AddResult.Complete).plaintext)
    }
}

class QrPairingUriTest {
    @Test
    fun `build then parse round trip`() {
        val kFamily = ByteArray(16) { (it * 7).toByte() }
        val uri = QrPairingUri.build(kFamily, signer1 = 0xBEEF, displayName = "Mama Zosia")
        val payload = QrPairingUri.parse(uri)!!
        assertArrayEquals(kFamily, QrPairingUri.kFamilyBytes(payload))
        assertEquals(0xBEEF, QrPairingUri.signer1(payload))
        assertEquals("Mama Zosia", payload.displayName)
        assertEquals(null, QrPairingUri.dmPublicKeyBytes(payload))
    }

    @Test
    fun `round trip also carries the X25519 direct-message public key`() {
        val kFamily = ByteArray(16) { (it * 7).toByte() }
        val dmPublicKey = com.meow.straynet.crypto.X25519Util.generateKeyPair().publicKey
        val uri = QrPairingUri.build(kFamily, signer1 = 0xBEEF, displayName = "Mama Zosia", dmPublicKey = dmPublicKey)
        val payload = QrPairingUri.parse(uri)!!
        assertArrayEquals(dmPublicKey, QrPairingUri.dmPublicKeyBytes(payload))
    }

    @Test
    fun `rejects non-straynet uri`() {
        assertEquals(null, QrPairingUri.parse("https://example.com"))
    }
}


class OfficialSignatureCarouselTest {
    @Test
    fun `signature splits into six fragments and reassembles exactly`() {
        val keyPair = Ed25519Util.generateKeyPair()
        val window = RollingTimeWindow.currentWindow()
        val payload = OfficialCryptoPayload.signedPayload(
            officialAnchorOrIncidentId = 7L,
            statusCode = StatusCode.OFFICIAL_ALERT,
            msgSeq = 55,
            window = window,
        )
        val signature = Ed25519Util.sign(payload, keyPair.privateKeySeed)

        val fragments = OfficialSignatureCodec.encode(
            signature = signature, signer1 = 0x1234, msgSeq = 55, ttlMinutes = 60,
        )
        assertEquals(OfficialSignatureCodec.TOTAL_FRAGS, fragments.size)
        assertTrue(fragments.all { it.isOfficialSignature })

        val decodedFragments = fragments.map {
            val bytes = FrameCodec.encodeFragment(it)
            (FrameCodec.decode(bytes) as DecodeResult.FragmentOk).frame
        }
        assertTrue(decodedFragments.all { it.isOfficialSignature })

        val reassembler = OfficialSignatureCodec.RawSignatureReassembler()
        var recovered: ByteArray? = null
        for (fragment in decodedFragments.shuffled(Random(7))) {
            reassembler.addFragment(fragment)?.let { recovered = it }
        }
        assertArrayEquals(signature, recovered)
        assertTrue(Ed25519Util.verify(payload, recovered!!, keyPair.publicKey))
    }

    @Test
    fun `ordinary text fragments are never mistaken for official signature chunks`() {
        val material = FamilyKeyMaterial.random()
        val window = RollingTimeWindow.currentWindow()
        val fragments = TextFragmentEncoder.encode(
            plaintextUtf8 = "Jestem bezpieczny".toByteArray(Charsets.UTF_8),
            kAuth = material.kAuth, kEnc = material.kEnc,
            signer1 = 1, msgSeq = 1, ttlMinutes = 10, window = window,
        )
        assertFalse(fragments.any { it.isOfficialSignature })
    }
}
