package com.meow.straynet.crypto

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class DirectMessageKeyMaterialTest {

    @Test
    fun `both sides of an X25519 exchange derive the identical pairwise key`() {
        val alice = X25519Util.generateKeyPair()
        val bob = X25519Util.generateKeyPair()

        val aliceSide = DirectMessageKeyMaterial.fromKeyExchange(alice.privateKey, bob.publicKey)
        val bobSide = DirectMessageKeyMaterial.fromKeyExchange(bob.privateKey, alice.publicKey)

        assertArrayEquals(aliceSide.kAuth, bobSide.kAuth)
        assertArrayEquals(aliceSide.kEnc, bobSide.kEnc)
    }

    @Test
    fun `a third device without the matching private key derives a different key`() {
        val alice = X25519Util.generateKeyPair()
        val bob = X25519Util.generateKeyPair()
        val eve = X25519Util.generateKeyPair()

        val aliceBob = DirectMessageKeyMaterial.fromKeyExchange(alice.privateKey, bob.publicKey)
        // Eve knows Bob's public key (it's not secret) but not Alice's private key, so Eve can
        // only ever derive a pair key between herself and Bob — never Alice and Bob's.
        val eveBob = DirectMessageKeyMaterial.fromKeyExchange(eve.privateKey, bob.publicKey)

        assertFalse(aliceBob.kAuth.contentEquals(eveBob.kAuth))
        assertFalse(aliceBob.kEnc.contentEquals(eveBob.kEnc))
    }

    @Test
    fun `pairwise key is independent from a shared family key even with colliding labels`() {
        val alice = X25519Util.generateKeyPair()
        val bob = X25519Util.generateKeyPair()
        val dm = DirectMessageKeyMaterial.fromKeyExchange(alice.privateKey, bob.publicKey)
        val family = FamilyKeyMaterial.random()

        assertFalse(dm.kAuth.contentEquals(family.kAuth))
        assertFalse(dm.kEnc.contentEquals(family.kEnc))
    }
}
