package com.example.straynet

import com.example.straynet.util.BleUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BleUtilsTest {

    @Test
    fun testTrimToMaxUtf8Bytes() {
        val shortText = "Hello World"
        assertEquals("Hello World", BleUtils.trimToMaxUtf8Bytes(shortText, 24))

        val longText = "This is a very long string that exceeds twenty four bytes"
        val trimmed = BleUtils.trimToMaxUtf8Bytes(longText, 24)
        assertTrue(trimmed.toByteArray(Charsets.UTF_8).size <= 24)

        val unicodeText = "emergency 🆘🆘🆘🆘🆘🆘🆘"
        val trimmedUnicode = BleUtils.trimToMaxUtf8Bytes(unicodeText, 24)
        assertTrue(trimmedUnicode.toByteArray(Charsets.UTF_8).size <= 24)
    }
}
