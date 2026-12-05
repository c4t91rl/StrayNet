package com.meow.straynet.mesh.bridge

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Zero-Knowledge Internet Bridge (spec section 2.4): opportunistically relays already-encrypted
 * 22-byte blocks to/from a lightweight relay server when the device has internet AND the user
 * has explicitly opted in. The server never sees any family key, so this interface only ever
 * moves opaque ciphertext blobs, never plaintext or keys.
 *
 * No concrete relay-server protocol (REST/MQTT endpoint, auth scheme) is specified in the spec,
 * so this stays an interface + a local no-op implementation; wire up a real client once the
 * relay server's API is defined.
 */
interface InternetBridge {
    suspend fun isReachable(): Boolean
    suspend fun pushFrames(frames: List<ByteArray>): Boolean
    suspend fun pullFrames(): List<ByteArray>
}

class ConnectivityAwareNoopInternetBridge(private val context: Context) : InternetBridge {
    override suspend fun isReachable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    // TODO(straynet-server): replace with a real REST/MQTT client once the relay server exists.
    override suspend fun pushFrames(frames: List<ByteArray>): Boolean = false
    override suspend fun pullFrames(): List<ByteArray> = emptyList()
}
