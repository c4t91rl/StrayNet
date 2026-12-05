package com.meow.straynet.mesh

import com.meow.straynet.crypto.AesCtrCipher
import com.meow.straynet.crypto.AuthTag
import com.meow.straynet.protocol.FragmentFrame

/**
 * Splits an encrypted text message into 1..8 Fragment-Carousel frames (spec 2.2 / 3.3):
 * 12 ciphertext bytes per fragment, except the last fragment which carries only 8
 * ciphertext bytes plus a trailing 4-byte whole-message HMAC digest.
 */
object TextFragmentEncoder {
    private const val BYTES_PER_FRAGMENT = 12
    private const val DIGEST_LEN = 4
    private const val LAST_FRAGMENT_CIPHER_BYTES = BYTES_PER_FRAGMENT - DIGEST_LEN
    const val MAX_FRAGMENTS = 8

    /** Max plaintext bytes (UTF-8) that fit in [fragmentCount] fragments (stream cipher: 1:1 length). */
    fun maxPlaintextBytes(fragmentCount: Int): Int {
        require(fragmentCount in 1..MAX_FRAGMENTS)
        return if (fragmentCount == 1) LAST_FRAGMENT_CIPHER_BYTES
        else (fragmentCount - 1) * BYTES_PER_FRAGMENT + LAST_FRAGMENT_CIPHER_BYTES
    }

    fun fragmentCountFor(plaintextLength: Int): Int {
        for (n in 1..MAX_FRAGMENTS) if (plaintextLength <= maxPlaintextBytes(n)) return n
        throw IllegalArgumentException(
            "Message too long: max ${maxPlaintextBytes(MAX_FRAGMENTS)} bytes, got $plaintextLength"
        )
    }

    fun encode(
        plaintextUtf8: ByteArray,
        kAuth: ByteArray,
        kEnc: ByteArray,
        signer1: Int,
        msgSeq: Int,
        ttlMinutes: Int,
        window: Long,
        critSos: Boolean = false,
        hopCount: Int = 0,
    ): List<FragmentFrame> {
        val totalFrags = fragmentCountFor(plaintextUtf8.size)

        // Every fragment slot (12B, or 8B of ciphertext in the last one) is always filled to
        // capacity with zero-padding, so both sides agree on a fixed Full_Ciphertext length
        // for the whole-message HMAC digest. Trailing zero bytes are trimmed back off after
        // decryption on the receiving end (see FragmentReassembler).
        val paddedLength = maxPlaintextBytes(totalFrags)
        val paddedPlaintext = plaintextUtf8.copyOf(paddedLength)

        val cipherChunks = (0 until totalFrags).map { idx ->
            val start = idx * BYTES_PER_FRAGMENT
            val end = minOf(start + BYTES_PER_FRAGMENT, paddedLength)
            val chunkPlain = paddedPlaintext.copyOfRange(start, end)
            val iv = AesCtrCipher.buildIv(signer1, msgSeq, idx)
            AesCtrCipher.transform(kEnc, iv, chunkPlain)
        }
        val fullCiphertext = cipherChunks.reduce { acc, bytes -> acc + bytes }
        val digest = AuthTag.computeFragmentDigest(kAuth, window, msgSeq, fullCiphertext)

        return cipherChunks.mapIndexed { idx, chunk ->
            val payload = ByteArray(BYTES_PER_FRAGMENT)
            if (idx == totalFrags - 1) {
                System.arraycopy(chunk, 0, payload, 0, chunk.size)
                System.arraycopy(digest, 0, payload, LAST_FRAGMENT_CIPHER_BYTES, DIGEST_LEN)
            } else {
                System.arraycopy(chunk, 0, payload, 0, BYTES_PER_FRAGMENT)
            }
            FragmentFrame(
                critSos = critSos,
                hopCount = hopCount,
                fragIndex = idx,
                totalFrags = totalFrags,
                signer1 = signer1,
                msgSeq = msgSeq,
                ttlMinutes = ttlMinutes,
                payload = payload,
            )
        }
    }
}
