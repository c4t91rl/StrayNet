package com.meow.straynet.sim

import com.meow.straynet.crypto.AuthTag
import com.meow.straynet.crypto.DirectMessageKeyMaterial
import com.meow.straynet.crypto.FamilyKeyMaterial
import com.meow.straynet.crypto.RollingTimeWindow
import com.meow.straynet.crypto.X25519Util
import com.meow.straynet.mesh.FragmentReassembler
import com.meow.straynet.mesh.TextFragmentEncoder
import com.meow.straynet.protocol.DecodeResult
import com.meow.straynet.protocol.FrameCodec
import com.meow.straynet.protocol.LocationField
import com.meow.straynet.protocol.PacketMode
import com.meow.straynet.protocol.StatusCode
import com.meow.straynet.protocol.StatusFrame
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * No Android device/emulator is available in this environment to physically test two phones
 * talking to each other — these tests simulate the exact same wire bytes and crypto two real
 * StrayNet phones would exchange, using nothing but protocol-core (no Android dependency), and
 * are runnable right now with:
 *
 *     ./gradlew :protocol-core:test --tests "com.meow.straynet.sim.*"
 *
 * They prove end-to-end that the *protocol* itself genuinely works: a status update verifies,
 * a Reverse-ACK verifies, a stranger without the family key is rejected, and a private
 * direct message is unreadable by a third family member who was never given the DM key for it.
 * This cannot catch BLE-radio-specific bugs (range, chipset advertising slots, etc.) — only two
 * real phones can do that — but it does prove the data format, crypto, and addressing are correct.
 */
class TwoDeviceSimulationTest {

    @Test
    fun `device A sends a status and device B verifies it with the shared family key`() {
        val family = FamilyKeyMaterial.random()
        val signerA = 0xAAAA
        val msgSeq = 1
        val window = RollingTimeWindow.currentWindow()

        val locationBytes = LocationField.AnchorHash(0).toBytes()
        val authTag = AuthTag.computeStatus(family.kAuth, window, StatusCode.BEZPIECZNY, msgSeq, locationBytes)
        val frameA = StatusFrame(
            packetMode = PacketMode.STATUS_ANCHOR, critSos = false, isMoving = false, hopCount = 0,
            statusCode = StatusCode.BEZPIECZNY, batteryNibble = 10, signer1 = signerA, msgSeq = msgSeq,
            ttlMinutes = 60, locationRaw = locationBytes, authTag = authTag,
        )
        val onWire = FrameCodec.encodeStatus(frameA)

        // Device B receives the raw bytes exactly as BLE would deliver them.
        val decoded = FrameCodec.decode(onWire) as DecodeResult.StatusOk
        val verified = AuthTag.verifyStatus(
            family.kAuth, RollingTimeWindow.candidateWindows(),
            decoded.frame.statusCode, decoded.frame.msgSeq, decoded.frame.locationRaw, decoded.frame.authTag,
        )
        assertTrue(verified, "Device B should accept Device A's status: same family key")

        // Device B's Reverse-ACK (spec 5.2) back to A.
        val ackTag = AuthTag.computeAck(family.kAuth, window, decoded.frame.msgSeq)
        assertTrue(
            AuthTag.verifyAck(family.kAuth, RollingTimeWindow.candidateWindows(), decoded.frame.msgSeq, ackTag),
            "Device A should accept Device B's ACK for its own Msg_Seq",
        )
    }

    @Test
    fun `a stranger without the family key cannot forge an accepted status`() {
        val family = FamilyKeyMaterial.random()
        val strangersKey = FamilyKeyMaterial.random() // a completely unrelated device/family
        val window = RollingTimeWindow.currentWindow()
        val locationBytes = LocationField.AnchorHash(0).toBytes()

        // The stranger doesn't know `family`, only their own random key — simulating someone
        // trying to inject a fake "BEZPIECZNY" update into a family they were never paired with.
        val forgedTag = AuthTag.computeStatus(strangersKey.kAuth, window, StatusCode.BEZPIECZNY, 1, locationBytes)

        val verified = AuthTag.verifyStatus(
            family.kAuth, RollingTimeWindow.candidateWindows(), StatusCode.BEZPIECZNY, 1, locationBytes, forgedTag,
        )
        assertFalse(verified, "A frame signed with the wrong family key must never verify")
    }

    @Test
    fun `a private direct message is readable by its recipient but not by another family member`() {
        // All three devices are in the same "rodzina" (shared K_rodzina) — proving broadcast
        // family texts, group status, etc. are visible to all three, exactly as intended.
        val family = FamilyKeyMaterial.random()
        val window = RollingTimeWindow.currentWindow()

        val aliceSigner1 = 0x1111
        val aliceDm = X25519Util.generateKeyPair()
        val bobDm = X25519Util.generateKeyPair()
        // Carol is a genuine, fully-paired family member (holds the same K_rodzina as Alice and
        // Bob) but was never given Alice's or Bob's DM public key for *this* direct conversation.
        val carolDm = X25519Util.generateKeyPair()

        // Alice -> Bob, specifically: encrypted with the pairwise key only Alice and Bob can derive.
        val aliceToBobKey = DirectMessageKeyMaterial.fromKeyExchange(aliceDm.privateKey, bobDm.publicKey)
        val plaintext = "Tylko dla Ciebie: jestem bezpieczna, nie mow nikomu gdzie jestem".toByteArray(Charsets.UTF_8)
        val fragments = TextFragmentEncoder.encode(
            plaintextUtf8 = plaintext, kAuth = aliceToBobKey.kAuth, kEnc = aliceToBobKey.kEnc,
            signer1 = aliceSigner1, msgSeq = 42, ttlMinutes = 60, window = window,
        )
        val onWireFragments = fragments.map { FrameCodec.encodeFragment(it) }

        // --- Bob receives all fragments ---
        val bobReassembler = FragmentReassembler()
        var bobReady: FragmentReassembler.CollectResult.Ready? = null
        onWireFragments.forEach { bytes ->
            val frame = (FrameCodec.decode(bytes) as DecodeResult.FragmentOk).frame
            val result = bobReassembler.collect(frame)
            if (result is FragmentReassembler.CollectResult.Ready) bobReady = result
        }
        val bobToAliceKey = DirectMessageKeyMaterial.fromKeyExchange(bobDm.privateKey, aliceDm.publicKey)
        val bobGroupAttempt = FragmentReassembler.tryDecrypt(family.kAuth, family.kEnc, bobReady!!.reassembled)
        val bobPairAttempt = FragmentReassembler.tryDecrypt(bobToAliceKey.kAuth, bobToAliceKey.kEnc, bobReady!!.reassembled)
        assertNull(bobGroupAttempt, "A DM must NOT be decryptable with the shared family key")
        assertEquals(String(plaintext, Charsets.UTF_8), String(bobPairAttempt!!, Charsets.UTF_8))

        // --- Carol receives the exact same fragments (e.g. relayed through the mesh) ---
        val carolReassembler = FragmentReassembler()
        var carolReady: FragmentReassembler.CollectResult.Ready? = null
        onWireFragments.forEach { bytes ->
            val frame = (FrameCodec.decode(bytes) as DecodeResult.FragmentOk).frame
            val result = carolReassembler.collect(frame)
            if (result is FragmentReassembler.CollectResult.Ready) carolReady = result
        }
        val carolGroupAttempt = FragmentReassembler.tryDecrypt(family.kAuth, family.kEnc, carolReady!!.reassembled)
        // Carol only knows her own DM private key; she was never given Alice's/Bob's DM public
        // keys for this specific conversation, so she can't derive their pairwise key either.
        val carolGuessAtAliceBobKey = DirectMessageKeyMaterial.fromKeyExchange(carolDm.privateKey, bobDm.publicKey)
        val carolPairAttempt = FragmentReassembler.tryDecrypt(
            carolGuessAtAliceBobKey.kAuth, carolGuessAtAliceBobKey.kEnc, carolReady!!.reassembled,
        )
        assertNull(carolGroupAttempt, "Carol must not read a DM using the shared family key")
        assertNull(carolPairAttempt, "Carol must not be able to derive Alice and Bob's pairwise key")
    }
}
