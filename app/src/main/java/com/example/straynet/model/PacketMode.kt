package com.example.straynet.model

enum class PacketMode(val code: Int) {
    STATUS_ZERO_GPS(0b00),
    STATUS_GPS(0b01),
    OFFICIAL_ALERT(0b10),
    FRAGMENT_TEXT(0b11);

    companion object {
        fun fromCode(code: Int): PacketMode {
            return entries.find { it.code == (code and 0x03) } ?: STATUS_ZERO_GPS
        }
    }
}
