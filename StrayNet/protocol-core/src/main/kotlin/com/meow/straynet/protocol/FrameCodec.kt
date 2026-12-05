package com.meow.straynet.protocol

/**
 * Encodes/decodes the fixed 22-byte StrayNet wire frame (spec section 3).
 * All multi-byte integers are big-endian. This class has zero Android
 * dependencies so it can be unit-tested on a plain JVM.
 */
object FrameCodec {

    fun encodeStatus(frame: StatusFrame): ByteArray {
        val bytes = ByteArray(FRAME_SIZE_BYTES)
        ByteUtils.writeUInt16(bytes, 0, MAGIC)

        var flags = (frame.packetMode.bits and 0b11) shl 6
        if (frame.critSos) flags = flags or (1 shl 5)
        if (frame.isMoving) flags = flags or (1 shl 4)
        flags = flags or (frame.hopCount and 0x0F)
        bytes[2] = flags.toByte()

        val statusByte = ((frame.statusCode.nibble and 0xF) shl 4) or (frame.batteryNibble and 0xF)
        bytes[3] = statusByte.toByte()

        ByteUtils.writeUInt16(bytes, 4, frame.signer1)
        ByteUtils.writeUInt16(bytes, 6, frame.msgSeq)
        bytes[8] = frame.ttlMinutes.toByte()

        System.arraycopy(frame.locationRaw, 0, bytes, 9, 4)
        System.arraycopy(frame.authTag, 0, bytes, 13, 8)

        bytes[21] = Crc8.compute(bytes, 0, 21).toByte()
        return bytes
    }

    fun encodeFragment(frame: FragmentFrame): ByteArray {
        val bytes = ByteArray(FRAME_SIZE_BYTES)
        ByteUtils.writeUInt16(bytes, 0, MAGIC)

        var flags = (PacketMode.TEXT_FRAGMENT.bits and 0b11) shl 6
        if (frame.critSos) flags = flags or (1 shl 5)
        // Bit 4 is "reserved (=0)" for ordinary text fragments per the spec table; we repurpose
        // it as isOfficialSignature to flag raw Ed25519 signature chunks (see FragmentFrame doc).
        if (frame.isOfficialSignature) flags = flags or (1 shl 4)
        flags = flags or (frame.hopCount and 0x0F)
        bytes[2] = flags.toByte()

        val fragInfo = ((frame.fragIndex and 0xF) shl 4) or (frame.totalFrags and 0xF)
        bytes[3] = fragInfo.toByte()

        ByteUtils.writeUInt16(bytes, 4, frame.signer1)
        ByteUtils.writeUInt16(bytes, 6, frame.msgSeq)
        bytes[8] = frame.ttlMinutes.toByte()

        System.arraycopy(frame.payload, 0, bytes, 9, 12)

        bytes[21] = Crc8.compute(bytes, 0, 21).toByte()
        return bytes
    }

    fun decode(bytes: ByteArray): DecodeResult {
        if (bytes.size != FRAME_SIZE_BYTES) return DecodeResult.InvalidSize
        if (ByteUtils.readUInt16(bytes, 0) != MAGIC) return DecodeResult.InvalidMagic

        val expectedCrc = Crc8.compute(bytes, 0, 21)
        val actualCrc = ByteUtils.readUInt8(bytes, 21)
        if (expectedCrc != actualCrc) return DecodeResult.InvalidCrc

        val flags = bytes[2].toInt() and 0xFF
        val modeBits = (flags ushr 6) and 0b11
        val packetMode = PacketMode.fromBits(modeBits)
        val critSos = (flags shr 5) and 0x1 == 1
        val hopCount = flags and 0x0F

        val signer1 = ByteUtils.readUInt16(bytes, 4)
        val msgSeq = ByteUtils.readUInt16(bytes, 6)
        val ttl = ByteUtils.readUInt8(bytes, 8)

        return if (packetMode == PacketMode.TEXT_FRAGMENT) {
            val isOfficialSignature = (flags shr 4) and 0x1 == 1
            val fragInfo = bytes[3].toInt() and 0xFF
            val fragIndex = (fragInfo ushr 4) and 0xF
            val totalFrags = fragInfo and 0xF
            val payload = bytes.copyOfRange(9, 21)
            DecodeResult.FragmentOk(
                FragmentFrame(
                    critSos = critSos,
                    hopCount = hopCount,
                    fragIndex = fragIndex,
                    totalFrags = totalFrags,
                    signer1 = signer1,
                    msgSeq = msgSeq,
                    ttlMinutes = ttl,
                    payload = payload,
                    isOfficialSignature = isOfficialSignature,
                )
            )
        } else {
            val isMoving = (flags shr 4) and 0x1 == 1
            val statusByte = bytes[3].toInt() and 0xFF
            val statusCode = StatusCode.fromNibble((statusByte ushr 4) and 0xF)
            val batteryNibble = statusByte and 0xF
            val locationRaw = bytes.copyOfRange(9, 13)
            val authTag = bytes.copyOfRange(13, 21)
            DecodeResult.StatusOk(
                StatusFrame(
                    packetMode = packetMode,
                    critSos = critSos,
                    isMoving = isMoving,
                    hopCount = hopCount,
                    statusCode = statusCode,
                    batteryNibble = batteryNibble,
                    signer1 = signer1,
                    msgSeq = msgSeq,
                    ttlMinutes = ttl,
                    locationRaw = locationRaw,
                    authTag = authTag,
                )
            )
        }
    }
}
