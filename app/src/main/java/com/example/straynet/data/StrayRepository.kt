package com.example.straynet.data

import android.content.Context
import com.example.straynet.model.DeliveryState
import com.example.straynet.model.EmergencyPoint
import com.example.straynet.model.FamilyMember
import com.example.straynet.model.StatusCode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

class StrayRepository(context: Context) {

    val prefs = PreferencesManager(context)

    private val _familyMembers = MutableStateFlow<List<FamilyMember>>(emptyList())
    val familyMembers: StateFlow<List<FamilyMember>> = _familyMembers.asStateFlow()

    private val _emergencyPoints = MutableStateFlow<List<EmergencyPoint>>(emptyList())
    val emergencyPoints: StateFlow<List<EmergencyPoint>> = _emergencyPoints.asStateFlow()

    val relayedPacketsCount = MutableStateFlow(0)
    val blockedFakePacketsCount = MutableStateFlow(0)
    val activeNodesCount = MutableStateFlow(1)

    private val _ttsAlertFlow = MutableSharedFlow<String>(extraBufferCapacity = 10)
    val ttsAlertFlow: SharedFlow<String> = _ttsAlertFlow.asSharedFlow()

    private var myMsgSeqCounter = 1

    init {
        seedDemoData()
    }

    @Synchronized
    fun getNextMsgSeq(): Int {
        val seq = myMsgSeqCounter
        myMsgSeqCounter = (myMsgSeqCounter + 1) and 0xFFFF
        if (myMsgSeqCounter == 0) myMsgSeqCounter = 1
        return seq
    }

    fun addFamilyMember(name: String, familyKeyHex: String, signer1: Int): FamilyMember {
        val current = _familyMembers.value.toMutableList()
        current.removeAll { it.signer1 == signer1 || it.familyKeyHex == familyKeyHex }
        val newMember = FamilyMember(
            signer1 = signer1,
            name = name,
            familyKeyHex = familyKeyHex,
            lastStatusCode = null,
            lastStatusTimeMillis = System.currentTimeMillis()
        )
        current.add(0, newMember)
        _familyMembers.value = current
        return newMember
    }

    fun getOrAddMemberBySigner(signer1: Int, familyKeyHex: String): FamilyMember {
        val current = _familyMembers.value.toMutableList()
        val existing = current.find { it.signer1 == signer1 }
        if (existing != null) {
            return existing
        }
        val newMember = FamilyMember(
            signer1 = signer1,
            name = "Bliski (#%04X)".format(signer1),
            familyKeyHex = familyKeyHex,
            lastStatusCode = StatusCode.PAIR_HELLO,
            lastStatusTimeMillis = System.currentTimeMillis()
        )
        current.add(0, newMember)
        _familyMembers.value = current
        _ttsAlertFlow.tryEmit("Sparowano nowe urządzenie: #${"%04X".format(signer1)}")
        return newMember
    }

    fun updateMemberStatus(
        signer1: Int,
        statusCode: StatusCode,
        batteryPct: Int,
        isMoving: Boolean,
        hopCount: Int,
        locationDesc: String,
        rssi: Int,
        msgSeq: Int,
        keyVerified: Boolean
    ) {
        val current = _familyMembers.value.toMutableList()
        val index = current.indexOfFirst { it.signer1 == signer1 }
        if (index >= 0) {
            val old = current[index]
            val updated = old.copy(
                lastStatusCode = statusCode,
                lastStatusTimeMillis = System.currentTimeMillis(),
                lastBatteryPct = batteryPct,
                isMoving = isMoving,
                hopCount = hopCount,
                lastLocationDesc = locationDesc,
                lastRssi = rssi,
                lastMsgSeq = msgSeq,
                deviceInconsistent = !keyVerified
            )
            current[index] = updated
            _familyMembers.value = current
            _ttsAlertFlow.tryEmit("${old.name}: ${statusCode.labelPl}")
        }
    }

    fun updateMemberTextMessage(signer1: Int, textMessage: String) {
        val current = _familyMembers.value.toMutableList()
        val index = current.indexOfFirst { it.signer1 == signer1 }
        if (index >= 0) {
            val old = current[index]
            val updated = old.copy(
                lastTextMessage = textMessage,
                lastStatusTimeMillis = System.currentTimeMillis(),
                lastDeliveryState = DeliveryState.RECEIVED_ACK
            )
            current[index] = updated
            _familyMembers.value = current
            _ttsAlertFlow.tryEmit("Wiadomość od ${old.name}: $textMessage")
        }
    }

    fun updateMemberAck(targetSigner1: Int, targetMsgSeq: Int) {
        val current = _familyMembers.value.toMutableList()
        val index = current.indexOfFirst { it.signer1 == targetSigner1 }
        if (index >= 0) {
            val old = current[index]
            val updated = old.copy(
                lastDeliveryState = DeliveryState.RECEIVED_ACK,
                lastAckTimeMillis = System.currentTimeMillis()
            )
            current[index] = updated
            _familyMembers.value = current
            _ttsAlertFlow.tryEmit("Odebrano potwierdzenie od ${old.name}")
        }
    }

    fun markMemberSent(signer1: Int) {
        val current = _familyMembers.value.toMutableList()
        val index = current.indexOfFirst { it.signer1 == signer1 }
        if (index >= 0) {
            val old = current[index]
            current[index] = old.copy(lastDeliveryState = DeliveryState.SENT_INTO_MESH)
            _familyMembers.value = current
        }
    }

    fun markAllMembersSent() {
        val current = _familyMembers.value.map {
            it.copy(lastDeliveryState = DeliveryState.SENT_INTO_MESH)
        }
        _familyMembers.value = current
    }

    fun addEmergencyPoint(point: EmergencyPoint) {
        val current = _emergencyPoints.value.toMutableList()
        current.removeAll { it.id == point.id }
        current.add(0, point)
        _emergencyPoints.value = current
        if (point.isOfficial) {
            _ttsAlertFlow.tryEmit("Oficjalny alert sztabu: ${point.title}")
        }
    }

    fun incrementRelayedPackets() {
        relayedPacketsCount.value += 1
    }

    fun incrementBlockedFakePackets() {
        blockedFakePacketsCount.value += 1
    }

    private fun seedDemoData() {
        val sharedKey = prefs.myFamilyKeyHex

        val member1 = FamilyMember(
            signer1 = 0x1234,
            name = "Mama (Anna)",
            familyKeyHex = sharedKey,
            lastStatusCode = StatusCode.BEZPIECZNY,
            lastStatusTimeMillis = System.currentTimeMillis() - 120_000L,
            lastDeliveryState = DeliveryState.RECEIVED_ACK,
            lastAckTimeMillis = System.currentTimeMillis() - 100_000L,
            lastLocationDesc = "Schron Politechnika",
            lastBatteryPct = 85,
            isMoving = false,
            hopCount = 1,
            lastRssi = -68
        )

        val member2 = FamilyMember(
            signer1 = 0x5678,
            name = "Piotr (Brat)",
            familyKeyHex = sharedKey,
            lastStatusCode = StatusCode.SOS_UWIEZIONY,
            lastStatusTimeMillis = System.currentTimeMillis() - 30_000L,
            lastDeliveryState = DeliveryState.SENT_INTO_MESH,
            lastLocationDesc = "Zero-GPS: Stacja #402",
            lastBatteryPct = 42,
            isMoving = true,
            hopCount = 0,
            lastRssi = -55
        )

        _familyMembers.value = listOf(member1, member2)

        val point1 = EmergencyPoint(
            id = "p1",
            statusCode = StatusCode.PUNKT_WODA,
            title = "Beczkowóz Woda Pitna",
            description = "Darmowy punkt dystrybucji wody przy Rynku Głównym",
            timestampMillis = System.currentTimeMillis() - 600_000L,
            hopCount = 1,
            isOfficial = true
        )

        val point2 = EmergencyPoint(
            id = "p2",
            statusCode = StatusCode.SCHRON_OTWARTY,
            title = "Schron Politechnika",
            description = "Otwarty schron podziemny z zasilaniem z agregatu",
            timestampMillis = System.currentTimeMillis() - 1_200_000L,
            hopCount = 2,
            isOfficial = true
        )

        _emergencyPoints.value = listOf(point1, point2)
    }
}
