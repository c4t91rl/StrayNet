package com.example.straynet.model

data class EmergencyPoint(
    val id: String,
    val statusCode: StatusCode,
    val title: String,
    val description: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val hopCount: Int = 0,
    val signer1: Int = 0,
    val isOfficial: Boolean = false
)
