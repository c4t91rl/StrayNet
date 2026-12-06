package com.meow.straynet.crypto

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.generators.X25519KeyPairGenerator
import org.bouncycastle.crypto.params.X25519KeyGenerationParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import java.security.SecureRandom

/**
 * X25519 Diffie-Hellman key agreement: gives every pair of paired devices a secret that only
 * those two devices can derive, independent of the shared family key K_rodzina. Used for the
 * "wyślij prywatnie" direct-message feature, where even other members of the same "rodzina"
 * group (who all hold K_rodzina) must not be able to read a message meant for one specific
 * person. Pure-Java (BouncyCastle's low-level agreement classes, not a JCE Provider
 * registration), since the platform "X25519" algorithm only exists from Android API 31+ and
 * this app's minSdk is 26 — same reasoning as [Ed25519Util].
 */
object X25519Util {
    const val PUBLIC_KEY_LENGTH = 32
    const val PRIVATE_KEY_LENGTH = 32

    data class KeyPair(val publicKey: ByteArray, val privateKey: ByteArray)

    fun generateKeyPair(random: SecureRandom = SecureRandom()): KeyPair {
        val generator = X25519KeyPairGenerator()
        generator.init(X25519KeyGenerationParameters(random))
        val pair = generator.generateKeyPair()
        val priv = pair.private as X25519PrivateKeyParameters
        val pub = pair.public as X25519PublicKeyParameters
        return KeyPair(publicKey = pub.encoded, privateKey = priv.encoded)
    }

    /**
     * Computes the shared secret between our private key and their public key. Symmetric:
     * agree(ourPrivate, theirPublic) == agree(theirPrivate, ourPublic), so both sides of a pair
     * derive the exact same 32-byte secret without ever transmitting it.
     */
    fun agree(ourPrivateKey: ByteArray, theirPublicKey: ByteArray): ByteArray {
        require(ourPrivateKey.size == PRIVATE_KEY_LENGTH)
        require(theirPublicKey.size == PUBLIC_KEY_LENGTH)
        val agreement = X25519Agreement()
        agreement.init(X25519PrivateKeyParameters(ourPrivateKey, 0))
        val sharedSecret = ByteArray(agreement.agreementSize)
        agreement.calculateAgreement(X25519PublicKeyParameters(theirPublicKey, 0), sharedSecret, 0)
        return sharedSecret
    }
}
