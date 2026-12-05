package com.meow.straynet.crypto

import com.meow.straynet.protocol.ByteUtils
import com.meow.straynet.protocol.StatusCode
import java.security.MessageDigest

/**
 * OFFICIAL_CRYPTO (Packet_Mode 10, spec section 4.5) signs a status frame with crisis-command
 * Ed25519, but a 64-byte signature cannot fit the frame's 8-byte Auth_Tag slot. StrayNet's fix:
 *
 * 1. The status frame's Auth_Tag carries an 8-byte *linking digest* =
 *    SHA-256(signedPayload || signature)[0..8] — it only binds the header to its signature,
 *    it is NOT itself a MAC/signature.
 * 2. The real 64-byte Ed25519 signature rides separately as 6 Fragment-Carousel chunks
 *    (Packet_Mode 11) sharing the same (Signer_1, Msg_Seq), flagged via
 *    FragmentFrame.isOfficialSignature (see [com.meow.straynet.mesh.OfficialSignatureCodec]).
 *
 * The canonical signed payload mirrors spec 4.3's principle of excluding mutable routing
 * fields (Flags/Hop_Count, Battery_Nibble, TTL) from authenticated data.
 */
object OfficialCryptoPayload {
    private const val LINKING_DIGEST_LEN = 8

    fun signedPayload(
        officialAnchorOrIncidentId: Long,
        statusCode: StatusCode,
        msgSeq: Int,
        window: Long,
    ): ByteArray {
        val idBytes = ByteArray(4).also { ByteUtils.writeUInt32(it, 0, officialAnchorOrIncidentId and 0xFFFFFFFFL) }
        val statusByte = byteArrayOf(statusCode.nibble.toByte())
        val seqBytes = ByteArray(2).also { ByteUtils.writeUInt16(it, 0, msgSeq) }
        val tBytes = RollingTimeWindow.windowBytes(window)
        return idBytes + statusByte + seqBytes + tBytes
    }

    fun linkingDigest(signedPayload: ByteArray, signature: ByteArray): ByteArray {
        val sha256 = MessageDigest.getInstance("SHA-256")
        sha256.update(signedPayload)
        sha256.update(signature)
        return sha256.digest().copyOf(LINKING_DIGEST_LEN)
    }

    fun verifyLinkingDigest(signedPayload: ByteArray, signature: ByteArray, receivedDigest: ByteArray): Boolean =
        HmacUtil.truncatedEquals(linkingDigest(signedPayload, signature), receivedDigest)
}
