package com.meow.straynet.protocol

/** Small helpers for reading/writing the big-endian StrayNet wire format. */
object ByteUtils {

    fun readUInt16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    fun writeUInt16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 1] = (value and 0xFF).toByte()
    }

    fun readUInt32(bytes: ByteArray, offset: Int): Long {
        var result = 0L
        for (i in 0 until 4) {
            result = (result shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }
        return result
    }

    fun writeUInt32(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = ((value ushr 24) and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 3] = (value and 0xFF).toByte()
    }

    fun readInt16(bytes: ByteArray, offset: Int): Int {
        val u = readUInt16(bytes, offset)
        return if (u >= 0x8000) u - 0x10000 else u
    }

    fun writeInt16(bytes: ByteArray, offset: Int, value: Int) {
        writeUInt16(bytes, offset, value and 0xFFFF)
    }

    fun readUInt8(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xFF
}
