package com.meow.straynet.mesh

import com.meow.straynet.crypto.AesCtrCipher
import com.meow.straynet.crypto.AuthTag
import com.meow.straynet.crypto.RollingTimeWindow
import com.meow.straynet.protocol.FragmentFrame

/**
 * Reassembles the 22B Fragment Carousel (spec section 3.3 / 2.2): collects 1..8
 * fragments keyed by (Signer_1, Msg_Seq), regardless of arrival order, decrypts the
 * concatenated ciphertext with K_enc, and verifies the trailing HMAC digest.
 *
 * Collection is deliberately independent of which key eventually decrypts the result (see
 * [collect]/[tryDecrypt] below): a receiver can't tell, just from the wire bytes, whether a
 * text carousel is a broadcast to the whole family (shared K_rodzina) or a direct message meant
 * for exactly one other device (a per-pair X25519-derived key, spec extension for "wyślij
 * prywatnie") — so it must gather the full ciphertext once, then try candidate keys against it.
 */
class FragmentReassembler {

    private data class MessageKey(val signer1: Int, val msgSeq: Int)

    private val inProgress = mutableMapOf<MessageKey, MutableMap<Int, ByteArray>>()

    /** Fully reassembled ciphertext for one (Signer_1, Msg_Seq), not yet verified/decrypted. */
    data class Reassembled(val signer1: Int, val msgSeq: Int, val fullCiphertext: ByteArray, val digestFromWire: ByteArray)

    sealed interface CollectResult {
        data object AwaitingMoreFragments : CollectResult
        data class Ready(val reassembled: Reassembled) : CollectResult
    }

    sealed interface AddResult {
        data object AwaitingMoreFragments : AddResult
        data class Complete(val plaintext: ByteArray) : AddResult
        data object AuthFailed : AddResult
    }

    /** Pure fragment collection: no key material needed, so callers can try several candidate
     * keys (group key, then per-contact direct-message keys) against the same result. */
    fun collect(frame: FragmentFrame): CollectResult {
        val key = MessageKey(frame.signer1, frame.msgSeq)
        val fragments = inProgress.getOrPut(key) { mutableMapOf() }
        fragments[frame.fragIndex] = frame.payload

        if (fragments.size < frame.totalFrags) return CollectResult.AwaitingMoreFragments
        if ((0 until frame.totalFrags).any { it !in fragments }) return CollectResult.AwaitingMoreFragments

        val lastPayload = fragments[frame.totalFrags - 1]!!
        val digestFromWire = lastPayload.copyOfRange(8, 12)
        val cipherParts = (0 until frame.totalFrags).map { idx ->
            val raw = fragments[idx]!!
            if (idx == frame.totalFrags - 1) raw.copyOfRange(0, 8) else raw
        }
        val fullCiphertext = cipherParts.reduce { acc, bytes -> acc + bytes }
        inProgress.remove(key)
        return CollectResult.Ready(Reassembled(frame.signer1, frame.msgSeq, fullCiphertext, digestFromWire))
    }

    /** Convenience single-key API (used wherever there's only ever one applicable key, e.g. a
     * family-wide broadcast or tests): collects, then immediately verifies+decrypts with [kAuth]/[kEnc]. */
    fun addFragment(frame: FragmentFrame, kAuth: ByteArray, kEnc: ByteArray): AddResult =
        when (val result = collect(frame)) {
            CollectResult.AwaitingMoreFragments -> AddResult.AwaitingMoreFragments
            is CollectResult.Ready -> {
                val plaintext = tryDecrypt(kAuth, kEnc, result.reassembled)
                if (plaintext != null) AddResult.Complete(plaintext) else AddResult.AuthFailed
            }
        }

    companion object {
        /**
         * Verifies [reassembled]'s trailing HMAC digest with [kAuth] and, if it checks out,
         * decrypts+un-pads the plaintext with [kEnc]. Returns null (never throws) on a mismatch,
         * so a caller can cheaply try several candidate keys against the same ciphertext in a row.
         */
        fun tryDecrypt(kAuth: ByteArray, kEnc: ByteArray, reassembled: Reassembled): ByteArray? {
            val candidateWindows = RollingTimeWindow.candidateWindows()
            val authOk = AuthTag.verifyFragmentDigest(
                kAuth, candidateWindows, reassembled.msgSeq, reassembled.fullCiphertext, reassembled.digestFromWire,
            )
            if (!authOk) return null

            val totalFrags = (reassembled.fullCiphertext.size - 8) / 12 + 1
            val paddedPlaintext = (0 until totalFrags).fold(ByteArray(0)) { acc, idx ->
                val start = idx * 12
                val iv = AesCtrCipher.buildIv(reassembled.signer1, reassembled.msgSeq, idx)
                val chunkCipher = reassembled.fullCiphertext.copyOfRange(
                    start,
                    minOf(start + 12, reassembled.fullCiphertext.size),
                )
                acc + AesCtrCipher.transform(kEnc, iv, chunkCipher)
            }
            // The sender zero-pads every fragment slot to a fixed capacity (see
            // TextFragmentEncoder); trim that trailing padding back off here.
            val lastNonZero = paddedPlaintext.indexOfLast { it != 0.toByte() }
            return paddedPlaintext.copyOf(lastNonZero + 1)
        }
    }
}
