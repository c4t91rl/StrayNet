package com.meow.straynet.mesh

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Builds/parses the QR pairing URI (spec section 4.2):
 * straynet://pair?k=<32 hex chars K_rodzina>&id=<4 hex chars Signer1>&name=<url-encoded name>
 *   &dm=<64 hex chars X25519 public key>
 *
 * `dm` carries this device's X25519 public key (spec extension, not in the original master
 * spec): it lets whoever scans this code derive a private pairwise key with exactly this
 * device (see DirectMessageKeyMaterial), for the "wyślij prywatnie" direct-message feature —
 * something the shared K_rodzina alone cannot provide, since every family member holds it.
 * Optional/nullable on parse so older-format codes (no `dm` param) don't fail to pair at all;
 * they simply won't support direct messages until re-paired with a fresh QR code.
 */
object QrPairingUri {
    private const val SCHEME_PREFIX = "straynet://pair?"

    data class PairingPayload(
        val kFamilyHex: String,
        val signer1Hex: String,
        val displayName: String,
        val dmPublicKeyHex: String?,
    )

    fun build(kFamily: ByteArray, signer1: Int, displayName: String, dmPublicKey: ByteArray? = null): String {
        require(kFamily.size == 16)
        val kHex = kFamily.joinToString("") { "%02x".format(it) }
        val idHex = "%04x".format(signer1 and 0xFFFF)
        val nameEnc = URLEncoder.encode(displayName, StandardCharsets.UTF_8.name())
        val base = "${SCHEME_PREFIX}k=$kHex&id=$idHex&name=$nameEnc"
        if (dmPublicKey == null) return base
        require(dmPublicKey.size == 32) { "X25519 public key must be 32 bytes" }
        val dmHex = dmPublicKey.joinToString("") { "%02x".format(it) }
        return "$base&dm=$dmHex"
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
        val dm = params["dm"]?.takeIf { it.length == 64 }
        return PairingPayload(k, id, name, dm)
    }

    fun kFamilyBytes(payload: PairingPayload): ByteArray =
        ByteArray(16) { i ->
            payload.kFamilyHex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }

    fun signer1(payload: PairingPayload): Int = payload.signer1Hex.toInt(16)

    fun dmPublicKeyBytes(payload: PairingPayload): ByteArray? {
        val hex = payload.dmPublicKeyHex ?: return null
        return ByteArray(32) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}
