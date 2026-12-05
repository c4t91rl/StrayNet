package com.meow.straynet.mesh

import android.content.Context
import android.os.BatteryManager
import com.meow.straynet.crypto.AesCtrCipher
import com.meow.straynet.crypto.AuthTag
import com.meow.straynet.crypto.DeviceIdentity
import com.meow.straynet.crypto.Ed25519Util
import com.meow.straynet.crypto.FamilyKeyMaterial
import com.meow.straynet.crypto.OfficialCryptoPayload
import com.meow.straynet.crypto.RollingTimeWindow
import com.meow.straynet.crypto.TrustedOfficialKeys
import com.meow.straynet.data.db.MessageEntity
import com.meow.straynet.data.repository.DeviceIdentityRepository
import com.meow.straynet.data.repository.FamilyRepository
import com.meow.straynet.data.repository.MessageRepository
import com.meow.straynet.data.repository.PointsRepository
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
) {
    private val seenCache = SeenCache()
    private val relay = MeshRelay(seenCache)
    private val reassembler = FragmentReassembler()
    private val advertiser = BleAdvertiser(context)
    private val scanner = BleScanner(context)
    private val gpsLocationProvider = GpsLocationProvider(context)

    private val msgSeq = AtomicInteger(0)
    private val recentlySeenDevices = linkedSetOf<String>()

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

    @Volatile private var deviceIdentity: DeviceIdentity? = null
    @Volatile private var familyKey: FamilyKeyMaterial? = null
    @Volatile private var lastKnownAnchorHash: Long? = null
    @Volatile private var lastBroadcastFrame: ByteArray? = null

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
    )
    private val officialSignatureReassembler = OfficialSignatureCodec.RawSignatureReassembler()
    private val pendingOfficialFrames = mutableMapOf<Pair<Int, Int>, PendingOfficial>()
    private val completedOfficialSignatures = mutableMapOf<Pair<Int, Int>, ByteArray>()

    fun start() {
        scope.launch { refreshIdentity() }
        scope.launch {
            combine(settingsRepository.forcedSurvivalMode, batteryPercentFlow()) { forced, pct ->
                forced || pct < SURVIVAL_BATTERY_THRESHOLD_PERCENT
            }.collect { active -> _survivalModeActive.value = active }
        }
        scope.launch { runDutyCycledScanLoop() }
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
            recentlySeenDevices.add(raw.deviceAddress)
            _stats.value = _stats.value.copy(nearbyNodeCount = recentlySeenDevices.size)
            peekSignerForRssi(raw.frameBytes)?.let { signer1 ->
                val filter = rssiFilters.getOrPut(signer1) { KalmanFilter1D() }
                val smoothed = filter.update(raw.rssi.toDouble())
                _rssiBySigner1.value = _rssiBySigner1.value + (signer1 to smoothed)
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

    private suspend fun handleIncomingFrame(rawFrame: ByteArray) {
        val relayEnabled = settingsRepository.meshRelayEnabled.firstValueOrDefault(true)
        val outcome = relay.process(rawFrame, relayEnabled, lastKnownAnchorHash)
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
        when (decoded) {
            is DecodeResult.StatusOk -> processStatusFrame(decoded, family)
            is DecodeResult.FragmentOk -> processFragmentFrame(decoded, family)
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
        val verified = AuthTag.verifyStatus(
            family.kAuth, candidateWindows, frame.statusCode, frame.msgSeq, frame.locationRaw, frame.authTag,
        )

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
                familyRepository.markDelivered(frame.signer1, frame.msgSeq, now)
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
            frame.statusCode.nibble in 0x8..0xD -> {
                val anchorHash = (frame.location as? LocationField.AnchorHash)?.hash
                pointsRepository.reportPoint(
                    statusCode = frame.statusCode.nibble,
                    anchorHash = anchorHash,
                    label = frame.statusCode.name,
                    reporterSigner1 = frame.signer1,
                    reportedAtEpochMillis = now,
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
                val gpsDelta = (location as? LocationField.EncryptedCoords)?.let { coords ->
                    val iv = AesCtrCipher.buildIv(frame.signer1, frame.msgSeq)
                    val plaintext = AesCtrCipher.transform(family.kEnc, iv, coords.cipherBytes)
                    runCatching { com.meow.straynet.protocol.GpsLocationCodec.plaintextBytesToDelta(plaintext) }.getOrNull()
                }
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
        when (val result = reassembler.addFragment(decoded.frame, family.kAuth, family.kEnc)) {
            is FragmentReassembler.AddResult.Complete -> {
                val text = String(result.plaintext, Charsets.UTF_8)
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
                    )
                )
                val who = familyRepository.findBySigner1(decoded.frame.signer1)?.displayName ?: "Nowy kontakt"
                _incomingAlerts.tryEmit(IncomingAlertEvent(IncomingAlertKind.TEXT_MESSAGE, "Wiadomość od: $who", text))
            }
            is FragmentReassembler.AddResult.AuthFailed -> {
                _stats.value = _stats.value.copy(blockedFakePacketCount = _stats.value.blockedFakePacketCount + 1)
            }
            FragmentReassembler.AddResult.AwaitingMoreFragments -> Unit
        }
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
        _incomingAlerts.tryEmit(
            IncomingAlertEvent(IncomingAlertKind.OFFICIAL, "ZWERYFIKOWANO: SZTAB KRYZYSOWY", pending.statusCode.name)
        )
        if (pending.statusCode.nibble in 0x8..0xD) {
            pointsRepository.reportPoint(
                statusCode = pending.statusCode.nibble,
                anchorHash = null,
                label = pending.statusCode.name,
                reporterSigner1 = key.first,
                reportedAtEpochMillis = pending.receivedAtEpochMillis,
            )
        }
    }

    private fun sendAck(targetSigner1: Int, targetMsgSeq: Int, family: FamilyKeyMaterial) {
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
        advertiser.broadcastOnce(FrameCodec.encodeStatus(frame))
    }

    /** Main "send my status" entry point used by the dashboard's quick-action buttons. */
    fun sendStatus(statusCode: StatusCode, critSos: Boolean, isMoving: Boolean, ttlMinutes: Int = 60) {
        if (_survivalModeActive.value) return // Spec 7.2: BLE TX fully disabled in Survival Mode.
        scope.launch {
            val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
            val family = familyKey ?: deviceIdentityRepository.ensureFamilyKey().also { familyKey = it }
            val window = RollingTimeWindow.currentWindow()
            val seq = msgSeq.incrementAndGet()

            val gpsEnabled = settingsRepository.gpsOptIn.firstValueOrDefault(false)
            val (packetMode, locationBytes) = resolveLocation(gpsEnabled, family)

            val authTag = AuthTag.computeStatus(family.kAuth, window, statusCode, seq, locationBytes)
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
            advertiser.broadcastOnce(encoded)
        }
    }

    private suspend fun resolveLocation(gpsEnabled: Boolean, family: FamilyKeyMaterial): Pair<PacketMode, ByteArray> {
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
        val encrypted = AesCtrCipher.transform(family.kEnc, iv, plaintextDelta)
        return PacketMode.STATUS_GPS to encrypted
    }

    /** Sends a short text message as a 22B Fragment Carousel broadcast loop (spec 2.2). */
    fun sendText(plainText: String, ttlMinutes: Int = 60) {
        if (_survivalModeActive.value) return // Spec 7.2: BLE TX fully disabled in Survival Mode.
        scope.launch {
            val identity = deviceIdentity ?: deviceIdentityRepository.ensureDeviceIdentity().also { deviceIdentity = it }
            val family = familyKey ?: deviceIdentityRepository.ensureFamilyKey().also { familyKey = it }
            val window = RollingTimeWindow.currentWindow()
            val seq = msgSeq.incrementAndGet()

            val fragments = TextFragmentEncoder.encode(
                plaintextUtf8 = plainText.toByteArray(Charsets.UTF_8),
                kAuth = family.kAuth,
                kEnc = family.kEnc,
                signer1 = identity.signer1,
                msgSeq = seq,
                ttlMinutes = ttlMinutes,
                window = window,
            )
            val frameBytes = fragments.map { FrameCodec.encodeFragment(it) }
            advertiser.runFragmentCarousel(frameBytes)
        }
    }

    /** Duress-PIN aware "I'm safe" button (spec section 4.4). */
    fun sendSafeStatusWithPin(enteredPin: String) {
        scope.launch {
            val configured = deviceIdentityRepository.configuredPin.firstValueOrDefault("1234")
            val outcome = com.meow.straynet.crypto.DuressPin.evaluate(enteredPin, configured)
            val resolved = com.meow.straynet.crypto.DuressPin.resolveTransmission(outcome) ?: return@launch
            sendStatus(statusCode = resolved.first, critSos = resolved.second, isMoving = false)
        }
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
     * Demo/jury panel: signs and broadcasts a genuine OFFICIAL_CRYPTO alert (status header +
     * detached Ed25519 signature carousel), using the DEMO-ONLY private key — standing in for
     * a real crisis-command transmitter so the verification path (spec 4.5) can be shown live.
     */
    fun sendOfficialAlertForDemo(
        statusCode: StatusCode = StatusCode.OFFICIAL_ALERT,
        officialAnchorOrIncidentId: Long = 1L,
        ttlMinutes: Int = 120,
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
            advertiser.broadcastOnce(FrameCodec.encodeStatus(frame))

            val sigFragments = OfficialSignatureCodec.encode(
                signature = signature, signer1 = identity.signer1, msgSeq = seq, ttlMinutes = ttlMinutes,
            )
            advertiser.runFragmentCarousel(sigFragments.map { FrameCodec.encodeFragment(it) })
        }
    }

    fun currentAnchorHash(): Long? = lastKnownAnchorHash

    /** For the Walkie-Talkie Bridge screen's "transmit last packet over audio" button. */
    fun lastFrameBytesOrNull(): ByteArray? = lastBroadcastFrame

    /** Entry point for frames recovered from the acoustic FSK modem or the internet bridge. */
    fun injectExternalFrame(frameBytes: ByteArray) {
        scope.launch { handleIncomingFrame(frameBytes) }
    }

    /** Demo panel: "Simulate passing a known shelter/relay node" (spec section 8.6). */
    fun simulateAnchorEncounter(anchorHash: Long) {
        lastKnownAnchorHash = anchorHash
    }

    /** Demo panel: "Inject a forged packet" — proves the CRC/HMAC rejection path works live. */
    fun injectForgedPacketForDemo() {
        val bogus = ByteArray(22) { Random.nextInt(256).toByte() }
        ByteUtils.writeUInt16(bogus, 0, com.meow.straynet.protocol.MAGIC)
        bogus[21] = com.meow.straynet.protocol.Crc8.compute(bogus, 0, 21).toByte()
        scope.launch { handleIncomingFrame(bogus) }
    }

    private fun currentBatteryPercent(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        return bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
    }

    private fun currentBatteryNibble(): Int = BatteryNibble.fromPercent(currentBatteryPercent())

    companion object {
        const val SURVIVAL_BATTERY_THRESHOLD_PERCENT = 20
    }
}

private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.firstValueOrDefault(default: T): T =
    try {
        this.first()
    } catch (e: NoSuchElementException) {
        default
    }
