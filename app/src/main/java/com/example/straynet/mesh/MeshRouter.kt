package com.example.straynet.mesh

import android.bluetooth.BluetoothAdapter
import android.os.Handler
import android.os.Looper
import com.example.straynet.ble.StrayBleAdvertiser
import com.example.straynet.crypto.OfficialCrypto
import com.example.straynet.crypto.StrayCrypto
import com.example.straynet.data.StrayRepository
import com.example.straynet.model.EmergencyPoint
import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode
import com.example.straynet.model.StatusCode
import kotlin.random.Random

class MeshRouter(
    private val repository: StrayRepository,
    private val bluetoothAdapter: BluetoothAdapter?
) {
    val seenCache = SeenCache(1024)
    private val handler = Handler(Looper.getMainLooper())
    private val fragmentAssemblers = HashMap<String, FragmentCarousel.FragmentAssembler>()

    private fun getKeysToTry(): List<String> {
        val keys = mutableListOf<String>()
        // 1. Paired family member keys
        for (m in repository.familyMembers.value) {
            if (!keys.contains(m.familyKeyHex)) keys.add(m.familyKeyHex)
        }
        // 2. User's own family key
        val myKey = repository.prefs.myFamilyKeyHex
        if (!keys.contains(myKey)) keys.add(myKey)

        // 3. Default demo shared key for out-of-the-box testing without explicit QR pairing
        val demoKey = "0123456789abcdef0123456789abcdef"
        if (!keys.contains(demoKey)) keys.add(demoKey)

        return keys
    }

    fun processIncomingFrame(frame: Frame22B, rssi: Int) {
        // 1. Loop Elimination check via Seen-Cache
        if (seenCache.isSeenAndAdd(frame)) {
            return // Ignore duplicate
        }

        // Update active nodes count in UI
        repository.activeNodesCount.value = maxOf(repository.activeNodesCount.value, 1)

        // 2. Process based on Packet Mode
        when (frame.packetMode) {
            PacketMode.STATUS_ZERO_GPS, PacketMode.STATUS_GPS -> {
                processStatusFrame(frame, rssi)
            }
            PacketMode.OFFICIAL_ALERT -> {
                processOfficialFrame(frame)
            }
            PacketMode.FRAGMENT_TEXT -> {
                processFragmentFrame(frame)
            }
        }

        // 3. Relay Logic (Mesh Re-broadcasting)
        if (repository.prefs.meshRelayEnabled && frame.ttl > 1 && frame.hopCount < 15) {
            relayFrameWithJitter(frame)
        }
    }

    private fun processStatusFrame(frame: Frame22B, rssi: Int) {
        for (familyKeyHex in getKeysToTry()) {
            val kAuth = StrayCrypto.deriveKAuth(familyKeyHex)

            if (frame.statusCode == StatusCode.ACK_ODEBRANO) {
                val ackVerified = StrayCrypto.verifyAuthTag(
                    kAuth = kAuth,
                    receivedTag = frame.authTag,
                    statusCode = 0x7,
                    msgSeq = frame.msgSeq,
                    locationBytes = frame.locationBytes
                )
                if (ackVerified) {
                    repository.updateMemberAck(frame.signer1, frame.msgSeq)
                    return
                }
            } else {
                val verified = StrayCrypto.verifyAuthTag(
                    kAuth = kAuth,
                    receivedTag = frame.authTag,
                    statusCode = frame.statusCode.code,
                    msgSeq = frame.msgSeq,
                    locationBytes = frame.locationBytes
                )

                if (verified) {
                    val member = repository.getOrAddMemberBySigner(frame.signer1, familyKeyHex)
                    val keyVerified = (frame.signer1 == member.signer1)

                    val locDesc = if (frame.packetMode == PacketMode.STATUS_GPS) {
                        val dLat = frame.getDeltaLat().toInt() * 0.000015
                        val dLon = frame.getDeltaLon().toInt() * 0.000015
                        "GPS Δ: %.4f, %.4f".format(dLat, dLon)
                    } else {
                        val anchor = frame.getAnchorHash()
                        if (anchor != 0L) "Anchor #%08X".format(anchor) else repository.prefs.currentAnchorName
                    }

                    repository.updateMemberStatus(
                        signer1 = member.signer1,
                        statusCode = frame.statusCode,
                        batteryPct = frame.getBatteryPct(),
                        isMoving = frame.isMoving,
                        hopCount = frame.hopCount,
                        locationDesc = locDesc,
                        rssi = rssi,
                        msgSeq = frame.msgSeq,
                        keyVerified = keyVerified
                    )

                    // Generate & broadcast Reverse-ACK
                    sendReverseAck(familyKeyHex, repository.prefs.mySignerId, frame.msgSeq)
                    return
                }
            }
        }
    }

    private fun processOfficialFrame(frame: Frame22B) {
        val isValid = OfficialCrypto.verifyOfficialFrame(frame)
        if (isValid) {
            val anchorId = frame.getAnchorHash()
            val point = EmergencyPoint(
                id = "off_${frame.signer1}_${frame.msgSeq}",
                statusCode = StatusCode.OFFICIAL_ALERT,
                title = "OFICJALNY ALERT SZTABU #%04X".format(frame.signer1),
                description = "Zweryfikowany komunikat sztabu kryzysowego. Anchor ID: #%08X".format(anchorId),
                timestampMillis = System.currentTimeMillis(),
                hopCount = frame.hopCount,
                signer1 = frame.signer1,
                isOfficial = true
            )
            repository.addEmergencyPoint(point)
        } else {
            repository.incrementBlockedFakePackets()
        }
    }

    private fun processFragmentFrame(frame: Frame22B) {
        val key = "${frame.signer1}_${frame.msgSeq}"
        val assembler = fragmentAssemblers.getOrPut(key) {
            FragmentCarousel.FragmentAssembler(frame.signer1, frame.msgSeq, frame.totalFrags)
        }

        val completed = assembler.addFrame(frame)
        if (completed) {
            for (familyKeyHex in getKeysToTry()) {
                val kAuth = StrayCrypto.deriveKAuth(familyKeyHex)
                val kEnc = StrayCrypto.deriveKEnc(familyKeyHex)
                val text = assembler.assembleText(kAuth, kEnc)
                if (text != null) {
                    val member = repository.getOrAddMemberBySigner(frame.signer1, familyKeyHex)

                    repository.updateMemberTextMessage(frame.signer1, text)

                    val point = EmergencyPoint(
                        id = "msg_${frame.signer1}_${frame.msgSeq}",
                        statusCode = StatusCode.BEZPIECZNY,
                        title = "Wiadomość od ${member.name}",
                        description = text,
                        timestampMillis = System.currentTimeMillis(),
                        hopCount = frame.hopCount,
                        signer1 = frame.signer1,
                        isOfficial = false
                    )
                    repository.addEmergencyPoint(point)
                    fragmentAssemblers.remove(key)
                    break
                }
            }
        }
    }

    private fun sendReverseAck(familyKeyHex: String, mySigner1: Int, targetMsgSeq: Int) {
        val kAuth = StrayCrypto.deriveKAuth(familyKeyHex)
        val currentT = StrayCrypto.getCurrentT()
        val ackTag = StrayCrypto.computeAckAuthTag(kAuth, currentT, targetMsgSeq)

        val ackFrame = Frame22B(
            packetMode = PacketMode.STATUS_ZERO_GPS,
            critSos = false,
            isMoving = false,
            hopCount = 0,
            statusCode = StatusCode.ACK_ODEBRANO,
            batteryNibble = 15,
            signer1 = mySigner1,
            msgSeq = targetMsgSeq,
            ttl = 60,
            authTag = ackTag
        )

        StrayBleAdvertiser.advertiseFrame(
            bluetoothAdapter = bluetoothAdapter,
            frame = ackFrame,
            durationMs = 1000L
        )
    }

    private fun relayFrameWithJitter(frame: Frame22B) {
        val jitterMs = Random.nextLong(50, 250)
        handler.postDelayed({
            var locBytes = frame.locationBytes
            if (frame.packetMode == PacketMode.STATUS_ZERO_GPS && repository.prefs.currentAnchorHash != 0L) {
                locBytes = Frame22B.createLocationBytesForAnchor(repository.prefs.currentAnchorHash)
            }

            val relayedFrame = frame.copy(
                hopCount = frame.hopCount + 1,
                locationBytes = locBytes
            )

            StrayBleAdvertiser.advertiseFrame(
                bluetoothAdapter = bluetoothAdapter,
                frame = relayedFrame,
                durationMs = 600L,
                onStart = {
                    repository.incrementRelayedPackets()
                }
            )
        }, jitterMs)
    }
}
