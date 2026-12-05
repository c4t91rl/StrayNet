package com.meow.straynet.crypto

/**
 * Hard-coded demo crisis-command Ed25519 key material for OFFICIAL_CRYPTO (spec section 4.5).
 *
 * In a real deployment only the crisis command headquarters holds the private key; the app
 * ships only [TRUSTED_PUBLIC_KEY]. [DEMO_PRIVATE_KEY_SEED_ONLY_FOR_TESTS] is included purely so
 * unit tests and the jury-demo "simulate an official alert" panel can produce a validly-signed
 * frame without a second real key-management system — it must never be treated as a secret.
 */
object TrustedOfficialKeys {
    val TRUSTED_PUBLIC_KEY: ByteArray = hex("4a7385a97900a3562824798976f5e6ad5e7c2c1a80912632a35407fb8cb8b5fe")

    /** DEMO-ONLY. Never use a checked-in seed to protect a real deployment. */
    val DEMO_PRIVATE_KEY_SEED_ONLY_FOR_TESTS: ByteArray =
        hex("5f60cdc709afcbc191fc0e3055b93b0d6a56d7abe539507a0957dcfef884cdec")

    private fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { i -> ((Character.digit(s[i * 2], 16) shl 4) + Character.digit(s[i * 2 + 1], 16)).toByte() }
}
