package com.meow.straynet.mesh

import com.meow.straynet.crypto.Ed25519Util
import com.meow.straynet.protocol.FragmentFrame

/**
 * Chunks/reassembles a raw 64-byte Ed25519 signature over the existing connectionless
 * Fragment Carousel transport (Packet_Mode 11), using FragmentFrame.isOfficialSignature=true
 * so receivers route these chunks here instead of into the AES-decrypting text
 * [FragmentReassembler] (see spec section 4.5 and OfficialCryptoPayload doc).
 *
 * 64 bytes / 12 bytes-per-fragment-payload = 6 fragments (5 full + 1 padded with 4 bytes of
 * signature + 8 zero-padding bytes). Unlike text, the plaintext length is always exactly 64
 * bytes, so reassembly needs no zero-trim heuristic.
 */
object OfficialSignatureCodec {
    private const val PAYLOAD_CAPACITY = 12
    val TOTAL_FRAGS = (Ed25519Util.SIGNATURE_LENGTH + PAYLOAD_CAPACITY - 1) / PAYLOAD_CAPACITY

    fun encode(
        signature: ByteArray,
        signer1: Int,
        msgSeq: Int,
        ttlMinutes: Int,
        hopCount: Int = 0,
        critSos: Boolean = false,
    ): List<FragmentFrame> {
        require(signature.size == Ed25519Util.SIGNATURE_LENGTH)
        val padded = signature.copyOf(TOTAL_FRAGS * PAYLOAD_CAPACITY)
        return (0 until TOTAL_FRAGS).map { idx ->
            val start = idx * PAYLOAD_CAPACITY
            FragmentFrame(
                critSos = critSos,
                hopCount = hopCount,
                fragIndex = idx,
                totalFrags = TOTAL_FRAGS,
                signer1 = signer1,
                msgSeq = msgSeq,
                ttlMinutes = ttlMinutes,
                payload = padded.copyOfRange(start, start + PAYLOAD_CAPACITY),
                isOfficialSignature = true,
            )
        }
    }

    /** Reassembles raw Ed25519 signature fragments keyed by (Signer_1, Msg_Seq). */
    class RawSignatureReassembler {
        private data class MessageKey(val signer1: Int, val msgSeq: Int)

        private val inProgress = mutableMapOf<MessageKey, MutableMap<Int, ByteArray>>()

        fun addFragment(frame: FragmentFrame): ByteArray? {
            require(frame.isOfficialSignature)
            val key = MessageKey(frame.signer1, frame.msgSeq)
            val fragments = inProgress.getOrPut(key) { mutableMapOf() }
            fragments[frame.fragIndex] = frame.payload

            if (fragments.size < frame.totalFrags) return null
            if ((0 until frame.totalFrags).any { it !in fragments }) return null

            val full = (0 until frame.totalFrags).fold(ByteArray(0)) { acc, idx -> acc + fragments[idx]!! }
            inProgress.remove(key)
            return full.copyOf(Ed25519Util.SIGNATURE_LENGTH)
        }
    }
}
