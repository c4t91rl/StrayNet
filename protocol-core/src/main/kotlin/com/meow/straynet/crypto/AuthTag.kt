package com.meow.straynet.crypto

import com.meow.straynet.protocol.ByteUtils
import com.meow.straynet.protocol.StatusCode

/**
 * Computes and verifies the 8-byte [Auth_Tag] / 4-byte fragment-digest fields
 * described in spec sections 3.2, 3.3 and 4.3. Routing metadata (Flags/Hop_Count,
 * Battery_Nibble, TTL, Anchor_Hash in mode 00) is intentionally excluded from the
 * MAC input so relays can mutate it without invalidating the signature.
 */
object AuthTag {
    private const val STATUS_TAG_LEN = 8
    private const val FRAGMENT_DIGEST_LEN = 4

    fun computeStatus(
        kAuth: ByteArray,
        window: Long,
        statusCode: StatusCode,
        msgSeq: Int,
        locationBytes: ByteArray,
    ): ByteArray {
        val tBytes = RollingTimeWindow.windowBytes(window)
        val statusByte = byteArrayOf(statusCode.nibble.toByte())
        val seqBytes = uint16(msgSeq)
        val full = HmacUtil.hmacSha256(kAuth, tBytes, statusByte, seqBytes, locationBytes)
        return full.copyOf(STATUS_TAG_LEN)
    }

    fun verifyStatus(
        kAuth: ByteArray,
        candidateWindows: List<Long>,
        statusCode: StatusCode,
        msgSeq: Int,
        locationBytes: ByteArray,
        receivedTag: ByteArray,
    ): Boolean = candidateWindows.any { window ->
        HmacUtil.truncatedEquals(
            computeStatus(kAuth, window, statusCode, msgSeq, locationBytes),
            receivedTag,
        )
    }

    fun computeAck(kAuth: ByteArray, window: Long, targetMsgSeq: Int): ByteArray {
        val tBytes = RollingTimeWindow.windowBytes(window)
        val prefix = "ACK".toByteArray(Charsets.US_ASCII)
        val targetSeqBytes = uint16(targetMsgSeq)
        val full = HmacUtil.hmacSha256(kAuth, prefix, tBytes, targetSeqBytes)
        return full.copyOf(STATUS_TAG_LEN)
    }

    fun verifyAck(
        kAuth: ByteArray,
        candidateWindows: List<Long>,
        targetMsgSeq: Int,
        receivedTag: ByteArray,
    ): Boolean = candidateWindows.any { window ->
        HmacUtil.truncatedEquals(computeAck(kAuth, window, targetMsgSeq), receivedTag)
    }

    fun computeFragmentDigest(
        kAuth: ByteArray,
        window: Long,
        msgSeq: Int,
        fullCiphertext: ByteArray,
    ): ByteArray {
        val tBytes = RollingTimeWindow.windowBytes(window)
        val seqBytes = uint16(msgSeq)
        val full = HmacUtil.hmacSha256(kAuth, tBytes, seqBytes, fullCiphertext)
        return full.copyOf(FRAGMENT_DIGEST_LEN)
    }

    fun verifyFragmentDigest(
        kAuth: ByteArray,
        candidateWindows: List<Long>,
        msgSeq: Int,
        fullCiphertext: ByteArray,
        receivedDigest: ByteArray,
    ): Boolean = candidateWindows.any { window ->
        HmacUtil.truncatedEquals(
            computeFragmentDigest(kAuth, window, msgSeq, fullCiphertext),
            receivedDigest,
        )
    }

    private fun uint16(value: Int): ByteArray =
        ByteArray(2).also { ByteUtils.writeUInt16(it, 0, value) }
}
