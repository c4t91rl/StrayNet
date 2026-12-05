package com.meow.straynet.protocol

/**
 * CRC-8/MAXIM (a.k.a. CRC-8/MAXIM-DOW, Dallas/Maxim 1-Wire CRC).
 * Polynomial 0x31 (x^8 + x^5 + x^4 + 1), reflected in/out, init 0x00, xorout 0x00.
 *
 * Implemented with the standard reflected form (bit-reversed polynomial 0x8C),
 * which is the textbook Dallas/Maxim one-wire CRC-8 algorithm and is bit-for-bit
 * equivalent to "CRC-8/MAXIM (poly 0x31, init 0x00)".
 */
object Crc8 {
    private const val REFLECTED_POLY = 0x8C

    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = 0x00
        for (i in offset until offset + length) {
            var inputByte = data[i].toInt() and 0xFF
            for (bit in 0 until 8) {
                val mix = (crc xor inputByte) and 0x01
                crc = crc ushr 1
                if (mix != 0) crc = crc xor REFLECTED_POLY
                inputByte = inputByte ushr 1
            }
        }
        return crc and 0xFF
    }
}
