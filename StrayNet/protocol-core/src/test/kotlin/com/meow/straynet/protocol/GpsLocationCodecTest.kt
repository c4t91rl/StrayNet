package com.meow.straynet.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class GpsLocationCodecTest {
    @Test
    fun `encode decode round trip stays within ~2m of original`() {
        val lat = 52.2500
        val lon = 21.0500
        val delta = GpsLocationCodec.encodeDelta(lat, lon)
        val (decodedLat, decodedLon) = GpsLocationCodec.decodeDelta(delta)

        val metersPerDegreeLat = 111_320.0
        val latErrorMeters = abs(decodedLat - lat) * metersPerDegreeLat
        assertTrue(latErrorMeters < 2.0, "lat error was ${latErrorMeters}m")
    }

    @Test
    fun `bytes round trip preserves exact delta`() {
        val delta = GpsLocationCodec.Delta(deltaLat = -1234, deltaLon = 5678)
        val bytes = GpsLocationCodec.deltaToPlaintextBytes(delta)
        assertEquals(4, bytes.size)
        val recovered = GpsLocationCodec.plaintextBytesToDelta(bytes)
        assertEquals(delta, recovered)
    }

    @Test
    fun `reference point itself encodes to zero delta`() {
        val ref = GpsLocationCodec.DEFAULT_REFERENCE
        val delta = GpsLocationCodec.encodeDelta(ref.latitude, ref.longitude)
        assertEquals(0, delta.deltaLat)
        assertEquals(0, delta.deltaLon)
    }
}
