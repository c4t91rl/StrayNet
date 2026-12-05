package com.example.straynet

import com.example.straynet.crypto.CRC8
import com.example.straynet.crypto.StrayCrypto
import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode
import com.example.straynet.model.StatusCode
import org.junit.Assert.*
import org.junit.Test

class Frame22BTest {

    @Test
    fun testFrame22BSerializationAndParsing() {
        val authTag = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val locBytes = Frame22B.createLocationBytesForAnchor(0x12345678L)

        val frame = Frame22B(
            packetMode = PacketMode.STATUS_ZERO_GPS,
            critSos = true,
            isMoving = true,
            hopCount = 3,
            statusCode = StatusCode.SOS_UWIEZIONY,
            batteryNibble = 12, // ~80%
            signer1 = 0xABCD,
            msgSeq = 42,
            ttl = 120,
            locationBytes = locBytes,
            authTag = authTag
        )

        val bytes = frame.toByteArray()
        assertEquals(22, bytes.size)
        assertEquals(0x53.toByte(), bytes[0])
        assertEquals(0x4E.toByte(), bytes[1])

        // Parse bytes back
        val parsed = Frame22B.parse(bytes)
        assertNotNull(parsed)
        assertEquals(PacketMode.STATUS_ZERO_GPS, parsed!!.packetMode)
        assertTrue(parsed.critSos)
        assertTrue(parsed.isMoving)
        assertEquals(3, parsed.hopCount)
        assertEquals(StatusCode.SOS_UWIEZIONY, parsed.statusCode)
        assertEquals(12, parsed.batteryNibble)
        assertEquals(0xABCD, parsed.signer1)
        assertEquals(42, parsed.msgSeq)
        assertEquals(120, parsed.ttl)
        assertEquals(0x12345678L, parsed.getAnchorHash())
        assertArrayEquals(authTag, parsed.authTag)
    }

    @Test
    fun testRollingHmacVerification() {
        val familyKeyHex = StrayCrypto.generateFamilyKeyHex()
        val kAuth = StrayCrypto.deriveKAuth(familyKeyHex)
        val currentT = StrayCrypto.getCurrentT()

        val locBytes = ByteArray(4)
        val tag = StrayCrypto.computeAuthTag(kAuth, currentT, StatusCode.BEZPIECZNY.code, 1, locBytes)

        val valid = StrayCrypto.verifyAuthTag(
            kAuth = kAuth,
            receivedTag = tag,
            statusCode = StatusCode.BEZPIECZNY.code,
            msgSeq = 1,
            locationBytes = locBytes,
            currentT = currentT
        )
        assertTrue(valid)

        val invalidTag = byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0)
        val invalid = StrayCrypto.verifyAuthTag(
            kAuth = kAuth,
            receivedTag = invalidTag,
            statusCode = StatusCode.BEZPIECZNY.code,
            msgSeq = 1,
            locationBytes = locBytes,
            currentT = currentT
        )
        assertFalse(invalid)
    }

    @Test
    fun testCrc8Calculation() {
        val data = "StrayNet2026".toByteArray(Charsets.UTF_8)
        val crc = CRC8.calc(data)
        assertTrue(crc in 0..255)
    }
}
