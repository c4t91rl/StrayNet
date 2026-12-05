package com.example.straynet

import com.example.straynet.crypto.StrayCrypto
import com.example.straynet.mesh.FragmentCarousel
import org.junit.Assert.*
import org.junit.Test

class FragmentCarouselTest {

    @Test
    fun testFragmentEncodingAndAssembly() {
        val familyKeyHex = StrayCrypto.generateFamilyKeyHex()
        val kAuth = StrayCrypto.deriveKAuth(familyKeyHex)
        val kEnc = StrayCrypto.deriveKEnc(familyKeyHex)

        val originalText = "SOS: Potrzebna pomoc przy budynku A"
        val chunked = FragmentCarousel.encodeTextMessage(
            text = originalText,
            signer1 = 0x1234,
            msgSeq = 55,
            kAuth = kAuth,
            kEnc = kEnc
        )

        val assembler = FragmentCarousel.FragmentAssembler(0x1234, 55, chunked.totalFrags)
        var assembledText: String? = null
        for (frame in chunked.frames) {
            val completed = assembler.addFrame(frame)
            if (completed) {
                assembledText = assembler.assembleText(kAuth, kEnc)
            }
        }

        assertNotNull(assembledText)
        assertEquals(originalText, assembledText)
    }
}
