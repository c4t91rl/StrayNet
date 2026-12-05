package com.meow.straynet.crypto

import com.meow.straynet.protocol.ByteUtils

/**
 * The 15-minute rolling window T used both for BLE RPA-style address rotation context
 * and for Auth_Tag computation (spec section 4.3): T = floor(epochSeconds / 900).
 */
object RollingTimeWindow {
    const val WINDOW_SECONDS = 15 * 60L

    fun currentWindow(epochMillis: Long = System.currentTimeMillis()): Long =
        (epochMillis / 1000L) / WINDOW_SECONDS

    fun windowBytes(window: Long): ByteArray {
        val bytes = ByteArray(4)
        ByteUtils.writeUInt32(bytes, 0, window and 0xFFFFFFFFL)
        return bytes
    }

    /** Candidate windows tolerated for offline clock drift: T-1, T, T+1. */
    fun candidateWindows(epochMillis: Long = System.currentTimeMillis()): List<Long> {
        val t = currentWindow(epochMillis)
        return listOf(t - 1, t, t + 1).filter { it >= 0 }
    }
}
