package com.meow.straynet.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class Crc8Test {
    @Test
    fun `matches the official CRC-8-MAXIM-DOW catalogue check value`() {
        // https://reveng.sourceforge.io/crc-catalogue/1-15.htm#crc.cat.crc-8-maxim-dow
        // poly=0x31 init=0x00 refin=true refout=true xorout=0x00 check=0xa1 for ASCII "123456789".
        val data = "123456789".toByteArray(Charsets.US_ASCII)
        assertEquals(0xA1, Crc8.compute(data))
    }

    @Test
    fun `empty input yields zero`() {
        assertEquals(0x00, Crc8.compute(ByteArray(0)))
    }

    @Test
    fun `single bit flip changes crc`() {
        val a = ByteArray(21) { it.toByte() }
        val b = a.copyOf().also { it[5] = (it[5].toInt() xor 0x01).toByte() }
        assert(Crc8.compute(a) != Crc8.compute(b))
    }
}
