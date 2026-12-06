package com.meow.straynet.mesh

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import com.meow.straynet.crypto.AesCtrCipher
import com.meow.straynet.crypto.AuthTag
import com.meow.straynet.crypto.DeviceIdentity
import com.meow.straynet.crypto.DirectMessageKeyMaterial
import com.meow.straynet.crypto.Ed25519Util
import com.meow.straynet.crypto.FamilyKeyMaterial
import com.meow.straynet.crypto.OfficialCryptoPayload
import com.meow.straynet.crypto.OfficialTextKey
import com.meow.straynet.crypto.PublicCitizenKey
import com.meow.straynet.crypto.RollingTimeWindow
import com.meow.straynet.crypto.TrustedOfficialKeys
import com.meow.straynet.crypto.X25519Util
import com.meow.straynet.data.db.FamilyMemberEntity
import com.meow.straynet.data.db.MessageEntity
import com.meow.straynet.data.repository.DeviceIdentityRepository
import com.meow.straynet.data.repository.FamilyRepository
import com.meow.straynet.data.repository.MessageRepository
import com.meow.straynet.data.repository.PointsRepository
import com.meow.straynet.data.repository.SentTextMessageRepository
import com.meow.straynet.data.repository.SettingsRepository
import com.meow.straynet.mesh.ble.BleAdvertiser
import com.meow.straynet.mesh.ble.BleScanner
import com.meow.straynet.protocol.BatteryNibble
import com.meow.straynet.protocol.ByteUtils
import com.meow.straynet.protocol.DecodeResult
import com.meow.straynet.protocol.FrameCodec
import com.meow.straynet.protocol.LocationField
import com.meow.straynet.protocol.PacketMode
import com.meow.straynet.protocol.StatusCode
import com.meow.straynet.protocol.StatusFrame
import com.meow.straynet.util.KalmanFilter1D
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

data class MeshStats(
    val nearbyNodeCount: Int = 0,
    val relayedPacketCount: Int = 0,
    val blockedFakePacketCount: Int = 0,
)

/**
 * The orchestrator that wires protocol-core (frame codec, crypto, Seen-Cache, relay logic) to
 * Android's BLE advertiser/scanner, and keeps Room up to date with what the mesh observes.
 * This is intentionally the one "god object" of the mesh layer so screens/ViewModels only need
 * a single dependency to send a status, send a text, or read live mesh stats.
 */
class MeshController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val deviceIdentityRepository: DeviceIdentityRepository,
    private val familyRepository: FamilyRepository,
    private val messageRepository: MessageRepository,
    private val pointsRepository: PointsRepository,
    private val settingsRepository: SettingsRepository,
    private val sentTextMessageRepository: SentTextMessageRepository,
) {
    private val seenCache = SeenCache()
    private val relay = MeshRelay(seenCache)
    private val reassembler = FragmentReassembler()
    private val advertiser = BleAdvertiser(context)
    private val scanner = BleScanner(context)
    private val gpsLocationProvider = GpsLocationProvider(context)

    private val msgSeq = AtomicInteger(0)
    private val recentlySeenDevices = linkedSetOf<String>()

    // Tracks which outgoing Msg_Seq was our own last human-status broadcast, since Msg_Seq is a
    // single global counter shared by every frame type this device sends (statuses, texts, ACKs,
    // official alerts) — a Reverse-ACK's Target_Msg_Seq must be checked against *this*, not
    // against a family member's own lastMsgSeq (that tracks messages *from* them instead).
    @Volatile private var lastSentHumanStatusMsgSeq: Int? = null

    // BUGFIX ("jeden telefon nie jest w stanie się komunikować wcale i wysyłać rzeczy" — real
    // 3-phone testing symptom): some chipsets simply cannot transmit BLE advertisements at all
    // (receive/scan still works), and this used to fail completely silently from the user's
    // point of view. Passed straight through from BleAdvertiser so the Dashboard can show a
    // plain-language warning instead of looking like a generic, unexplained app bug.
    val bleAdvertisingSupported: Boolean get() = advertiser.isAdvertisingSupported
    val bleAdvertiseError: StateFlow<String?> = advertiser.lastAdvertiseError

    private val _stats = MutableStateFlow(MeshStats())
    val stats: StateFlow<MeshStats> = _stats.asStateFlow()

    // <20% Survival Listener (spec section 7.2): true when either the user's manual demo
    // toggle or the real battery level says so. Gates BLE TX entirely and switches BLE RX
    // into a 2s-listen/60s-sleep duty cycle instead of continuous scanning.
    private val _survivalModeActive = MutableStateFlow(false)
    val survivalModeActive: StateFlow<Boolean> = _survivalModeActive.asStateFlow()

    // Notification routing (spec section 7.1): ShieldForegroundService observes this and
    // decides whether to actually post a system notification based on NotificationMode.
    private val _incomingAlerts = MutableSharedFlow<IncomingAlertEvent>(extraBufferCapacity = 16)
    val incomingAlerts: SharedFlow<IncomingAlertEvent> = _incomingAlerts.asSharedFlow()

    private val rssiFilters = mutableMapOf<Int, KalmanFilter1D>()
    private val _rssiBySigner1 = MutableStateFlow<Map<Int, Double>>(emptyMap())
    /** Smoothed RSSI (dBm) per Signer_1, used by the SAR Radar screen (spec section 6.3). */
    val rssiBySigner1: StateFlow<Map<Int, Double>> = _rssiBySigner1.asStateFlow()

    // BUGFIX ("jak nie będzie przez dłuższy czas sygnału od członka rodziny, radar powinien się
    // wyłączać"): rssiBySigner1 above only ever grows — once a contact's phone walks out of BLE
    // range it just keeps showing their last, now-meaningless RSSI/distance forever ("frozen"
    // reading). Tracks when *any* frame from each Signer_1 last actually arrived so the SAR Radar
    // screen can detect staleness and show "sygnał utracony" instead of a stale number.
    private val _lastSeenEpochBySigner1 = MutableStateFlow<Map<Int, Long>>(emptyMap())
    val lastSeenEpochBySigner1: StateFlow<Map<Int, Long>> = _lastSeenEpochBySigner1.asStateFlow()

    @Volatile private var deviceIdentity: DeviceIdentity? = null
    @Volatile private var familyKey: FamilyKeyMaterial? = null
    @Volatile private var dmKeyPair: X25519Util.KeyPair? = null
    @Volatile private var lastBroadcastFrame: ByteArray? = null

    // BUGFIX ("co jakiś czas trzeba retransmitować status, żeby można było Geigera użyć"): RSSI
    // for the SAR Radar screen is only ever refreshed when *some* frame from that contact
    // actually arrives — a human status is normally sent once per button press, so between
    // presses a searcher's radar had nothing fresh to show at all. Keeps the exact last-sent
    // human-status frame (unchanged content, Msg_Seq included) so it can be periodically
    // re-transmitted purely as a presence beacon, independent of the resend-until-acked campaign.
    @Volatile private var lastHumanStatusFrame: ByteArray? = null

    // BUGFIX ("nie wyświetla się Schron Politechnika w moich"): this used to be a plain
    // @Volatile var with only a one-shot getter (currentAnchorHash()) and no reactive UI
    // binding anywhere — so nothing ever actually displayed it, demo button or not. Exposed as a
    // StateFlow here so the Dashboard can show "Moja lokalizacja" live, the same way a family
    // member's Anchor_Hash is shown.
    private val _myAnchorHash = MutableStateFlow<Long?>(null)
    val myAnchorHash: StateFlow<Long?> = _myAnchorHash.asStateFlow()
    private val lastKnownAnchorHash: Long? get() = _myAnchorHash.value

    // BUGFIX ("jak jest GPS, nie pokazuje coordów na main ekranie"): a GPS fix was only ever
    // fetched right at the moment of sending a status, with nothing kept around to display —
    // so the Dashboard had literally no GPS value to show even with the opt-in switch on and a
    // real fix available. Polled independently of sending (see runGpsPollLoop) purely for display.
    private val _myGpsFix = MutableStateFlow<Pair<Double, Double>?>(null)
    val myGpsFix: StateFlow<Pair<Double, Double>?> = _myGpsFix.asStateFlow()

    // Surfaced by the dashboard so a message that's too long to fit the 8-fragment carousel (or
    // that fails for any other reason) tells the user why instead of silently doing nothing —
    // or, before this fix, crashing the whole app process (TextFragmentEncoder threw
    // IllegalArgumentException from inside an un-caught scope.launch { } block).
    private val _textSendErrors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val textSendErrors: SharedFlow<String> = _textSendErrors.asSharedFlow()

    // Resend-until-acked (spec 5.2's Reverse-ACK otherwise has no consumer on the sending side):
    // a status/text broadcast keeps re-transmitting on its own, with no action needed from the
    // user, until every currently-known family member has acked it (status) or at least one has
    // (broadcast text — there's no single "the whole family" concept for an un-targeted ACK) or
    // a real timeout (MAX_SEND_ATTEMPTS) is hit. Each field below tracks the one active campaign
    // of its kind so that sending a *new* status/text/DM supersedes (cancels) any still-retrying
    // older one instead of two different messages' retries racing/overlapping on the shared BLE
    // advertising slot.
    @Volatile private var statusRetryJob: kotlinx.coroutines.Job? = null
    @Volatile private var textRetryJob: kotlinx.coroutines.Job? = null
    @Volatile private var dmRetryJob: kotlinx.coroutines.Job? = null

    private val _statusSendFeedback = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val statusSendFeedback: SharedFlow<String> = _statusSendFeedback.asSharedFlow()

    // OFFICIAL_CRYPTO (spec 4.5): the 22B status header and its detached 64B Ed25519 signature
    // (carried as a separate Fragment Carousel, see OfficialSignatureCodec) can arrive in any
    // order. Both sides are stashed here until the pair is complete and can be verified.
    private data class PendingOfficial(
        val officialAnchorOrIncidentId: Long,
        val statusCode: StatusCode,
        val msgSeq: Int,
        val hopCount: Int,
        val receivedAtEpochMillis: Long,
        val linkingDigest: ByteArray,
        val ttlMinutes: Int,
    )
    private val officialSignatureReassembler = OfficialSignatureCodec.RawSignatureReassembler()
    private val pendingOfficialFrames = mutableMapOf<Pair<Int, Int>, PendingOfficial>()
    private val completedOfficialSignatures = mutableMapOf<Pair<Int, Int>, ByteArray>()
    // Spec extension (item 4, "official alert should carry content"): the wire format has no
    // spare bytes for free text, so an optional companion Fragment Carousel — encrypted/
    // authenticated with the public, well-known OfficialTextKey, linked by the same
    // (Signer_1, Msg_Seq) as the signed status header — can arrive before, after, or during the
    // header+signature verification. This buffers a decoded text until the header row exists.
    private val pendingOfficialTexts = mutableMapOf<Pair<Int, Int>, String>()

    // BUGFIX ("nie da się wyłączyć działania aplikacji w tle"): start() used to just fire its
    // coroutines into the Application-wide `scope`, with nothing anywhere ever cancelling them —
    // so even if the foreground service were killed/stopped, BLE scanning/advertising and every
    // background loop below kept running for the lifetime of the process regardless. These Jobs
    // are now tracked so [stop] can actually cancel every one of them.
    private val runningJobs = mutableListOf<kotlinx.coroutines.Job>()
    @Volatile private var isRunning = false

    fun start() {
        if (isRunning) return
        isRunning = true
        runningJobs += scope.launch { refreshIdentity() }
        runningJobs += scope.launch {
            combine(settingsRepository.forcedSurvivalMode, batteryPercentFlow()) { forced, pct ->
                forced || pct < SURVIVAL_BATTERY_THRESHOLD_PERCENT
            }.collect { active -> _survivalModeActive.value = active }
        }
        runningJobs += scope.launch { runDutyCycledScanLoop() }
        runningJobs += scope.launch { runPointExpiryLoop() }
        runningJobs += scope.launch { runGpsPollLoop() }
        runningJobs += scope.launch { runPresenceHeartbeatLoop() }
    }

    /** Re-broadcasts this device's last-sent human status, unchanged, every
     * [PRESENCE_HEARTBEAT_INTERVAL_MS] — purely so the SAR Radar / proximity Geiger on someone
     * else's phone keeps getting a fresh RSSI reading even if nobody presses a button for a
     * while. Never runs in Survival Mode (BLE TX is fully disabled there, spec 7.2). */
    private suspend fun runPresenceHeartbeatLoop() {
        while (true) {
            delay(PRESENCE_HEARTBEAT_INTERVAL_MS)
            val frame = lastHumanStatusFrame
            if (frame != null && !_survivalModeActive.value) {
                advertiser.broadcastOnce(frame)
            }
        }
    }

    /** Keeps [myGpsFix] fresh for the Dashboard whenever the user has opted into GPS (spec 6.2) —
     * never queried otherwise, keeping the Zero-GPS-by-default pledge intact. */
    private suspend fun runGpsPollLoop() {
        while (true) {
            val enabled = settingsRepository.gpsOptIn.firstValueOrDefault(false)
            _myGpsFix.value = if (enabled) gpsLocationProvider.currentFix() else null
            delay(15_000)
        }
    }

    /** Stops every BLE scan/advertise/background loop started by [start] — the actual "turn the
     * Shield off" action, used when the user disables it from Settings or the service is torn
     * down. Safe to call even if [start] was never called. */
    fun stop() {
        isRunning = false
        runningJobs.forEach { it.cancel() }
        runningJobs.clear()
        scope.launch { advertiser.stop() }
    }

    /** Periodically deactivates points/hazards whose TTL has elapsed (spec 3.2's "pozostaly czas zycia"). */
    private suspend fun runPointExpiryLoop() {
        while (true) {
            pointsRepository.purgeExpired(System.currentTimeMillis())
            delay(POINT_EXPIRY_CHECK_INTERVAL_MS)
        }
    }

    /** Polls battery percent every 30s; cheap and avoids a dedicated BroadcastReceiver. */
    private fun batteryPercentFlow() = flow {
        while (true) {
            emit(currentBatteryPercent())
            delay(30_000)
        }
    }

    private suspend fun collectScanFrames() {
        scanner.observeFrames().collect { raw ->
            val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
            val signer1 = peekSignerForRssi(raw.frameBytes)
            // BUGFIX ("węzły w pobliżu" inflated by 1 on chipsets with BLE self-reception): a
            // phone's own scanner can pick up its own advertisement. Without this check, that
            // showed up as an extra "nearby node" that was actually just the phone itself.
            if (signer1 != identity.signer1) {
                recentlySeenDevices.add(raw.deviceAddress)
                _stats.value = _stats.value.copy(nearbyNodeCount = recentlySeenDevices.size)
                signer1?.let {
                    val filter = rssiFilters.getOrPut(it) { KalmanFilter1D() }
                    val smoothed = filter.update(raw.rssi.toDouble())
                    _rssiBySigner1.value = _rssiBySigner1.value + (it to smoothed)
                    _lastSeenEpochBySigner1.value = _lastSeenEpochBySigner1.value + (it to System.currentTimeMillis())
                }
            }
            handleIncomingFrame(raw.frameBytes)
        }
    }

    /**
     * Survival Mode (spec 7.2): continuous BLE RX normally, but a 2s-listen/60s-sleep duty
     * cycle once active, re-evaluated every cycle so it reacts promptly to mode changes.
     */
    private suspend fun runDutyCycledScanLoop() {
        kotlinx.coroutines.coroutineScope {
            while (isActive) {
                if (_survivalModeActive.value) {
                    val job = launch { collectScanFrames() }
                    delay(2_000)
                    job.cancel()
                    delay(58_000)
                } else {
                    val job = launch { collectScanFrames() }
                    while (isActive && !_survivalModeActive.value) delay(1_000)
                    job.cancel()
                }
            }
        }
    }

    private fun peekSignerForRssi(rawFrame: ByteArray): Int? =
        when (val decoded = FrameCodec.decode(rawFrame)) {
            is DecodeResult.StatusOk -> decoded.frame.signer1
            is DecodeResult.FragmentOk -> decoded.frame.signer1
            else -> null
        }

    /** Point/hazard reports (spec 3.1's "obywatelski"/citizen half of Packet_Mode 00/01,
     * Status_Code 0x8..0xD) are authenticated with [PublicCitizenKey] instead of the private,
     * per-pairing K_rodzina, so two installs that never paired with each other can still see
     * and relay each other's reported shelters/hazards/blocked roads. Personal family
     * check-ins (0x0..0x6), ACKs (0x7) and PAIR_HELLO (0xF) keep using the real shared key. */
    private fun isPointStatus(statusCode: StatusCode): Boolean = statusCode.nibble in 0x8..0xD

    private suspend fun handleIncomingFrame(rawFrame: ByteArray) {
        val relayEnabled = settingsRepository.meshRelayEnabled.firstValueOrDefault(true)
        val outcome = relay.process(rawFrame, relayEnabled)
        when (outcome) {
            is RelayOutcome.Dropped -> Unit
            is RelayOutcome.Duplicate -> Unit
            is RelayOutcome.Accepted -> {
                processAccepted(outcome.decoded)
                outcome.rebroadcast?.let { plan ->
                    // Survival Mode (spec 7.2) disables BLE TX entirely, including relaying.
                    if (!_survivalModeActive.value) {
                        scope.launch {
                            kotlinx.coroutines.delay(plan.jitterMillis)
                            advertiser.broadcastOnce(plan.frameBytes)
                            _stats.value = _stats.value.copy(relayedPacketCount = _stats.value.relayedPacketCount + 1)
                        }
                    }
                }
            }
        }
    }

    private suspend fun processAccepted(decoded: DecodeResult) {
        val family = familyKey ?: return
        val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
        when (decoded) {
            is DecodeResult.StatusOk -> {
                // BUGFIX (self-echo): a status/text frame this exact device originally broadcast
                // can loop back to it — either another phone relaying it back around the mesh, or
                // some chipsets' BLE radios picking up their own advertisement. Before this check,
                // the frame got processed exactly like a real contact's: it created a phantom
                // "Nowy kontakt" family tile showing *your own* status (since you're never in your
                // own family list), duplicated any point/hazard you'd just reported locally, and
                // even auto-ACKed itself — "przychodzą wiadomości od osoby, która wysłała, bo jest
                // odbijana jakby" was this exact bug. OFFICIAL_CRYPTO is deliberately exempt: the
                // Live Demo panel signs alerts with this device's own Signer_1 and intentionally
                // loops them straight back in (see sendOfficialAlertForDemo) so the jury demo works
                // standing alone on one phone.
                if (decoded.frame.signer1 == identity.signer1 && decoded.frame.packetMode != PacketMode.OFFICIAL_CRYPTO) {
                    return
                }
                processStatusFrame(decoded, family)
            }
            is DecodeResult.FragmentOk -> {
                if (decoded.frame.signer1 == identity.signer1 && !decoded.frame.isOfficialSignature) {
                    return
                }
                processFragmentFrame(decoded, family)
            }
            else -> Unit
        }
    }

    private suspend fun processStatusFrame(decoded: DecodeResult.StatusOk, family: FamilyKeyMaterial) {
        val frame = decoded.frame
        if (frame.packetMode == PacketMode.OFFICIAL_CRYPTO) {
            processOfficialCryptoHeader(frame)
            return
        }
        val now = System.currentTimeMillis()
        val candidateWindows = RollingTimeWindow.candidateWindows(now)
        // Point/hazard reports (spec 3.1's "obywatelski"/citizen half of Packet_Mode 00/01) are
        // authenticated with the well-known PublicCitizenKey instead of the private K_rodzina, so
        // two installs that never paired can still see each other's reported shelters/hazards —
        // see PublicCitizenKey's doc for why. Personal family status keeps using the real key.
        val isPoint = isPointStatus(frame.statusCode)
        val kAuth = if (isPoint) PublicCitizenKey.MATERIAL.kAuth else family.kAuth
        val kEnc = if (isPoint) PublicCitizenKey.MATERIAL.kEnc else family.kEnc

        // BUGFIX (the single biggest cause of "nie ma potwierdzania wiadomości żadnego"): a
        // Reverse-ACK (Status_Code 0x7) is authenticated with a *different* HMAC construction
        // (AuthTag.computeAck/verifyAck — "ACK" prefix + window + Target_Msg_Seq, no
        // Status_Code/Location bytes at all) than every other status frame
        // (AuthTag.computeStatus/verifyStatus). Every ACK this app ever sent was being checked
        // here with verifyStatus instead of verifyAck — two genuinely different byte layouts fed
        // into the same HMAC, so it could never, ever match. Every legitimate ACK silently failed
        // verification, got counted as a "Zablokowany fake pakiet", and was thrown away before
        // reaching the `ACK_ODEBRANO ->` branch below — so no sent status or text message could
        // ever show a delivery confirmation, no matter how many times it was retried.
        val verified = if (frame.statusCode == StatusCode.ACK_ODEBRANO) {
            AuthTag.verifyAck(family.kAuth, candidateWindows, frame.msgSeq, frame.authTag)
        } else {
            AuthTag.verifyStatus(kAuth, candidateWindows, frame.statusCode, frame.msgSeq, frame.locationRaw, frame.authTag)
        }

        messageRepository.log(
            MessageEntity(
                signer1 = frame.signer1,
                msgSeq = frame.msgSeq,
                packetMode = frame.packetMode.bits,
                statusCode = frame.statusCode.nibble,
                receivedAtEpochMillis = now,
                hopCount = frame.hopCount,
                verified = verified,
                isOfficial = frame.packetMode == PacketMode.OFFICIAL_CRYPTO,
            )
        )
        if (!verified) {
            _stats.value = _stats.value.copy(blockedFakePacketCount = _stats.value.blockedFakePacketCount + 1)
            return
        }

        when {
            frame.statusCode == StatusCode.ACK_ODEBRANO -> {
                // frame.msgSeq here is actually the ACK's Target_Msg_Seq (spec 3.2's field-reuse
                // for status 0x7). It must be compared against *our own* last-sent Msg_Seq, not
                // against the acking family member's lastMsgSeq — those are unrelated counters.
                if (frame.msgSeq == lastSentHumanStatusMsgSeq) {
                    familyRepository.markDelivered(frame.signer1, now)
                }
                // A completed text send can also be acked this way (see sendAck's caller in
                // processFragmentFrame) — harmless no-op if frame.msgSeq doesn't match a sent text.
                sentTextMessageRepository.markDeliveredIfOurs(frame.msgSeq, frame.signer1, now)
            }
            frame.statusCode == StatusCode.PAIR_HELLO -> {
                // Spec 4.2: Phone A auto-adds Phone B to its family list as soon as the
                // PAIR_HELLO beacon arrives, signed with the freshly-shared K_rodzina.
                familyRepository.confirmExplicitPairing(
                    signer1 = frame.signer1,
                    displayNameIfNew = "Nowy kontakt (%04x)".format(frame.signer1),
                    pairedAtEpochMillis = now,
                )
            }
            frame.statusCode.nibble in 0x8..0xD && frame.critSos -> {
                // Retraction (spec extension): Crit_SOS is meaningless for point/hazard codes
                // and never covered by the status HMAC, so it's repurposed here purely as a
                // "retract this report" flag, with Msg_Seq field-reused to carry the *original*
                // report's Msg_Seq (exactly how ACK_ODEBRANO reuses Msg_Seq as Target_Msg_Seq).
                pointsRepository.retractByReport(frame.signer1, frame.msgSeq)
            }
            frame.statusCode.nibble in 0x8..0xD -> {
                // Spec 3.2's Location field is shared by every Packet_Mode 00/01 status, so a
                // reported point/hazard can carry either an Anchor_Hash or real GPS, exactly
                // like a human status — previously only Anchor_Hash was ever decoded here.
                val anchorHash = (frame.location as? LocationField.AnchorHash)?.hash
                val gpsDelta = decodeGpsDelta(frame.location, kEnc, frame.signer1, frame.msgSeq)
                pointsRepository.reportPoint(
                    statusCode = frame.statusCode.nibble,
                    anchorHash = anchorHash,
                    deltaLat = gpsDelta?.deltaLat,
                    deltaLon = gpsDelta?.deltaLon,
                    label = frame.statusCode.name,
                    reporterSigner1 = frame.signer1,
                    reportedAtEpochMillis = now,
                    ttlMinutes = frame.ttlMinutes,
                    hopCount = frame.hopCount,
                    reporterMsgSeq = frame.msgSeq,
                )
                _incomingAlerts.tryEmit(
                    IncomingAlertEvent(IncomingAlertKind.POINT_OR_HAZARD, "Nowy punkt/zagrożenie", frame.statusCode.name)
                )
            }
            frame.statusCode.isHumanStatus -> {
                val existing = familyRepository.findBySigner1(frame.signer1)
                val location = frame.location
                // Spec 6.2: mode 01 carries AES-CTR-encrypted delta-coordinates under K_enc;
                // decrypt them here so the dashboard can show a real GPS-derived position.
                val gpsDelta = decodeGpsDelta(location, family.kEnc, frame.signer1, frame.msgSeq)
                familyRepository.applyStatusUpdate(
                    signer1 = frame.signer1,
                    displayNameIfNew = existing?.displayName ?: "Nowy kontakt",
                    statusCode = frame.statusCode.nibble,
                    msgSeq = frame.msgSeq,
                    updatedAtEpochMillis = now,
                    batteryPercent = BatteryNibble.toPercent(frame.batteryNibble),
                    hopCount = frame.hopCount,
                    isMoving = frame.isMoving,
                    critSos = frame.critSos,
                    anchorHash = (location as? LocationField.AnchorHash)?.hash,
                    deltaLat = gpsDelta?.deltaLat,
                    deltaLon = gpsDelta?.deltaLon,
                )
                sendAck(targetSigner1 = frame.signer1, targetMsgSeq = frame.msgSeq, family = family)
                val who = existing?.displayName ?: "Nowy kontakt"
                _incomingAlerts.tryEmit(
                    IncomingAlertEvent(
                        kind = if (frame.critSos) IncomingAlertKind.FAMILY_CRITICAL else IncomingAlertKind.FAMILY_STATUS,
                        title = "Rodzina: $who",
                        body = frame.statusCode.name,
                    )
                )
            }
        }
    }

    private suspend fun processFragmentFrame(decoded: DecodeResult.FragmentOk, family: FamilyKeyMaterial) {
        if (decoded.frame.isOfficialSignature) {
            processOfficialSignatureFragment(decoded.frame)
            return
        }
        // The wire format has no spare bit to flag "this carousel is a private DM, not a family
        // broadcast" (spec 3.1's Flags byte is already fully used) — so collection is key-agnostic
        // (see FragmentReassembler.collect), and we only find out which it was by trying the
        // shared family key first, then every paired contact's private per-pair key in turn.
        when (val collected = reassembler.collect(decoded.frame)) {
            FragmentReassembler.CollectResult.AwaitingMoreFragments -> Unit
            is FragmentReassembler.CollectResult.Ready -> {
                val groupPlaintext = FragmentReassembler.tryDecrypt(family.kAuth, family.kEnc, collected.reassembled)
                if (groupPlaintext != null) {
                    val text = String(groupPlaintext, Charsets.UTF_8)
                    messageRepository.log(
                        MessageEntity(
                            signer1 = decoded.frame.signer1,
                            msgSeq = decoded.frame.msgSeq,
                            packetMode = PacketMode.TEXT_FRAGMENT.bits,
                            statusCode = StatusCode.BEZPIECZNY.nibble,
                            receivedAtEpochMillis = System.currentTimeMillis(),
                            hopCount = decoded.frame.hopCount,
                            verified = true,
                            isOfficial = false,
                            textContent = text,
                            isDirect = false,
                        )
                    )
                    val who = familyRepository.findBySigner1(decoded.frame.signer1)?.displayName ?: "Nowy kontakt"
                    _incomingAlerts.tryEmit(IncomingAlertEvent(IncomingAlertKind.TEXT_MESSAGE, "Wiadomość od: $who", text))
                    // Spec 5.2 only spells out Reverse-ACK for human statuses, but Msg_Seq is
                    // unique per device regardless of frame type, so the same mechanism tells a
                    // text sender their message actually reassembled somewhere instead of leaving
                    // them guessing.
                    sendAck(targetSigner1 = decoded.frame.signer1, targetMsgSeq = decoded.frame.msgSeq, family = family)
                    return
                }

                val dmResult = tryDecryptAsDirectMessage(collected.reassembled)
                if (dmResult != null) {
                    val (sender, plaintext) = dmResult
                    val text = String(plaintext, Charsets.UTF_8)
                    messageRepository.log(
                        MessageEntity(
                            signer1 = decoded.frame.signer1,
                            msgSeq = decoded.frame.msgSeq,
                            packetMode = PacketMode.TEXT_FRAGMENT.bits,
                            statusCode = StatusCode.BEZPIECZNY.nibble,
                            receivedAtEpochMillis = System.currentTimeMillis(),
                            hopCount = decoded.frame.hopCount,
                            verified = true,
                            isOfficial = false,
                            textContent = text,
                            isDirect = true,
                        )
                    )
                    _incomingAlerts.tryEmit(
                        IncomingAlertEvent(IncomingAlertKind.TEXT_MESSAGE, "🔒 Prywatna wiadomość od: ${sender.displayName}", text)
                    )
                    sendAck(targetSigner1 = decoded.frame.signer1, targetMsgSeq = decoded.frame.msgSeq, family = family)
                    return
                }

                val officialTextPlaintext = FragmentReassembler.tryDecrypt(
                    OfficialTextKey.MATERIAL.kAuth, OfficialTextKey.MATERIAL.kEnc, collected.reassembled,
                )
                if (officialTextPlaintext != null) {
                    val text = String(officialTextPlaintext, Charsets.UTF_8)
                    val key = decoded.frame.signer1 to decoded.frame.msgSeq
                    // The header row might already be verified+inserted (attach now), or might
                    // still be in flight (buffer it — resolveOfficialCrypto flushes this map once
                    // its row exists).
                    messageRepository.attachOfficialText(decoded.frame.signer1, decoded.frame.msgSeq, text)
                    pendingOfficialTexts[key] = text
                    return
                }

                // Neither the shared family key, any known contact's private key, nor the public
                // official-alert text key could verify this carousel's HMAC digest — either
                // genuinely forged, or addressed to a pairing this device doesn't hold (e.g. a DM
                // between two other family members).
                _stats.value = _stats.value.copy(blockedFakePacketCount = _stats.value.blockedFakePacketCount + 1)
            }
        }
    }

    /**
     * Tries every paired contact whose X25519 public key we captured at pairing time (spec
     * extension, "wyślij prywatnie") against [reassembled], deriving a fresh per-pair key each
     * time with [DirectMessageKeyMaterial.fromKeyExchange]. This is genuinely private: even a
     * fellow family member who holds the exact same K_rodzina cannot derive this pair's key,
     * because it depends on this device's own DM private key, which never leaves the device.
     */
    private suspend fun tryDecryptAsDirectMessage(
        reassembled: FragmentReassembler.Reassembled,
    ): Pair<FamilyMemberEntity, ByteArray>? {
        val ourPrivateKey = (dmKeyPair ?: deviceIdentityRepository.ensureDmKeyPair().also { dmKeyPair = it }).privateKey
        val candidates = familyRepository.allWithDmKey()
        for (contact in candidates) {
            val theirPublicKeyHex = contact.peerDmPublicKeyHex ?: continue
            val pairKey = DirectMessageKeyMaterial.fromKeyExchange(ourPrivateKey, hexToBytes(theirPublicKeyHex))
            val plaintext = FragmentReassembler.tryDecrypt(pairKey.kAuth, pairKey.kEnc, reassembled)
            if (plaintext != null) return contact to plaintext
        }
        return null
    }

    /**
     * OFFICIAL_CRYPTO status header (spec 4.5): can't be verified by itself (its 8-byte
     * Auth_Tag slot only holds a linking digest, not a full HMAC/signature). Stash it until
     * the matching Ed25519 signature carousel completes, in either arrival order.
     */
    private fun processOfficialCryptoHeader(frame: StatusFrame) {
        val officialId = (frame.location as LocationField.OfficialAnchorOrIncidentId).id
        val key = frame.signer1 to frame.msgSeq
        val pending = PendingOfficial(
            officialAnchorOrIncidentId = officialId,
            statusCode = frame.statusCode,
            msgSeq = frame.msgSeq,
            hopCount = frame.hopCount,
            receivedAtEpochMillis = System.currentTimeMillis(),
            linkingDigest = frame.authTag,
            ttlMinutes = frame.ttlMinutes,
        )
        pendingOfficialFrames[key] = pending
        completedOfficialSignatures.remove(key)?.let { signature ->
            scope.launch { resolveOfficialCrypto(key, pending, signature) }
        }
    }

    private suspend fun processOfficialSignatureFragment(frame: com.meow.straynet.protocol.FragmentFrame) {
        val signature = officialSignatureReassembler.addFragment(frame) ?: return
        val key = frame.signer1 to frame.msgSeq
        val pending = pendingOfficialFrames[key]
        if (pending == null) {
            completedOfficialSignatures[key] = signature
            return
        }
        resolveOfficialCrypto(key, pending, signature)
    }

    /** Verifies the linking digest + real Ed25519 signature once both halves have arrived. */
    private suspend fun resolveOfficialCrypto(key: Pair<Int, Int>, pending: PendingOfficial, signature: ByteArray) {
        pendingOfficialFrames.remove(key)
        val verified = RollingTimeWindow.candidateWindows().any { window ->
            val payload = OfficialCryptoPayload.signedPayload(
                pending.officialAnchorOrIncidentId, pending.statusCode, pending.msgSeq, window,
            )
            OfficialCryptoPayload.verifyLinkingDigest(payload, signature, pending.linkingDigest) &&
                Ed25519Util.verify(payload, signature, TrustedOfficialKeys.TRUSTED_PUBLIC_KEY)
        }
        messageRepository.log(
            MessageEntity(
                signer1 = key.first,
                msgSeq = key.second,
                packetMode = PacketMode.OFFICIAL_CRYPTO.bits,
                statusCode = pending.statusCode.nibble,
                receivedAtEpochMillis = pending.receivedAtEpochMillis,
                hopCount = pending.hopCount,
                verified = verified,
                isOfficial = true,
            )
        )
        if (!verified) {
            _stats.value = _stats.value.copy(blockedFakePacketCount = _stats.value.blockedFakePacketCount + 1)
            return
        }
        // A companion free-text carousel (see pendingOfficialTexts doc) may have already arrived
        // and decoded before this header+signature pair finished verifying.
        pendingOfficialTexts.remove(key)?.let { text ->
            messageRepository.attachOfficialText(key.first, key.second, text)
        }
        _incomingAlerts.tryEmit(
            IncomingAlertEvent(IncomingAlertKind.OFFICIAL, "ZWERYFIKOWANO: SZTAB KRYZYSOWY", pending.statusCode.name)
        )
        if (pending.statusCode.nibble in 0x8..0xD) {
            pointsRepository.reportPoint(
                statusCode = pending.statusCode.nibble,
                anchorHash = null,
                deltaLat = null,
                deltaLon = null,
                label = pending.statusCode.name,
                reporterSigner1 = key.first,
                reportedAtEpochMillis = pending.receivedAtEpochMillis,
                ttlMinutes = pending.ttlMinutes,
                hopCount = pending.hopCount,
            )
        }
    }

    private suspend fun sendAck(targetSigner1: Int, targetMsgSeq: Int, family: FamilyKeyMaterial) {
        if (_survivalModeActive.value) return // Spec 7.2: BLE TX fully disabled in Survival Mode.
        val identity = deviceIdentity ?: return
        val window = RollingTimeWindow.currentWindow()
        val authTag = AuthTag.computeAck(family.kAuth, window, targetMsgSeq)
        val frame = StatusFrame(
            packetMode = PacketMode.STATUS_ANCHOR,
            critSos = false,
            isMoving = false,
            hopCount = 0,
            statusCode = StatusCode.ACK_ODEBRANO,
            batteryNibble = currentBatteryNibble(),
            signer1 = identity.signer1,
            msgSeq = targetMsgSeq,
            ttlMinutes = 30,
            locationRaw = LocationField.AnchorHash(lastKnownAnchorHash ?: 0L).toBytes(),
            authTag = authTag,
        )
        advertiser.broadcastBurst(FrameCodec.encodeStatus(frame))
    }

    /** Main "send my status" entry point used by the dashboard's quick-action buttons. */
    fun sendStatus(statusCode: StatusCode, critSos: Boolean, isMoving: Boolean, ttlMinutes: Int = 60) {
        // Spec 7.2 extension ("tryb poniżej 20% musi działać inaczej, żeby móc się komunikować"):
        // Survival Mode disables *routine* TX (periodic retries, relaying) to save battery, but a
        // user explicitly pressing SOS/Duress at 15% battery needs that single call for help to
        // actually go out, not silence. Only this one explicit critSos send is let through — no
        // retry campaign follows it (retryStatusUntilAcked below still bails out immediately once
        // it sees Survival Mode active), so it costs one broadcast, not a battery-draining loop.
        if (_survivalModeActive.value && !critSos) return
        // A fresh human-status send supersedes any still-retrying earlier one (points/PAIR_HELLO/
        // ACK frames below never populate this job in the first place, so reporting a point never
        // interrupts an in-flight "BEZPIECZNY" retry campaign, and vice versa).
        if (statusCode.isHumanStatus) statusRetryJob?.cancel()
        val job = scope.launch {
            val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }

            // BUGFIX: broadcasting was always allowed even with zero paired family members — the
            // frame would go out into a shared K_rodzina nobody else holds yet, so literally
            // nobody could ever receive or decrypt it. That's not a security hole (nothing is
            // actually exposed), but it's pointless and confusing ("why did it say 'wysłano' when
            // I'm not paired with anyone?"), so this now short-circuits with an explicit reason
            // instead of silently radiating a message into the void. Non-human-status sends
            // (point reports, PAIR_HELLO, the automatic ACK) aren't guarded by this, since
            // PAIR_HELLO's entire job is to establish that very first pairing.
            if (statusCode.isHumanStatus && familyRepository.observeAll().first().isEmpty()) {
                _statusSendFeedback.tryEmit("⚠ Brak sparowanych osób — nikt nie odbierze tej wiadomości. Sparuj się najpierw w zakładce „Parowanie”.")
                return@launch
            }

            val family = familyKey ?: deviceIdentityRepository.ensureFamilyKey().also { familyKey = it }
            // Defensive: points/hazards are normally sent through reportPoint() (which uses
            // PublicCitizenKey directly), but if a point-range status ever reaches this generic
            // path, authenticate it with the same public key so it isn't broadcast with a
            // private key nobody un-paired can verify.
            val isPoint = isPointStatus(statusCode)
            val kAuth = if (isPoint) PublicCitizenKey.MATERIAL.kAuth else family.kAuth
            val kEnc = if (isPoint) PublicCitizenKey.MATERIAL.kEnc else family.kEnc
            val window = RollingTimeWindow.currentWindow()
            val seq = msgSeq.incrementAndGet()

            // Every fresh human-status broadcast starts a new delivery race: nobody has acked
            // *this* Msg_Seq yet, so clear any stale "✅✅ Odebrane" left over from the previous one.
            if (statusCode.isHumanStatus) {
                lastSentHumanStatusMsgSeq = seq
                familyRepository.resetDeliveryPending()
            }

            val gpsEnabled = settingsRepository.gpsOptIn.firstValueOrDefault(false)
            val (packetMode, locationBytes) = resolveLocation(gpsEnabled, kEnc)

            val authTag = AuthTag.computeStatus(kAuth, window, statusCode, seq, locationBytes)
            val frame = StatusFrame(
                packetMode = packetMode,
                critSos = critSos,
                isMoving = isMoving,
                hopCount = 0,
                statusCode = statusCode,
                batteryNibble = currentBatteryNibble(),
                signer1 = identity.signer1,
                msgSeq = seq,
                ttlMinutes = ttlMinutes,
                locationRaw = locationBytes,
                authTag = authTag,
            )
            val encoded = FrameCodec.encodeStatus(frame)
            lastBroadcastFrame = encoded
            if (statusCode.isHumanStatus) lastHumanStatusFrame = encoded
            // BUGFIX: PAIR_HELLO (and any point-range code sent through this generic path) isn't
            // a "human status", so it never got retryStatusUntilAcked's resend campaign below —
            // a single ~1.2s broadcastOnce was its only chance to be caught by the other phone's
            // scanner, which made pairing itself flaky on real devices.
            advertiser.broadcastBurst(encoded)

            if (statusCode.isHumanStatus) {
                retryStatusUntilAcked(seq, encoded)
            }
        }
        if (statusCode.isHumanStatus) statusRetryJob = job
    }

    /**
     * Keeps re-broadcasting the exact same already-signed [encoded] frame — content never
     * changes between attempts, only the transmission — every [STATUS_RETRY_INTERVAL_MS] until
     * every currently-paired family member has sent back a Reverse-ACK for [seq], or
     * [MAX_SEND_ATTEMPTS] is reached. This is what makes "BEZPIECZNY"/"SOS UWIĘZIONY" actually
     * reliable on a lossy, single-advertising-slot BLE mesh instead of a fire-and-forget blip the
     * user has no way to tell actually landed anywhere.
     */
    private suspend fun retryStatusUntilAcked(seq: Int, encoded: ByteArray) {
        var attempt = 1
        while (attempt < MAX_SEND_ATTEMPTS) {
            delay(STATUS_RETRY_INTERVAL_MS)
            if (_survivalModeActive.value) return // BLE TX got disabled mid-campaign; stop trying.
            if (seq != lastSentHumanStatusMsgSeq) return // a newer status superseded this one.
            val members = familyRepository.observeAll().first()
            if (members.isNotEmpty() && members.all { it.deliveredAckEpochMillis != null }) {
                _statusSendFeedback.tryEmit("✅ Potwierdzono odbiór przez wszystkich (%d/%d).".format(members.size, members.size))
                return
            }
            attempt++
            advertiser.broadcastOnce(encoded)
            val ackedCount = members.count { it.deliveredAckEpochMillis != null }
            _statusSendFeedback.tryEmit(
                "📡 Brak pełnego potwierdzenia (%d/%d) — ponawiam (próba %d/%d)…".format(
                    ackedCount, members.size, attempt, MAX_SEND_ATTEMPTS,
                )
            )
        }
        if (seq != lastSentHumanStatusMsgSeq) return
        val members = familyRepository.observeAll().first()
        val ackedCount = members.count { it.deliveredAckEpochMillis != null }
        if (members.isEmpty() || ackedCount < members.size) {
            _statusSendFeedback.tryEmit(
                "⚠ Brak pełnego potwierdzenia odbioru po $MAX_SEND_ATTEMPTS próbach (%d/%d odebrało).".format(ackedCount, members.size)
            )
        }
    }

    private suspend fun resolveLocation(gpsEnabled: Boolean, kEnc: ByteArray): Pair<PacketMode, ByteArray> {
        if (!gpsEnabled) {
            return PacketMode.STATUS_ANCHOR to LocationField.AnchorHash(lastKnownAnchorHash ?: 0L).toBytes()
        }
        // Spec 6.2: only ever queried when the user explicitly opted in. Falls back to the
        // Zero-GPS anchor mode if no fix is available yet (e.g. first cold GPS lock pending).
        val fix = gpsLocationProvider.currentFix()
            ?: return PacketMode.STATUS_ANCHOR to LocationField.AnchorHash(lastKnownAnchorHash ?: 0L).toBytes()

        val delta = com.meow.straynet.protocol.GpsLocationCodec.encodeDelta(fix.first, fix.second)
        val plaintextDelta = com.meow.straynet.protocol.GpsLocationCodec.deltaToPlaintextBytes(delta)
        val iv = AesCtrCipher.buildIv(deviceIdentity?.signer1 ?: 0, msgSeq.get())
        val encrypted = AesCtrCipher.transform(kEnc, iv, plaintextDelta)
        return PacketMode.STATUS_GPS to encrypted
    }

    /** Decrypts an incoming Location field's GPS delta, if (and only if) it's GPS mode (spec 6.2). */
    private fun decodeGpsDelta(
        location: LocationField?,
        kEnc: ByteArray,
        signer1: Int,
        msgSeq: Int,
    ): com.meow.straynet.protocol.GpsLocationCodec.Delta? {
        val coords = location as? LocationField.EncryptedCoords ?: return null
        val iv = AesCtrCipher.buildIv(signer1, msgSeq)
        val plaintext = AesCtrCipher.transform(kEnc, iv, coords.cipherBytes)
        return runCatching { com.meow.straynet.protocol.GpsLocationCodec.plaintextBytesToDelta(plaintext) }.getOrNull()
    }

    /** Local (unencrypted) snapshot of "where am I right now", used for points/hazards the user
     * reports themselves — reuses the exact same GPS-opt-in/anchor-fallback rule as [resolveLocation]
     * so what gets shown locally matches what actually goes out over the air (spec 6.1/6.2). */
    data class LocationSnapshot(val anchorHash: Long?, val deltaLat: Int?, val deltaLon: Int?)

    suspend fun currentLocationSnapshot(): LocationSnapshot {
        val gpsEnabled = settingsRepository.gpsOptIn.firstValueOrDefault(false)
        if (gpsEnabled) {
            val fix = gpsLocationProvider.currentFix()
            if (fix != null) {
                val delta = com.meow.straynet.protocol.GpsLocationCodec.encodeDelta(fix.first, fix.second)
                return LocationSnapshot(anchorHash = null, deltaLat = delta.deltaLat, deltaLon = delta.deltaLon)
            }
        }
        return LocationSnapshot(anchorHash = lastKnownAnchorHash, deltaLat = null, deltaLon = null)
    }

    /** Sends a short text message as a 22B Fragment Carousel broadcast loop (spec 2.2),
     * readable by the whole family (shared K_rodzina) — see [sendDirectText] for a private,
     * single-recipient alternative. */
    fun sendText(plainText: String, ttlMinutes: Int = 60) {
        if (_survivalModeActive.value) return // Spec 7.2: BLE TX fully disabled in Survival Mode.
        val plaintextBytes = plainText.toByteArray(Charsets.UTF_8)
        val maxBytes = TextFragmentEncoder.maxPlaintextBytes(TextFragmentEncoder.MAX_FRAGMENTS)
        if (plaintextBytes.size > maxBytes) {
            // BUGFIX: this used to be let through all the way into TextFragmentEncoder.encode(),
            // which throws IllegalArgumentException for anything over 92 UTF-8 bytes — uncaught
            // inside this fire-and-forget scope.launch { } (applicationScope has no
            // CoroutineExceptionHandler), crashing the entire app process on every "message too
            // long" send instead of just rejecting the one message.
            _textSendErrors.tryEmit("⚠ Wiadomość za długa: max $maxBytes bajtów (wpisano ${plaintextBytes.size}).")
            return
        }
        // A fresh broadcast text supersedes any still-retrying earlier one — only one "campaign"
        // of resends should ever be in flight for this device's own un-targeted text messages.
        textRetryJob?.cancel()
        val job = scope.launch {
            try {
                // BUGFIX: broadcasting a text with zero paired family members meant nobody could
                // ever hold the K_rodzina needed to decrypt it — same class of bug as sendStatus's
                // guard above, just never applied to text messages before this fix ("dlaczego
                // można wysyłać wiadomości, jak się nie jest sparowanym z kimś?").
                if (familyRepository.observeAll().first().isEmpty()) {
                    _textSendErrors.tryEmit("⚠ Brak sparowanych osób — nikt nie odbierze tej wiadomości. Sparuj się najpierw w zakładce „Parowanie”.")
                    return@launch
                }
                val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
                val family = familyKey ?: deviceIdentityRepository.ensureFamilyKey().also { familyKey = it }
                val window = RollingTimeWindow.currentWindow()
                val seq = msgSeq.incrementAndGet()

                sentTextMessageRepository.recordSent(seq, plainText, System.currentTimeMillis(), recipientSigner1 = null)

                val fragments = TextFragmentEncoder.encode(
                    plaintextUtf8 = plaintextBytes,
                    kAuth = family.kAuth,
                    kEnc = family.kEnc,
                    signer1 = identity.signer1,
                    msgSeq = seq,
                    ttlMinutes = ttlMinutes,
                    window = window,
                )
                val frameBytes = fragments.map { FrameCodec.encodeFragment(it) }
                advertiser.runFragmentCarousel(frameBytes)
                retryTextUntilAcked(seq, frameBytes, isDirect = false)
            } catch (e: IllegalArgumentException) {
                // Defense-in-depth: the length check above should already prevent this, but a
                // crash here is strictly worse than a friendly error, so never let this
                // particular failure mode take down the whole app again.
                _textSendErrors.tryEmit("⚠ Nie udało się wysłać wiadomości: ${e.message}")
            }
        }
        textRetryJob = job
    }

    /**
     * Keeps re-running the exact same already-encrypted [frameBytes] fragment carousel — content
     * never changes between attempts, only the transmission, so a slower/faster re-broadcast can
     * never race with a content change — every [TEXT_RETRY_INTERVAL_MS] until someone sends back
     * a Reverse-ACK for [seq], or [MAX_SEND_ATTEMPTS] is reached. There's no single "whole family"
     * concept for an un-targeted text the way there is for a status, so one ACK from anyone is
     * enough to stop (a DM only ever has the one intended recipient anyway).
     */
    private suspend fun retryTextUntilAcked(seq: Int, frameBytes: List<ByteArray>, isDirect: Boolean) {
        var attempt = 1
        val kind = if (isDirect) "prywatnej wiadomości" else "wiadomości"
        while (attempt < MAX_SEND_ATTEMPTS) {
            delay(TEXT_RETRY_INTERVAL_MS)
            if (_survivalModeActive.value) return
            if (sentTextMessageRepository.isDelivered(seq)) {
                _textSendErrors.tryEmit("✅ Potwierdzono odbiór $kind.")
                return
            }
            attempt++
            advertiser.runFragmentCarousel(frameBytes)
            _textSendErrors.tryEmit("📡 Brak potwierdzenia odbioru $kind — ponawiam (próba $attempt/$MAX_SEND_ATTEMPTS)…")
        }
        if (!sentTextMessageRepository.isDelivered(seq)) {
            _textSendErrors.tryEmit("⚠ Brak potwierdzenia odbioru $kind po $MAX_SEND_ATTEMPTS próbach.")
        }
    }

    /**
     * "Wyślij prywatnie" (spec extension): sends a text carousel that only [recipientSigner1] can
     * decrypt, using a per-pair X25519-derived key (see [DirectMessageKeyMaterial]) instead of
     * the shared family key — so even other family members who hold K_rodzina, and who see this
     * ciphertext relayed through the mesh exactly like any other frame, cannot read it. Requires
     * having captured that contact's X25519 public key at pairing time (fresh QR code, spec 4.2's
     * `dm=` field); older pairings made before this feature existed need to re-pair once.
     */
    fun sendDirectText(recipientSigner1: Int, plainText: String, ttlMinutes: Int = 60) {
        if (_survivalModeActive.value) return
        val plaintextBytes = plainText.toByteArray(Charsets.UTF_8)
        val maxBytes = TextFragmentEncoder.maxPlaintextBytes(TextFragmentEncoder.MAX_FRAGMENTS)
        if (plaintextBytes.size > maxBytes) {
            _textSendErrors.tryEmit("⚠ Wiadomość za długa: max $maxBytes bajtów (wpisano ${plaintextBytes.size}).")
            return
        }
        dmRetryJob?.cancel()
        val job = scope.launch {
            try {
                val contact = familyRepository.findBySigner1(recipientSigner1)
                val theirPublicKeyHex = contact?.peerDmPublicKeyHex
                if (contact == null || theirPublicKeyHex == null) {
                    _textSendErrors.tryEmit(
                        "⚠ Brak klucza prywatnej wiadomości dla tej osoby — poproś o ponowne zeskanowanie kodu QR."
                    )
                    return@launch
                }
                val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
                val ourPrivateKey = (dmKeyPair ?: deviceIdentityRepository.ensureDmKeyPair().also { dmKeyPair = it }).privateKey
                val pairKey = DirectMessageKeyMaterial.fromKeyExchange(ourPrivateKey, hexToBytes(theirPublicKeyHex))
                val window = RollingTimeWindow.currentWindow()
                val seq = msgSeq.incrementAndGet()

                sentTextMessageRepository.recordSent(seq, plainText, System.currentTimeMillis(), recipientSigner1 = recipientSigner1)

                val fragments = TextFragmentEncoder.encode(
                    plaintextUtf8 = plaintextBytes,
                    kAuth = pairKey.kAuth,
                    kEnc = pairKey.kEnc,
                    signer1 = identity.signer1,
                    msgSeq = seq,
                    ttlMinutes = ttlMinutes,
                    window = window,
                )
                val frameBytes = fragments.map { FrameCodec.encodeFragment(it) }
                advertiser.runFragmentCarousel(frameBytes)
                retryTextUntilAcked(seq, frameBytes, isDirect = true)
            } catch (e: IllegalArgumentException) {
                _textSendErrors.tryEmit("⚠ Nie udało się wysłać prywatnej wiadomości: ${e.message}")
            }
        }
        dmRetryJob = job
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    /**
     * Duress-PIN aware "I'm safe" button (spec section 4.4). Returns the real [DuressPin.Outcome]
     * so the caller can tell a genuinely wrong PIN apart from Genuine/Duress — only the latter two
     * should show the "Wysłano: JESTEM BEZPIECZNY" confirmation; Rejected must not fake success.
     */
    suspend fun sendSafeStatusWithPin(enteredPin: String): com.meow.straynet.crypto.DuressPin.Outcome {
        val configured = deviceIdentityRepository.configuredPin.firstValueOrDefault("1234")
        val outcome = com.meow.straynet.crypto.DuressPin.evaluate(enteredPin, configured)
        com.meow.straynet.crypto.DuressPin.resolveTransmission(outcome)?.let { (statusCode, critSos) ->
            sendStatus(statusCode = statusCode, critSos = critSos, isMoving = false)
        }
        return outcome
    }

    /** Re-reads Device_UUID/Signer_1 and K_rodzina from storage (e.g. right after pairing). */
    suspend fun refreshIdentity() {
        deviceIdentity = deviceIdentityRepository.ensureDeviceIdentity()
        familyKey = deviceIdentityRepository.ensureFamilyKey()
    }

    /** Sent immediately after scanning (or being scanned via) a pairing QR code (spec 4.2). */
    fun sendPairHello() {
        sendStatus(statusCode = StatusCode.PAIR_HELLO, critSos = false, isMoving = false, ttlMinutes = 15)
    }

    /**
     * Centralized "report a point/hazard" entry point (Alerts screen's 1-click chips). Owns the
     * *entire* flow — one freshly-generated Msg_Seq used for both the local Room row and the
     * broadcast frame — specifically so a later [retractPoint] call for the same local row can
     * carry that exact Msg_Seq back out and have every other phone match it to the right report.
     * Previously the Alerts ViewModel inserted into Room with no Msg_Seq at all while this class
     * generated an entirely different one for the wire frame, so there was no way to correlate
     * the two after the fact.
     */
    suspend fun reportPoint(statusCode: StatusCode, ttlMinutes: Int = 180): Long {
        val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
        val window = RollingTimeWindow.currentWindow()
        val seq = msgSeq.incrementAndGet()
        val location = currentLocationSnapshot()
        val kAuth = PublicCitizenKey.MATERIAL.kAuth
        val kEnc = PublicCitizenKey.MATERIAL.kEnc

        val (packetMode, locationBytes) = if (location.deltaLat != null && location.deltaLon != null) {
            val delta = com.meow.straynet.protocol.GpsLocationCodec.Delta(location.deltaLat, location.deltaLon)
            val plaintextDelta = com.meow.straynet.protocol.GpsLocationCodec.deltaToPlaintextBytes(delta)
            val iv = AesCtrCipher.buildIv(identity.signer1, seq)
            PacketMode.STATUS_GPS to AesCtrCipher.transform(kEnc, iv, plaintextDelta)
        } else {
            PacketMode.STATUS_ANCHOR to LocationField.AnchorHash(location.anchorHash ?: 0L).toBytes()
        }

        val rowId = pointsRepository.reportPoint(
            statusCode = statusCode.nibble,
            anchorHash = location.anchorHash,
            deltaLat = location.deltaLat,
            deltaLon = location.deltaLon,
            label = statusCode.name,
            reporterSigner1 = identity.signer1,
            reportedAtEpochMillis = System.currentTimeMillis(),
            ttlMinutes = ttlMinutes,
            reporterMsgSeq = seq,
        )

        if (!_survivalModeActive.value) {
            val authTag = AuthTag.computeStatus(kAuth, window, statusCode, seq, locationBytes)
            val frame = StatusFrame(
                packetMode = packetMode,
                critSos = false,
                isMoving = false,
                hopCount = 0,
                statusCode = statusCode,
                batteryNibble = currentBatteryNibble(),
                signer1 = identity.signer1,
                msgSeq = seq,
                ttlMinutes = ttlMinutes,
                locationRaw = locationBytes,
                authTag = authTag,
            )
            advertiser.broadcastBurst(FrameCodec.encodeStatus(frame))
        }
        return rowId
    }

    /**
     * Broadcasts a "retract this report" frame (spec extension — see
     * [PointOfInterestEntity.reporterMsgSeq] doc) so a point this device reported disappears from
     * every other phone's list immediately, instead of only via each phone's own TTL expiry.
     * [reporterMsgSeq] must be the exact Msg_Seq the original report (from [reportPoint]) was
     * broadcast with.
     */
    suspend fun retractPoint(statusCode: StatusCode, reporterMsgSeq: Int) {
        if (_survivalModeActive.value) return // Spec 7.2: BLE TX fully disabled in Survival Mode.
        val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
        val window = RollingTimeWindow.currentWindow()
        val kAuth = PublicCitizenKey.MATERIAL.kAuth
        val locationBytes = LocationField.AnchorHash(lastKnownAnchorHash ?: 0L).toBytes()
        val authTag = AuthTag.computeStatus(kAuth, window, statusCode, reporterMsgSeq, locationBytes)
        val frame = StatusFrame(
            packetMode = PacketMode.STATUS_ANCHOR,
            critSos = true, // repurposed as the "retract" flag for point-range status codes only
            isMoving = false,
            hopCount = 0,
            statusCode = statusCode,
            batteryNibble = currentBatteryNibble(),
            signer1 = identity.signer1,
            msgSeq = reporterMsgSeq,
            ttlMinutes = 5,
            locationRaw = locationBytes,
            authTag = authTag,
        )
        advertiser.broadcastBurst(FrameCodec.encodeStatus(frame))
    }

    /**
     * Demo/jury panel: signs and broadcasts a genuine OFFICIAL_CRYPTO alert (status header +
     * detached Ed25519 signature carousel), using the DEMO-ONLY private key — standing in for
     * a real crisis-command transmitter so the verification path (spec 4.5) can be shown live.
     */
    fun sendOfficialAlertForDemo(
        statusCode: StatusCode = StatusCode.OFFICIAL_ALERT,
        officialAnchorOrIncidentId: Long = 1L,
        ttlMinutes: Int = 120,
        messageText: String? = null,
    ) {
        if (_survivalModeActive.value) return // Spec 7.2: BLE TX fully disabled in Survival Mode.
        scope.launch {
            val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
            val window = RollingTimeWindow.currentWindow()
            val seq = msgSeq.incrementAndGet()

            val payload = OfficialCryptoPayload.signedPayload(officialAnchorOrIncidentId, statusCode, seq, window)
            val signature = Ed25519Util.sign(payload, TrustedOfficialKeys.DEMO_PRIVATE_KEY_SEED_ONLY_FOR_TESTS)
            val linkingDigest = OfficialCryptoPayload.linkingDigest(payload, signature)

            val frame = StatusFrame(
                packetMode = PacketMode.OFFICIAL_CRYPTO,
                critSos = statusCode.isCritical,
                isMoving = false,
                hopCount = 0,
                statusCode = statusCode,
                batteryNibble = currentBatteryNibble(),
                signer1 = identity.signer1,
                msgSeq = seq,
                ttlMinutes = ttlMinutes,
                locationRaw = LocationField.OfficialAnchorOrIncidentId(officialAnchorOrIncidentId).toBytes(),
                authTag = linkingDigest,
            )
            val encodedHeader = FrameCodec.encodeStatus(frame)
            lastBroadcastFrame = encodedHeader

            val sigFragments = OfficialSignatureCodec.encode(
                signature = signature, signer1 = identity.signer1, msgSeq = seq, ttlMinutes = ttlMinutes,
            )
            val fragmentBytes = sigFragments.map { FrameCodec.encodeFragment(it) }

            // Optional free-text companion carousel (spec extension — see OfficialTextKey doc):
            // linked to the header by the same (Signer_1, Msg_Seq), encrypted/digested with the
            // public OfficialTextKey so any install (paired or not) can read it, same rationale
            // as PublicCitizenKey for points/hazards.
            val textFragmentBytes = messageText?.takeIf { it.isNotBlank() }?.let { text ->
                val trimmed = text.toByteArray(Charsets.UTF_8)
                    .copyOf(TextFragmentEncoder.maxPlaintextBytes(TextFragmentEncoder.MAX_FRAGMENTS))
                TextFragmentEncoder.encode(
                    plaintextUtf8 = trimmed,
                    kAuth = OfficialTextKey.MATERIAL.kAuth,
                    kEnc = OfficialTextKey.MATERIAL.kEnc,
                    signer1 = identity.signer1,
                    msgSeq = seq,
                    ttlMinutes = ttlMinutes,
                    window = window,
                ).map { FrameCodec.encodeFragment(it) }
            }

            // Spec 8.6's Live Demo panel is meant to work standing alone on a single phone on
            // stage. Real BLE self-reception (a phone's scanner picking up its own advertisement)
            // isn't guaranteed on every chipset, so loop the header + full signature carousel
            // straight back into our own receive pipeline immediately — this is what actually
            // lights up "ZWERYFIKOWANO: SZTAB KRYZYSOWY" on the Alerts screen for the demo.
            handleIncomingFrame(encodedHeader)
            fragmentBytes.forEach { handleIncomingFrame(it) }
            textFragmentBytes?.forEach { handleIncomingFrame(it) }

            // Still genuinely broadcast over BLE too, for any real nearby StrayNet phones.
            advertiser.broadcastBurst(encodedHeader)
            advertiser.runFragmentCarousel(fragmentBytes)
            textFragmentBytes?.let { advertiser.runFragmentCarousel(it) }
        }
    }

    fun currentAnchorHash(): Long? = lastKnownAnchorHash

    /** For the Walkie-Talkie Bridge screen's "transmit last packet over audio" button. */
    fun lastFrameBytesOrNull(): ByteArray? = lastBroadcastFrame

    /**
     * Entry point for frames recovered from the acoustic FSK modem or the internet bridge.
     * Returns a short, human-readable description of what actually happened to the frame —
     * previously this was a fire-and-forget `fun` and the Walkie-Talkie screen always showed the
     * same generic "odebrano i wstrzyknięto" toast no matter what, even for a frame that turned
     * out to be malformed, a self-echo, or the device's own earlier transmission.
     */
    suspend fun injectExternalFrame(frameBytes: ByteArray): String {
        val decoded = FrameCodec.decode(frameBytes)
        val signer1 = when (decoded) {
            is DecodeResult.StatusOk -> decoded.frame.signer1
            is DecodeResult.FragmentOk -> decoded.frame.signer1
            else -> null
        }
        if (decoded is DecodeResult.InvalidCrc || decoded is DecodeResult.InvalidMagic || decoded is DecodeResult.InvalidSize) {
            return "❌ Odebrany dźwięk nie zawierał poprawnej ramki StrayNet (błędny CRC/nagłówek)."
        }
        val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
        val isOfficialException = decoded is DecodeResult.FragmentOk && decoded.frame.isOfficialSignature ||
            decoded is DecodeResult.StatusOk && decoded.frame.packetMode == PacketMode.OFFICIAL_CRYPTO
        if (signer1 == identity.signer1 && !isOfficialException) {
            return "ℹ️ To Twoja własna wcześniej wysłana ramka — zignorowano (self-echo)."
        }
        handleIncomingFrame(frameBytes)
        return "✅ Odebrano ramkę od %04x, przekazano do sieci mesh (sprawdź Pulpit/Alerty).".format(signer1 ?: 0)
    }

    /** Demo panel: "Simulate passing a known shelter/relay node" (spec section 8.6). */
    fun simulateAnchorEncounter(anchorHash: Long) {
        _myAnchorHash.value = anchorHash
    }

    /** Demo panel: "Inject a forged packet" — proves the CRC/HMAC rejection path works live. */
    fun injectForgedPacketForDemo() {
        val bogus = ByteArray(22) { Random.nextInt(256).toByte() }
        ByteUtils.writeUInt16(bogus, 0, com.meow.straynet.protocol.MAGIC)
        // Force Packet_Mode = 00 (status) so this deterministically lands in the HMAC-verification
        // path and increments "Zablokowane fake pakiety" every time. A fully random Packet_Mode
        // has a real chance of landing on OFFICIAL_CRYPTO or a text fragment instead, which just
        // sit there silently waiting for more data forever — making the demo look like it does
        // nothing roughly half the time.
        bogus[2] = (bogus[2].toInt() and 0x3F).toByte()
        bogus[21] = com.meow.straynet.protocol.Crc8.compute(bogus, 0, 21).toByte()
        scope.launch { handleIncomingFrame(bogus) }
    }

    // BUGFIX ("nie zczytuje baterii dokładnie"): BatteryManager.BATTERY_PROPERTY_CAPACITY
    // returns -1 (not null) on a real but non-trivial number of devices/OEM ROMs that don't
    // support this particular property — the old `?: 100` fallback only ever covered the
    // BatteryManager service itself being unavailable, so those devices silently reported "-1%"
    // forever (looks like "not reading battery at all"). Falls back to the classic sticky
    // ACTION_BATTERY_CHANGED broadcast's level/scale, which works on every Android device.
    private fun currentBatteryPercent(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val fromProperty = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (fromProperty in 0..100) return fromProperty
        val stickyIntent = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = stickyIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = stickyIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) return (level * 100 / scale).coerceIn(0, 100)
        return 100
    }

    private fun currentBatteryNibble(): Int = BatteryNibble.fromPercent(currentBatteryPercent())

    companion object {
        const val SURVIVAL_BATTERY_THRESHOLD_PERCENT = 20
        private const val POINT_EXPIRY_CHECK_INTERVAL_MS = 60_000L
        private const val PRESENCE_HEARTBEAT_INTERVAL_MS = 90_000L

        // Resend-until-acked (spec 5.2's Reverse-ACK). Five attempts spaced 15s apart keeps a
        // full retry campaign under ~75s — long enough to survive a few lost BLE advertising
        // windows, short enough that a jury demo isn't left waiting forever for a "⚠" to appear.
        private const val MAX_SEND_ATTEMPTS = 5
        private const val STATUS_RETRY_INTERVAL_MS = 15_000L
        private const val TEXT_RETRY_INTERVAL_MS = 15_000L
    }
}

private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.firstValueOrDefault(default: T): T =
    try {
        this.first()
    } catch (e: NoSuchElementException) {
        default
    }
