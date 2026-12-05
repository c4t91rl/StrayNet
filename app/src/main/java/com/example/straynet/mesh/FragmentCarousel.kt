package com.example.straynet.mesh

import com.example.straynet.crypto.StrayCrypto
import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode
import com.example.straynet.model.StatusCode

object FragmentCarousel {

    data class ChunkedMessage(
        val frames: List<Frame22B>,
        val totalFrags: Int
    )

    /**
     * Chunks a text string (up to ~68 UTF-8 bytes) into 1..8 22-byte frames
     */
    fun encodeTextMessage(
        text: String,
        signer1: Int,
        msgSeq: Int,
        kAuth: ByteArray,
        kEnc: ByteArray,
        critSos: Boolean = false,
        ttl: Int = 120
    ): ChunkedMessage {
        val rawUtf8 = text.toByteArray(Charsets.UTF_8)
        val maxTextBytes = 68
        val textBytes = if (rawUtf8.size > maxTextBytes) rawUtf8.copyOf(maxTextBytes) else rawUtf8
        val textLen = textBytes.size

        // Calculate total fragments needed (1..8)
        val totalFrags = if (textLen <= 8) {
            1
        } else {
            minOf(8, 1 + (textLen - 8 + 11) / 12)
        }

        // Total ciphertext bytes across all fragments
        val totalCiphertextLen = (totalFrags - 1) * 12 + 8
        val fullPlaintext = ByteArray(totalCiphertextLen)
        System.arraycopy(textBytes, 0, fullPlaintext, 0, minOf(textLen, totalCiphertextLen))

        val fullCiphertext = ByteArray(totalCiphertextLen)
        val frames = mutableListOf<Frame22B>()

        // First pass: encrypt all chunks into fullCiphertext
        for (i in 0 until totalFrags) {
            val isLast = (i == totalFrags - 1)
            val chunkLen = if (isLast) 8 else 12
            val offset = i * 12

            val plainChunk = fullPlaintext.copyOfRange(offset, offset + chunkLen)
            val encChunk = StrayCrypto.cipherFragmentPayload(kEnc, signer1, msgSeq, i, plainChunk)
            System.arraycopy(encChunk, 0, fullCiphertext, offset, chunkLen)
        }

        // Compute HMAC tag over fullCiphertext
        val currentT = StrayCrypto.getCurrentT()
        val hmac4 = StrayCrypto.computeFragmentFullTextHmac4Bytes(kAuth, currentT, msgSeq, fullCiphertext)

        // Second pass: construct 12-byte payload frames
        for (i in 0 until totalFrags) {
            val isLast = (i == totalFrags - 1)
            val chunkLen = if (isLast) 8 else 12
            val offset = i * 12

            val fragPayload = ByteArray(12)
            System.arraycopy(fullCiphertext, offset, fragPayload, 0, chunkLen)

            if (isLast) {
                // Bytes 8..11 of last fragment contain 4-byte HMAC tag
                System.arraycopy(hmac4, 0, fragPayload, 8, 4)
            }

            val frame = Frame22B(
                packetMode = PacketMode.FRAGMENT_TEXT,
                critSos = critSos,
                isMoving = false,
                hopCount = 0,
                statusCode = StatusCode.BEZPIECZNY,
                batteryNibble = 15,
                signer1 = signer1,
                msgSeq = msgSeq,
                ttl = ttl,
                fragIndex = i,
                totalFrags = totalFrags,
                payload12B = fragPayload
            )
            frames.add(frame)
        }

        return ChunkedMessage(frames, totalFrags)
    }

    /**
     * Assembles collected fragment frames into full text message
     */
    class FragmentAssembler(
        val signer1: Int,
        val msgSeq: Int,
        val totalFrags: Int
    ) {
        private val fragments = HashMap<Int, ByteArray>()

        fun addFrame(frame: Frame22B): Boolean {
            if (frame.packetMode != PacketMode.FRAGMENT_TEXT) return false
            if (frame.signer1 != signer1 || frame.msgSeq != msgSeq) return false

            fragments[frame.fragIndex] = frame.payload12B
            return fragments.size == totalFrags
        }

        fun assembleText(kAuth: ByteArray, kEnc: ByteArray): String? {
            if (fragments.size < totalFrags) return null

            val totalCiphertextLen = (totalFrags - 1) * 12 + 8
            val fullCiphertext = ByteArray(totalCiphertextLen)

            // Reconstruct fullCiphertext from fragments
            for (i in 0 until totalFrags) {
                val payload = fragments[i] ?: return null
                val chunkLen = if (i == totalFrags - 1) 8 else 12
                val offset = i * 12
                System.arraycopy(payload, 0, fullCiphertext, offset, chunkLen)
            }

            // Extract HMAC tag from last fragment (bytes 8..11)
            val lastPayload = fragments[totalFrags - 1] ?: return null
            val storedTag = lastPayload.copyOfRange(8, 12)

            val currentT = StrayCrypto.getCurrentT()
            var verified = false
            for (tOffset in listOf(0L, -1L, 1L)) {
                val expectedTag = StrayCrypto.computeFragmentFullTextHmac4Bytes(
                    kAuth, currentT + tOffset, msgSeq, fullCiphertext
                )
                if (expectedTag.contentEquals(storedTag)) {
                    verified = true
                    break
                }
            }

            if (!verified) return null

            // Decrypt fragments
            val fullPlaintext = ByteArray(totalCiphertextLen)
            for (i in 0 until totalFrags) {
                val chunkLen = if (i == totalFrags - 1) 8 else 12
                val offset = i * 12
                val encChunk = fullCiphertext.copyOfRange(offset, offset + chunkLen)
                val plainChunk = StrayCrypto.cipherFragmentPayload(kEnc, signer1, msgSeq, i, encChunk)
                System.arraycopy(plainChunk, 0, fullPlaintext, offset, chunkLen)
            }

            // Convert to string and trim trailing null bytes
            var endLen = fullPlaintext.size
            while (endLen > 0 && fullPlaintext[endLen - 1] == 0.toByte()) {
                endLen--
            }

            return String(fullPlaintext, 0, endLen, Charsets.UTF_8)
        }
    }
}
