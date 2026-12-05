package com.example.straynet.crypto

/**
 * CRC-8/MAXIM (also known as DOW/DALLAS CRC-8).
 * Polynomial: 0x31 (x^8 + x^5 + x^4 + 1)
 * Initial value: 0x00
 */
object CRC8 {
    private val TABLE = IntArray(256)

    init {
        for (i in 0 until 256) {
            var curr = i
            for (j in 0 until 8) {
                curr = if ((curr and 0x80) != 0) {
                    ((curr shl 1) xor 0x31) and 0xFF
                } else {
                    (curr shl 1) and 0xFF
                }
            }
            TABLE[i] = curr
        }
    }

    fun calc(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size): Int {
        var crc = 0x00
        for (i in offset until (offset + length)) {
            val data = (bytes[i].toInt() and 0xFF)
            crc = TABLE[crc xor data]
        }
        return crc and 0xFF
    }
}
