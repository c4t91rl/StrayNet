package com.example.straynet.mesh

import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode

class SeenCache(private val capacity: Int = 1024) {

    data class CacheKey(
        val signer1: Int,
        val msgSeq: Int,
        val packetMode: PacketMode,
        val selector: Int // StatusCode code or FragIndex
    )

    private val map = object : LinkedHashMap<CacheKey, Boolean>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Boolean>?): Boolean {
            return size > capacity
        }
    }

    @Synchronized
    fun isSeenAndAdd(frame: Frame22B): Boolean {
        val selector = if (frame.packetMode == PacketMode.FRAGMENT_TEXT) frame.fragIndex else frame.statusCode.code
        val key = CacheKey(frame.signer1, frame.msgSeq, frame.packetMode, selector)

        if (map.containsKey(key)) {
            return true
        }
        map[key] = true
        return false
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}
