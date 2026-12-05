package com.example.straynet.model

enum class DeliveryState {
    NOT_SENT,
    SENT_INTO_MESH,
    RECEIVED_ACK
}

data class FamilyMember(
    val signer1: Int,
    val name: String,
    val familyKeyHex: String,
    val lastStatusCode: StatusCode? = null,
    val lastStatusTimeMillis: Long = 0L,
    val lastDeliveryState: DeliveryState = DeliveryState.NOT_SENT,
    val lastAckTimeMillis: Long = 0L,
    val lastLocationDesc: String = "Brak lokalizacji",
    val lastTextMessage: String? = null,
    val lastBatteryPct: Int = 100,
    val isMoving: Boolean = false,
    val hopCount: Int = 0,
    val lastRssi: Int = -100,
    val deviceInconsistent: Boolean = false,
    val lastMsgSeq: Int = 0
)
