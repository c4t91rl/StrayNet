package com.meow.straynet.crypto

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-128-CTR, used for [Location] in GPS mode (01) and for text fragment payloads (mode 11).
 * Spec: "IV = Signer_1 || Msg_Seq || Frag_Index", zero-padded to the 16-byte CTR block.
 */
object AesCtrCipher {
    fun buildIv(signer1: Int, msgSeq: Int, fragIndex: Int = 0): ByteArray {
        val iv = ByteArray(16)
        iv[0] = ((signer1 ushr 8) and 0xFF).toByte()
        iv[1] = (signer1 and 0xFF).toByte()
        iv[2] = ((msgSeq ushr 8) and 0xFF).toByte()
        iv[3] = (msgSeq and 0xFF).toByte()
        iv[4] = (fragIndex and 0xFF).toByte()
        // remaining 11 bytes stay zero: deterministic per (signer, seq, frag) nonce/counter.
        return iv
    }

    fun transform(kEnc: ByteArray, iv: ByteArray, input: ByteArray): ByteArray {
        require(kEnc.size == 16) { "K_enc must be 128-bit" }
        require(iv.size == 16)
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kEnc, "AES"), IvParameterSpec(iv))
        // CTR mode is its own inverse (XOR keystream), so encrypt == decrypt.
        return cipher.doFinal(input)
    }
}
