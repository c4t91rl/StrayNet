package com.example.straynet.crypto

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object StrayCrypto {

    fun generateDeviceUuid(): String {
        return UUID.randomUUID().toString()
    }

    fun deriveSigner1(deviceUuid: String): Int {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(deviceUuid.toByteArray(Charsets.UTF_8))
        val buffer = ByteBuffer.wrap(hash).order(ByteOrder.BIG_ENDIAN)
        return buffer.short.toInt() and 0xFFFF
    }

    fun generateFamilyKeyHex(): String {
        val randomBytes = ByteArray(16)
        SecureRandom().nextBytes(randomBytes)
        return randomBytes.joinToString("") { "%02x".format(it) }
    }

    fun hexToBytes(hex: String): ByteArray {
        val len = hex.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(hex[i], 16) shl 4) + Character.digit(hex[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }

    fun bytesToHex(bytes: ByteArray): String {
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * HKDF-SHA256 implementation
     */
    fun hkdfSha256(ikm: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        // Extract
        val salt = ByteArray(32) // zero salt
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        // Expand
        val result = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var i = 1
        while (pos < length) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(i.toByte())
            t = mac.doFinal()

            val toCopy = minOf(t.size, length - pos)
            System.arraycopy(t, 0, result, pos, toCopy)
            pos += toCopy
            i++
        }
        return result
    }

    fun deriveKAuth(familyKeyHex: String): ByteArray {
        val ikm = hexToBytes(familyKeyHex)
        val info = "straynet-auth".toByteArray(Charsets.UTF_8)
        return hkdfSha256(ikm, info, 32)
    }

    fun deriveKEnc(familyKeyHex: String): ByteArray {
        val ikm = hexToBytes(familyKeyHex)
        val info = "straynet-enc".toByteArray(Charsets.UTF_8)
        return hkdfSha256(ikm, info, 16)
    }

    fun getCurrentT(): Long {
        return System.currentTimeMillis() / 1000L / 900L // 15-minute window
    }

    fun getTBytes(t: Long): ByteArray {
        val bytes = ByteArray(4)
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt((t and 0xFFFFFFFFL).toInt())
        return bytes
    }

    fun computeHmac8Bytes(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        val full = mac.doFinal(data)
        val res = ByteArray(8)
        System.arraycopy(full, 0, res, 0, 8)
        return res
    }

    /**
     * Computes Auth_Tag for Status frame (Mode 00 / 01)
     */
    fun computeAuthTag(
        kAuth: ByteArray,
        tWindow: Long,
        statusCode: Int,
        msgSeq: Int,
        locationBytes: ByteArray
    ): ByteArray {
        val buffer = ByteBuffer.allocate(4 + 1 + 2 + 4).order(ByteOrder.BIG_ENDIAN)
        buffer.put(getTBytes(tWindow))
        buffer.put((statusCode and 0xFF).toByte())
        buffer.putShort(msgSeq.toShort())
        val loc = ByteArray(4)
        System.arraycopy(locationBytes, 0, loc, 0, minOf(locationBytes.size, 4))
        buffer.put(loc)

        return computeHmac8Bytes(kAuth, buffer.array())
    }

    /**
     * Computes Auth_Tag for Reverse-ACK (Status 0x7)
     */
    fun computeAckAuthTag(
        kAuth: ByteArray,
        tWindow: Long,
        targetMsgSeq: Int
    ): ByteArray {
        val ackPrefix = "ACK".toByteArray(Charsets.UTF_8)
        val buffer = ByteBuffer.allocate(3 + 4 + 2).order(ByteOrder.BIG_ENDIAN)
        buffer.put(ackPrefix)
        buffer.put(getTBytes(tWindow))
        buffer.putShort(targetMsgSeq.toShort())

        return computeHmac8Bytes(kAuth, buffer.array())
    }

    /**
     * Verifies Auth_Tag for status frame against T, T-1, T+1 windows
     */
    fun verifyAuthTag(
        kAuth: ByteArray,
        receivedTag: ByteArray,
        statusCode: Int,
        msgSeq: Int,
        locationBytes: ByteArray,
        currentT: Long = getCurrentT()
    ): Boolean {
        for (tOffset in listOf(0L, -1L, 1L)) {
            val t = currentT + tOffset
            val expected = if (statusCode == 0x7) {
                computeAckAuthTag(kAuth, t, msgSeq)
            } else {
                computeAuthTag(kAuth, t, statusCode, msgSeq, locationBytes)
            }
            if (expected.contentEquals(receivedTag)) {
                return true
            }
        }
        return false
    }

    /**
     * Encrypts/Decrypts 12-byte fragment payload using XOR stream generated by HMAC-SHA256(kEnc, IV)
     */
    fun cipherFragmentPayload(
        kEnc: ByteArray,
        signer1: Int,
        msgSeq: Int,
        fragIndex: Int,
        data: ByteArray
    ): ByteArray {
        val ivBuffer = ByteBuffer.allocate(2 + 2 + 1).order(ByteOrder.BIG_ENDIAN)
        ivBuffer.putShort(signer1.toShort())
        ivBuffer.putShort(msgSeq.toShort())
        ivBuffer.put(fragIndex.toByte())

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(kEnc, "HmacSHA256"))
        val keystream = mac.doFinal(ivBuffer.array())

        val result = ByteArray(data.size)
        for (i in data.indices) {
            result[i] = (data[i].toInt() xor keystream[i % keystream.size].toInt()).toByte()
        }
        return result
    }

    /**
     * Calculates 4-byte HMAC tag for full fragment text authenticity
     */
    fun computeFragmentFullTextHmac4Bytes(
        kAuth: ByteArray,
        tWindow: Long,
        msgSeq: Int,
        fullCiphertext: ByteArray
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(kAuth, "HmacSHA256"))
        mac.update(getTBytes(tWindow))
        val seqBytes = ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN).putShort(msgSeq.toShort()).array()
        mac.update(seqBytes)
        mac.update(fullCiphertext)

        val fullHmac = mac.doFinal()
        val tag = ByteArray(4)
        System.arraycopy(fullHmac, 0, tag, 0, 4)
        return tag
    }
}
