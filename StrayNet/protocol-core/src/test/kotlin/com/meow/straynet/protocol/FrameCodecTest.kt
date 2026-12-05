package com.meow.straynet.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FrameCodecTest {

    @Test
    fun `status frame round trip mode 00`() {
        val frame = StatusFrame(
            packetMode = PacketMode.STATUS_ANCHOR,
            critSos = true,
            isMoving = false,
            hopCount = 3,
            statusCode = StatusCode.SOS_UWIEZIONY,
            batteryNibble = 10,
            signer1 = 0xABCD,
            msgSeq = 42,
            ttlMinutes = 120,
            locationRaw = LocationField.AnchorHash(0x11223344).toBytes(),
            authTag = ByteArray(8) { (it + 1).toByte() },
        )
        val bytes = FrameCodec.encodeStatus(frame)
        assertEquals(FRAME_SIZE_BYTES, bytes.size)

        val decoded = FrameCodec.decode(bytes)
        assertTrue(decoded is DecodeResult.StatusOk)
        val roundTripped = (decoded as DecodeResult.StatusOk).frame
        assertEquals(frame.packetMode, roundTripped.packetMode)
        assertEquals(frame.critSos, roundTripped.critSos)
        assertEquals(frame.isMoving, roundTripped.isMoving)
        assertEquals(frame.hopCount, roundTripped.hopCount)
        assertEquals(frame.statusCode, roundTripped.statusCode)
        assertEquals(frame.batteryNibble, roundTripped.batteryNibble)
        assertEquals(frame.signer1, roundTripped.signer1)
        assertEquals(frame.msgSeq, roundTripped.msgSeq)
        assertEquals(frame.ttlMinutes, roundTripped.ttlMinutes)
        assertEquals((roundTripped.location as LocationField.AnchorHash).hash, 0x11223344L)
    }

    @Test
    fun `fragment frame round trip mode 11`() {
        val frame = FragmentFrame(
            critSos = false,
            hopCount = 0,
            fragIndex = 2,
            totalFrags = 5,
            signer1 = 0x1234,
            msgSeq = 777,
            ttlMinutes = 60,
            payload = ByteArray(12) { (it * 3).toByte() },
        )
        val bytes = FrameCodec.encodeFragment(frame)
        val decoded = FrameCodec.decode(bytes)
        assertTrue(decoded is DecodeResult.FragmentOk)
        val roundTripped = (decoded as DecodeResult.FragmentOk).frame
        assertEquals(frame, roundTripped)
    }

    @Test
    fun `corrupted crc is rejected`() {
        val frame = FragmentFrame(
            critSos = false, hopCount = 0, fragIndex = 0, totalFrags = 1,
            signer1 = 1, msgSeq = 1, ttlMinutes = 10, payload = ByteArray(12),
        )
        val bytes = FrameCodec.encodeFragment(frame)
        bytes[21] = (bytes[21] + 1).toByte()
        assertEquals(DecodeResult.InvalidCrc, FrameCodec.decode(bytes))
    }

    @Test
    fun `wrong magic is rejected`() {
        val bytes = ByteArray(FRAME_SIZE_BYTES)
        bytes[0] = 0x00
        bytes[1] = 0x00
        assertEquals(DecodeResult.InvalidMagic, FrameCodec.decode(bytes))
    }

    @Test
    fun `wrong size is rejected`() {
        assertEquals(DecodeResult.InvalidSize, FrameCodec.decode(ByteArray(21)))
    }

    @Test
    fun `battery nibble quantization round trip`() {
        assertEquals(15, BatteryNibble.fromPercent(100))
        assertEquals(0, BatteryNibble.fromPercent(0))
        assertEquals(100, BatteryNibble.toPercent(15))
        assertEquals(0, BatteryNibble.toPercent(0))
    }
}
