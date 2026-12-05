package com.example.straynet.crypto

import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object OfficialCrypto {
    // Official Crisis Staff Demo Master Key
    private val OFFICIAL_MASTER_KEY = "straynet-official-crisis-staff-key-2026".toByteArray(Charsets.UTF_8)

    fun computeOfficialSignatureTag(
        signer1: Int,
        msgSeq: Int,
        locationBytes: ByteArray
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(OFFICIAL_MASTER_KEY, "HmacSHA256"))

        val buffer = ByteBuffer.allocate(2 + 2 + 4).order(ByteOrder.BIG_ENDIAN)
        buffer.putShort(signer1.toShort())
        buffer.putShort(msgSeq.toShort())
        val loc = ByteArray(4)
        System.arraycopy(locationBytes, 0, loc, 0, minOf(locationBytes.size, 4))
        buffer.put(loc)

        val full = mac.doFinal(buffer.array())
        val tag = ByteArray(8)
        System.arraycopy(full, 0, tag, 0, 8)
        return tag
    }

    fun verifyOfficialFrame(frame: Frame22B): Boolean {
        if (frame.packetMode != PacketMode.OFFICIAL_ALERT) return false
        val expected = computeOfficialSignatureTag(frame.signer1, frame.msgSeq, frame.locationBytes)
        return expected.contentEquals(frame.authTag)
    }

    fun createOfficialFrame(
        signer1: Int,
        msgSeq: Int,
        incidentOrAnchorId: Long,
        ttl: Int = 120
    ): Frame22B {
        val locBytes = Frame22B.createLocationBytesForAnchor(incidentOrAnchorId)
        val authTag = computeOfficialSignatureTag(signer1, msgSeq, locBytes)

        return Frame22B(
            packetMode = PacketMode.OFFICIAL_ALERT,
            critSos = true,
            isMoving = false,
            hopCount = 0,
            statusCode = com.example.straynet.model.StatusCode.OFFICIAL_ALERT,
            batteryNibble = 15,
            signer1 = signer1,
            msgSeq = msgSeq,
            ttl = ttl,
            locationBytes = locBytes,
            authTag = authTag
        )
    }
}
