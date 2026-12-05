package com.example.straynet.util

object BleUtils {
    const val DEFAULT_MANUFACTURER_ID = 0xFFFF
    const val MAX_PAYLOAD_BYTES = 24
    const val DEFAULT_BROADCAST_DURATION_MS = 1000L // Broadcasts ~10 times in 1 second (~100ms interval)
    const val MESSAGE_EXPIRATION_MS = 30_000L // 30 seconds

    /**
     * Ensures the string never exceeds maxBytes UTF-8 payload limit.
     */
    fun trimToMaxUtf8Bytes(text: String, maxBytes: Int = MAX_PAYLOAD_BYTES): String {
        var current = text
        while (current.toByteArray(Charsets.UTF_8).size > maxBytes && current.isNotEmpty()) {
            current = current.dropLast(1)
            if (current.isNotEmpty() && current.last().isHighSurrogate()) {
                current = current.dropLast(1)
            }
        }
        return current
    }
}
