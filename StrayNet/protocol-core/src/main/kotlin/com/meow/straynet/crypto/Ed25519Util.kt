package com.meow.straynet.crypto

import net.i2p.crypto.eddsa.EdDSAEngine
import net.i2p.crypto.eddsa.EdDSAPrivateKey
import net.i2p.crypto.eddsa.EdDSAPublicKey
import net.i2p.crypto.eddsa.spec.EdDSANamedCurveTable
import net.i2p.crypto.eddsa.spec.EdDSAPrivateKeySpec
import net.i2p.crypto.eddsa.spec.EdDSAPublicKeySpec
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure-Java Ed25519 sign/verify (spec section 4.5: OFFICIAL_CRYPTO signatures). Deliberately
 * NOT using `java.security.Signature.getInstance("Ed25519")`, since that platform algorithm
 * only exists from Android API 33+ and this app's minSdk is 26.
 */
object Ed25519Util {
    const val PUBLIC_KEY_LENGTH = 32
    const val PRIVATE_KEY_SEED_LENGTH = 32
    const val SIGNATURE_LENGTH = 64

    private val spec = EdDSANamedCurveTable.getByName(EdDSANamedCurveTable.ED_25519)

    data class KeyPair(val publicKey: ByteArray, val privateKeySeed: ByteArray)

    fun generateKeyPair(random: SecureRandom = SecureRandom()): KeyPair {
        val seed = ByteArray(PRIVATE_KEY_SEED_LENGTH)
        random.nextBytes(seed)
        val privateKey = EdDSAPrivateKey(EdDSAPrivateKeySpec(seed, spec))
        return KeyPair(publicKey = privateKey.getAbyte(), privateKeySeed = seed)
    }

    fun sign(message: ByteArray, privateKeySeed: ByteArray): ByteArray {
        val privateKey = EdDSAPrivateKey(EdDSAPrivateKeySpec(privateKeySeed, spec))
        val engine = EdDSAEngine(MessageDigest.getInstance(spec.hashAlgorithm))
        engine.initSign(privateKey)
        return engine.signOneShot(message)
    }

    fun verify(message: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean {
        if (signature.size != SIGNATURE_LENGTH || publicKey.size != PUBLIC_KEY_LENGTH) return false
        return try {
            val pub = EdDSAPublicKey(EdDSAPublicKeySpec(publicKey, spec))
            val engine = EdDSAEngine(MessageDigest.getInstance(spec.hashAlgorithm))
            engine.initVerify(pub)
            engine.verifyOneShot(message, signature)
        } catch (e: Exception) {
            false
        }
    }
}
