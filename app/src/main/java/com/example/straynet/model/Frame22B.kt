package com.example.straynet.model

import com.example.straynet.crypto.CRC8
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Represents a fixed 22-byte StrayNet binary frame.
 */
data class Frame22B(
    val packetMode: PacketMode,
    val critSos: Boolean,
    val isMoving: Boolean,
    val hopCount: Int,
    val statusCode: StatusCode,
    val batteryNibble: Int, // 0..15
    val signer1: Int,       // 16-bit uint
    val msgSeq: Int,        // 16-bit uint
    val ttl: Int,           // uint8 (minutes)
    val locationBytes: ByteArray = ByteArray(4), // 4 bytes (Anchor_Hash or deltaLat/Lon)
    val authTag: ByteArray = ByteArray(8),       // 8 bytes Auth Tag / Signature
    val fragIndex: Int = 0, // Mode 11: 0..7
    val totalFrags: Int = 1, // Mode 11: 1..8
    val payload12B: ByteArray = ByteArray(12),   // Mode 11: 12 bytes
    val rawBytes: ByteArray = ByteArray(22)
) {
    val magic: Int = 0x534E

    fun getBatteryPct(): Int = ((batteryNibble and 0x0F) * 100) / 15

    fun getAnchorHash(): Long {
        if (locationBytes.size < 4) return 0L
        return ByteBuffer.wrap(locationBytes).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
    }

    fun getDeltaLat(): Short {
        if (locationBytes.size < 4) return 0
        return ByteBuffer.wrap(locationBytes).order(ByteOrder.BIG_ENDIAN).short
    }

    fun getDeltaLon(): Short {
        if (locationBytes.size < 4) return 0
        val buffer = ByteBuffer.wrap(locationBytes).order(ByteOrder.BIG_ENDIAN)
        buffer.short // skip deltaLat
        return buffer.short
    }

    fun toByteArray(): ByteArray {
        val bytes = ByteArray(22)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

        // 0..1: Magic
        buffer.putShort(0x534E.toShort())

        // 2: Flags
        var flags = (packetMode.code and 0x03) shl 6
        if (critSos) flags = flags or 0x20
        if (isMoving && packetMode != PacketMode.FRAGMENT_TEXT) flags = flags or 0x10
        flags = flags or (hopCount and 0x0F)
        buffer.put(flags.toByte())

        if (packetMode == PacketMode.FRAGMENT_TEXT) {
            // 3: Frag_Info
            val fragInfo = ((fragIndex and 0x0F) shl 4) or (totalFrags and 0x0F)
            buffer.put(fragInfo.toByte())
        } else {
            // 3: Status_Bat
            val statusBat = ((statusCode.code and 0x0F) shl 4) or (batteryNibble and 0x0F)
            buffer.put(statusBat.toByte())
        }

        // 4..5: Signer_1
        buffer.putShort(signer1.toShort())

        // 6..7: Msg_Seq
        buffer.putShort(msgSeq.toShort())

        // 8: TTL
        buffer.put((ttl and 0xFF).toByte())

        if (packetMode == PacketMode.FRAGMENT_TEXT) {
            // 9..20: Payload (12 bytes)
            val p = ByteArray(12)
            System.arraycopy(payload12B, 0, p, 0, minOf(payload12B.size, 12))
            buffer.put(p)
        } else {
            // 9..12: Location (4 bytes)
            val loc = ByteArray(4)
            System.arraycopy(locationBytes, 0, loc, 0, minOf(locationBytes.size, 4))
            buffer.put(loc)

            // 13..20: Auth_Tag (8 bytes)
            val tag = ByteArray(8)
            System.arraycopy(authTag, 0, tag, 0, minOf(authTag.size, 8))
            buffer.put(tag)
        }

        // 21: CRC8 over bytes 0..20
        val crc = CRC8.calc(bytes, 0, 21)
        bytes[21] = crc.toByte()

        return bytes
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Frame22B) return false
        return rawBytes.contentEquals(other.rawBytes)
    }

    override fun hashCode(): Int = rawBytes.contentHashCode()

    companion object {
        fun parse(bytes: ByteArray): Frame22B? {
            if (bytes.size < 22) return null
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

            val magic = buffer.short.toInt() and 0xFFFF
            if (magic != 0x534E) return null

            // Verify CRC8
            val calculatedCrc = CRC8.calc(bytes, 0, 21)
            val storedCrc = bytes[21].toInt() and 0xFF
            if (calculatedCrc != storedCrc) return null

            val flagsByte = buffer.get().toInt() and 0xFF
            val modeCode = (flagsByte ushr 6) and 0x03
            val packetMode = PacketMode.fromCode(modeCode)
            val critSos = (flagsByte and 0x20) != 0
            val isMoving = (flagsByte and 0x10) != 0
            val hopCount = flagsByte and 0x0F

            val byte3 = buffer.get().toInt() and 0xFF
            var statusCode = StatusCode.BEZPIECZNY
            var batteryNibble = 0
            var fragIndex = 0
            var totalFrags = 1

            if (packetMode == PacketMode.FRAGMENT_TEXT) {
                fragIndex = (byte3 ushr 4) and 0x0F
                totalFrags = byte3 and 0x0F
            } else {
                val statusNum = (byte3 ushr 4) and 0x0F
                statusCode = StatusCode.fromCode(statusNum)
                batteryNibble = byte3 and 0x0F
            }

            val signer1 = buffer.short.toInt() and 0xFFFF
            val msgSeq = buffer.short.toInt() and 0xFFFF
            val ttl = buffer.get().toInt() and 0xFF

            val locBytes = ByteArray(4)
            val authTagBytes = ByteArray(8)
            val payload12BBytes = ByteArray(12)

            if (packetMode == PacketMode.FRAGMENT_TEXT) {
                buffer.get(payload12BBytes, 0, 12)
            } else {
                buffer.get(locBytes, 0, 4)
                buffer.get(authTagBytes, 0, 8)
            }

            val copy = ByteArray(22)
            System.arraycopy(bytes, 0, copy, 0, 22)

            return Frame22B(
                packetMode = packetMode,
                critSos = critSos,
                isMoving = isMoving,
                hopCount = hopCount,
                statusCode = statusCode,
                batteryNibble = batteryNibble,
                signer1 = signer1,
                msgSeq = msgSeq,
                ttl = ttl,
                locationBytes = locBytes,
                authTag = authTagBytes,
                fragIndex = fragIndex,
                totalFrags = totalFrags,
                payload12B = payload12BBytes,
                rawBytes = copy
            )
        }

        fun createLocationBytesForAnchor(anchorHash: Long): ByteArray {
            val bytes = ByteArray(4)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            buffer.putInt((anchorHash and 0xFFFFFFFFL).toInt())
            return bytes
        }

        fun createLocationBytesForGps(deltaLat: Short, deltaLon: Short): ByteArray {
            val bytes = ByteArray(4)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            buffer.putShort(deltaLat)
            buffer.putShort(deltaLon)
            return bytes
        }
    }
}
