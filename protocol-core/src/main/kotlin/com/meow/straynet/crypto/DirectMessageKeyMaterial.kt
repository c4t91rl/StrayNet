package com.meow.straynet.crypto

/**
 * Per-pair (not per-family) K_auth/K_enc for the "wyślij prywatnie" direct-message feature,
 * derived from an X25519 shared secret between exactly two devices (see [X25519Util]). Uses
 * distinct HKDF info labels from [FamilyKeyMaterial] so a direct-message key is cryptographically
 * independent of the group family key even in the (astronomically unlikely) case their raw input
 * bytes ever coincided.
 */
data class DirectMessageKeyMaterial(val kAuth: ByteArray, val kEnc: ByteArray) {
    companion object {
        fun fromSharedSecret(sharedSecret: ByteArray): DirectMessageKeyMaterial {
            val kAuth = HkdfSha256.deriveKey(sharedSecret, "straynet-dm-auth", 32)
            val kEnc = HkdfSha256.deriveKey(sharedSecret, "straynet-dm-enc", 16)
            return DirectMessageKeyMaterial(kAuth, kEnc)
        }

        /** Convenience: agree() + derive in one call, from the two X25519 raw key bytes. */
        fun fromKeyExchange(ourPrivateKey: ByteArray, theirPublicKey: ByteArray): DirectMessageKeyMaterial =
            fromSharedSecret(X25519Util.agree(ourPrivateKey, theirPublicKey))
    }
}
