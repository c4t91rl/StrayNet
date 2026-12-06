package com.meow.straynet.mesh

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
 * Implements the "received a BLE frame" pipeline: CRC/magic check, Seen-Cache de-duplication,
 * local decode attempt, then (if Mesh Relay is on) Hop_Count increment, CRC recompute, and
 * jittered rebroadcast.
 */
class MeshRelay(
    private val seenCache: SeenCache,
    private val random: Random = Random.Default,
) {
    fun process(
        rawFrame: ByteArray,
        meshRelayEnabled: Boolean,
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

        val rebroadcast = maybeBuildRebroadcast(decoded, rawFrame, meshRelayEnabled)
        return RelayOutcome.Accepted(decoded, rebroadcast)
    }

    private fun maybeBuildRebroadcast(
        decoded: DecodeResult,
        rawFrame: ByteArray,
        meshRelayEnabled: Boolean,
    ): RebroadcastPlan? {
        if (!meshRelayEnabled) return null

        val (ttl, hopCount) = when (decoded) {
            is DecodeResult.StatusOk -> decoded.frame.ttlMinutes to decoded.frame.hopCount
            is DecodeResult.FragmentOk -> decoded.frame.ttlMinutes to decoded.frame.hopCount
            else -> return null
        }
        if (ttl <= 1 || hopCount >= 15) return null

        // BUGFIX (genuinely the biggest remaining cause of "komunikacja nie działa" once more than
        // two phones are involved): this used to stamp the relaying device's OWN nearby
        // Anchor_Hash into bytes 9-12 of any STATUS_ANCHOR frame it forwarded, overwriting the
        // original sender's Location field — but every status/point/ACK/retraction frame's
        // Auth_Tag (bytes 13-20) is an HMAC computed over that exact Location field by the
        // *original* sender, using a key this relaying device generally does NOT hold (a private
        // K_rodzina it's not part of). A relay node has no way to recompute that HMAC after
        // mutating the location, so every single relayed frame silently became cryptographically
        // invalid — rejected by the next hop as a "zablokowany fake pakiet", including real
        // statuses, real ACKs (so "potwierdzenie odbioru" could vanish after one relay hop) and
        // real point retractions. A relay must forward the frame bytes byte-for-byte (other than
        // Hop_Count, which Auth_Tag deliberately excludes so it CAN change in transit).
        val mutated = rawFrame.copyOf()
        val flags = mutated[2].toInt() and 0xFF
        val newHop = (flags and 0x0F) + 1
        mutated[2] = ((flags and 0xF0) or (newHop and 0x0F)).toByte()
        mutated[21] = Crc8.compute(mutated, 0, 21).toByte()

        val jitter = random.nextInt(50, 251)
        return RebroadcastPlan(mutated, jitter.toLong())
    }
}
