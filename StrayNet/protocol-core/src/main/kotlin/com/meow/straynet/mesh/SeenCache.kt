package com.meow.straynet.mesh

import com.meow.straynet.protocol.DecodeResult
import java.util.Collections

/**
 * Loop-breaking de-duplication cache for the mesh relay (spec section 5.1).
 * A 1024-entry LRU ring buffer keyed by the fields that identify "the same packet",
 * independent of mutable routing metadata (Hop_Count/TTL/Anchor_Hash).
 */
class SeenCache(private val capacity: Int = DEFAULT_CAPACITY) {

    private val lru: MutableMap<CacheKey, Boolean> =
        Collections.synchronizedMap(object : LinkedHashMap<CacheKey, Boolean>(capacity, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Boolean>?): Boolean =
                size > capacity
        })

    /** Returns true if this is a new packet (and records it); false if already seen. */
    fun observe(key: CacheKey): Boolean {
        synchronized(lru) {
            if (lru.containsKey(key)) return false
            lru[key] = true
            return true
        }
    }

    fun size(): Int = lru.size

    companion object {
        const val DEFAULT_CAPACITY = 1024

        fun keyFor(decoded: DecodeResult): CacheKey? = when (decoded) {
            is DecodeResult.StatusOk -> {
                val f = decoded.frame
                CacheKey.Status(f.signer1, f.msgSeq, f.packetMode.bits, f.statusCode.nibble)
            }
            is DecodeResult.FragmentOk -> {
                val f = decoded.frame
                CacheKey.Fragment(f.signer1, f.msgSeq, f.fragIndex)
            }
            else -> null
        }
    }
}

sealed class CacheKey {
    data class Status(val signer1: Int, val msgSeq: Int, val packetMode: Int, val statusCode: Int) : CacheKey()
    data class Fragment(val signer1: Int, val msgSeq: Int, val fragIndex: Int) : CacheKey()
}
