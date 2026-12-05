package com.example.straynet.model

data class BlePacket(
    val address: String,
    val message: String,
    val rssi: Int,
    val timestamp: String,
    val receivedTimeMillis: Long = System.currentTimeMillis()
)
