package com.meow.straynet.crypto

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * K_rodzina (128-bit family key) and its HKDF-derived children K_auth / K_enc
 * (spec section 4.1). Zero-PKI: no certificate authority, just a shared secret.
 */
data class FamilyKeyMaterial(
    val kFamily: ByteArray,
    val kAuth: ByteArray,
    val kEnc: ByteArray,
) {
    companion object {
        private const val PBKDF2_ITERATIONS = 100_000
        private const val KEY_BITS = 128

        fun random(): FamilyKeyMaterial {
            val kFamily = ByteArray(16)
            SecureRandom().nextBytes(kFamily)
            return fromFamilyKey(kFamily)
        }

        fun fromPassphrase(passphrase: CharArray, salt: ByteArray): FamilyKeyMaterial {
            val spec = PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, KEY_BITS)
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val kFamily = factory.generateSecret(spec).encoded
            return fromFamilyKey(kFamily)
        }

        fun fromFamilyKey(kFamily: ByteArray): FamilyKeyMaterial {
            require(kFamily.size == 16) { "K_rodzina must be 128-bit" }
            val kAuth = HkdfSha256.deriveKey(kFamily, "straynet-auth", 32)
            val kEnc = HkdfSha256.deriveKey(kFamily, "straynet-enc", 16)
            return FamilyKeyMaterial(kFamily, kAuth, kEnc)
        }
    }
}
