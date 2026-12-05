package com.meow.straynet.mesh

import com.meow.straynet.crypto.AesCtrCipher
import com.meow.straynet.crypto.AuthTag
import com.meow.straynet.crypto.RollingTimeWindow
import com.meow.straynet.protocol.FragmentFrame

/**
 * Reassembles the 22B Fragment Carousel (spec section 3.3 / 2.2): collects 1..8
 * fragments keyed by (Signer_1, Msg_Seq), regardless of arrival order, decrypts the
 * concatenated ciphertext with K_enc, and verifies the trailing HMAC digest.
 */
class FragmentReassembler {

    private data class MessageKey(val signer1: Int, val msgSeq: Int)

    private val inProgress = mutableMapOf<MessageKey, MutableMap<Int, ByteArray>>()

    sealed interface AddResult {
        data object AwaitingMoreFragments : AddResult
        data class Complete(val plaintext: ByteArray) : AddResult
        data object AuthFailed : AddResult
    }

    fun addFragment(frame: FragmentFrame, kAuth: ByteArray, kEnc: ByteArray): AddResult {
        val key = MessageKey(frame.signer1, frame.msgSeq)
        val fragments = inProgress.getOrPut(key) { mutableMapOf() }
        fragments[frame.fragIndex] = frame.payload

        if (fragments.size < frame.totalFrags) return AddResult.AwaitingMoreFragments
        if ((0 until frame.totalFrags).any { it !in fragments }) return AddResult.AwaitingMoreFragments

        val lastPayload = fragments[frame.totalFrags - 1]!!
        val digestFromWire = lastPayload.copyOfRange(8, 12)

        val cipherParts = (0 until frame.totalFrags).map { idx ->
            val raw = fragments[idx]!!
            if (idx == frame.totalFrags - 1) raw.copyOfRange(0, 8) else raw
        }
        val fullCiphertext = cipherParts.reduce { acc, bytes -> acc + bytes }

        val candidateWindows = RollingTimeWindow.candidateWindows()
        val authOk = AuthTag.verifyFragmentDigest(
            kAuth, candidateWindows, frame.msgSeq, fullCiphertext, digestFromWire,
        )
        inProgress.remove(key)
        if (!authOk) return AddResult.AuthFailed

        val paddedPlaintext = (0 until frame.totalFrags).fold(ByteArray(0)) { acc, idx ->
            val start = idx * 12
            val iv = AesCtrCipher.buildIv(frame.signer1, frame.msgSeq, idx)
            val chunkCipher = fullCiphertext.copyOfRange(
                start,
                minOf(start + 12, fullCiphertext.size),
            )
            acc + AesCtrCipher.transform(kEnc, iv, chunkCipher)
        }
        // The sender zero-pads every fragment slot to a fixed capacity (see
        // TextFragmentEncoder); trim that trailing padding back off here.
        val trimmed = paddedPlaintext.copyOf(
            paddedPlaintext.indexOfLast { it != 0.toByte() } + 1
        )
        return AddResult.Complete(trimmed)
    }
}
