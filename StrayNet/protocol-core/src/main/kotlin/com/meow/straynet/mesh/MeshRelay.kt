package com.meow.straynet.mesh

import com.meow.straynet.protocol.ByteUtils
import com.meow.straynet.protocol.Crc8
import com.meow.straynet.protocol.DecodeResult
import com.meow.straynet.protocol.FrameCodec
import com.meow.straynet.protocol.PacketMode
import kotlin.random.Random

/** Outcome of running one received frame through the relay pipeline (spec section 5.1). */
sealed interface RelayOutcome {
    data object Dropped : RelayOutcome
    data object Duplicate : RelayOutcome
    data class Accepted(val decoded: DecodeResult, val rebroadcast: RebroadcastPlan?) : RelayOutcome
}

/** What to actually transmit back out over BLE advertising, and after how much jitter. */
data class RebroadcastPlan(val frameBytes: ByteArray, val jitterMillis: Long)

/**
 * Implements the 5-step "received a BLE frame" pipeline: CRC/magic check, Seen-Cache
 * de-duplication, local decode attempt, then (if Mesh Relay is on) Hop_Count increment,
 * optional Anchor_Hash stamping, CRC recompute, and jittered rebroadcast.
 */
class MeshRelay(
    private val seenCache: SeenCache,
    private val random: Random = Random.Default,
) {
    fun process(
        rawFrame: ByteArray,
        meshRelayEnabled: Boolean,
        nearbyAnchorHash: Long? = null,
    ): RelayOutcome {
        val decoded = FrameCodec.decode(rawFrame)
        if (decoded is DecodeResult.InvalidSize ||
            decoded is DecodeResult.InvalidMagic ||
            decoded is DecodeResult.InvalidCrc
        ) {
            return RelayOutcome.Dropped
        }

        val key = SeenCache.keyFor(decoded) ?: return RelayOutcome.Dropped
        if (!seenCache.observe(key)) return RelayOutcome.Duplicate

        val rebroadcast = maybeBuildRebroadcast(decoded, rawFrame, meshRelayEnabled, nearbyAnchorHash)
        return RelayOutcome.Accepted(decoded, rebroadcast)
    }

    private fun maybeBuildRebroadcast(
        decoded: DecodeResult,
        rawFrame: ByteArray,
        meshRelayEnabled: Boolean,
        nearbyAnchorHash: Long?,
    ): RebroadcastPlan? {
        if (!meshRelayEnabled) return null

        val (ttl, hopCount, packetMode) = when (decoded) {
            is DecodeResult.StatusOk -> Triple(decoded.frame.ttlMinutes, decoded.frame.hopCount, decoded.frame.packetMode)
            is DecodeResult.FragmentOk -> Triple(decoded.frame.ttlMinutes, decoded.frame.hopCount, PacketMode.TEXT_FRAGMENT)
            else -> return null
        }
        if (ttl <= 1 || hopCount >= 15) return null

        val mutated = rawFrame.copyOf()
        val flags = mutated[2].toInt() and 0xFF
        val newHop = (flags and 0x0F) + 1
        mutated[2] = ((flags and 0xF0) or (newHop and 0x0F)).toByte()

        if (packetMode == PacketMode.STATUS_ANCHOR && nearbyAnchorHash != null) {
            ByteUtils.writeUInt32(mutated, 9, nearbyAnchorHash and 0xFFFFFFFFL)
        }

        mutated[21] = Crc8.compute(mutated, 0, 21).toByte()

        val jitter = random.nextInt(50, 251)
        return RebroadcastPlan(mutated, jitter.toLong())
    }
}
