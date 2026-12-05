package com.meow.straynet.mesh

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Builds/parses the QR pairing URI (spec section 4.2):
 * straynet://pair?k=<32 hex chars K_rodzina>&id=<4 hex chars Signer1>&name=<url-encoded name>
 */
object QrPairingUri {
    private const val SCHEME_PREFIX = "straynet://pair?"

    data class PairingPayload(val kFamilyHex: String, val signer1Hex: String, val displayName: String)

    fun build(kFamily: ByteArray, signer1: Int, displayName: String): String {
        require(kFamily.size == 16)
        val kHex = kFamily.joinToString("") { "%02x".format(it) }
        val idHex = "%04x".format(signer1 and 0xFFFF)
        val nameEnc = URLEncoder.encode(displayName, StandardCharsets.UTF_8.name())
        return "${SCHEME_PREFIX}k=$kHex&id=$idHex&name=$nameEnc"
    }

    fun parse(uri: String): PairingPayload? {
        if (!uri.startsWith(SCHEME_PREFIX)) return null
        val query = uri.removePrefix(SCHEME_PREFIX)
        val params = query.split("&").mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx < 0) null else part.substring(0, idx) to part.substring(idx + 1)
        }.toMap()

        val k = params["k"] ?: return null
        val id = params["id"] ?: return null
        val name = params["name"]?.let { URLDecoder.decode(it, StandardCharsets.UTF_8.name()) } ?: ""
        if (k.length != 32 || id.length != 4) return null
        return PairingPayload(k, id, name)
    }

    fun kFamilyBytes(payload: PairingPayload): ByteArray =
        ByteArray(16) { i ->
            payload.kFamilyHex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }

    fun signer1(payload: PairingPayload): Int = payload.signer1Hex.toInt(16)
}
