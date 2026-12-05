package com.meow.straynet.protocol

import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Encodes/decodes the optional-GPS Location field (spec sections 3.2 mode `01` and 6.2):
 * `int16 deltaLat` + `int16 deltaLon`, relative to a fixed regional reference point, giving
 * ~1.5m resolution over a ~100x100km area (100,000m span / 65536 int16 steps ≈ 1.526m/step).
 * These two int16 deltas are what gets AES-encrypted into the 4-byte Location field — this
 * object only handles the lat/lon <-> delta conversion, not the encryption itself.
 */
object GpsLocationCodec {
    data class ReferencePoint(val latitude: Double, val longitude: Double)

    /** Demo regional anchor; a real deployment would pick one appropriate to its area. */
    val DEFAULT_REFERENCE = ReferencePoint(latitude = 52.2297, longitude = 21.0122) // Warszawa

    private const val METERS_PER_DEGREE_LAT = 111_320.0
    private const val SPAN_METERS = 100_000.0
    private const val INT16_SPAN = 65536.0
    const val METERS_PER_UNIT = SPAN_METERS / INT16_SPAN

    data class Delta(val deltaLat: Int, val deltaLon: Int)

    fun encodeDelta(latitude: Double, longitude: Double, reference: ReferencePoint = DEFAULT_REFERENCE): Delta {
        val metersNorth = (latitude - reference.latitude) * METERS_PER_DEGREE_LAT
        val metersEast = (longitude - reference.longitude) * METERS_PER_DEGREE_LAT * cos(Math.toRadians(reference.latitude))
        val deltaLat = (metersNorth / METERS_PER_UNIT).roundToInt().coerceIn(-32768, 32767)
        val deltaLon = (metersEast / METERS_PER_UNIT).roundToInt().coerceIn(-32768, 32767)
        return Delta(deltaLat, deltaLon)
    }

    fun decodeDelta(delta: Delta, reference: ReferencePoint = DEFAULT_REFERENCE): Pair<Double, Double> {
        val metersNorth = delta.deltaLat * METERS_PER_UNIT
        val metersEast = delta.deltaLon * METERS_PER_UNIT
        val latitude = reference.latitude + metersNorth / METERS_PER_DEGREE_LAT
        val longitude = reference.longitude + metersEast / (METERS_PER_DEGREE_LAT * cos(Math.toRadians(reference.latitude)))
        return latitude to longitude
    }

    fun deltaToPlaintextBytes(delta: Delta): ByteArray {
        val bytes = ByteArray(4)
        ByteUtils.writeInt16(bytes, 0, delta.deltaLat)
        ByteUtils.writeInt16(bytes, 2, delta.deltaLon)
        return bytes
    }

    fun plaintextBytesToDelta(bytes: ByteArray): Delta {
        require(bytes.size == 4)
        return Delta(ByteUtils.readInt16(bytes, 0), ByteUtils.readInt16(bytes, 2))
    }
}
