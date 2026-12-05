package com.meow.straynet.crypto

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** RFC 5869 HKDF built on HMAC-SHA256, used to derive K_auth / K_enc from K_rodzina. */
object HkdfSha256 {
    private const val ALGO = "HmacSHA256"
    private const val HASH_LEN = 32

    fun deriveKey(ikm: ByteArray, info: String, outputLengthBytes: Int, salt: ByteArray = ByteArray(HASH_LEN)): ByteArray {
        val prk = extract(salt, ikm)
        return expand(prk, info.toByteArray(Charsets.UTF_8), outputLengthBytes)
    }

    private fun extract(salt: ByteArray, ikm: ByteArray): ByteArray = hmac(salt, ikm)

    private fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        val n = (length + HASH_LEN - 1) / HASH_LEN
        require(n <= 255) { "HKDF output too long" }
        var previous = ByteArray(0)
        val output = ByteArray(n * HASH_LEN)
        for (i in 1..n) {
            val mac = Mac.getInstance(ALGO)
            mac.init(SecretKeySpec(prk, ALGO))
            mac.update(previous)
            mac.update(info)
            mac.update(i.toByte())
            previous = mac.doFinal()
            System.arraycopy(previous, 0, output, (i - 1) * HASH_LEN, HASH_LEN)
        }
        return output.copyOf(length)
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(ALGO)
        mac.init(SecretKeySpec(if (key.isEmpty()) ByteArray(HASH_LEN) else key, ALGO))
        return mac.doFinal(data)
    }
}
