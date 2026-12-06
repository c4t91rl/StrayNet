package com.meow.straynet.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.db.FamilyMemberEntity
import com.meow.straynet.data.db.MessageEntity
import com.meow.straynet.data.db.SentTextMessageEntity
import com.meow.straynet.mesh.MeshStats
import com.meow.straynet.mesh.TextFragmentEncoder
import com.meow.straynet.protocol.StatusCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DashboardViewModel(private val app: StrayNetApplication) : ViewModel() {

    val familyMembers: StateFlow<List<FamilyMemberEntity>> = app.familyRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val meshStats: StateFlow<MeshStats> = app.meshController.stats

    val survivalModeActive: StateFlow<Boolean> = app.meshController.survivalModeActive

    /** Anchor_Hash -> human place name (spec 6.1), used to label family tiles' last-known location. */
    val anchorNames: StateFlow<Map<Long, String>> = app.anchorRepository.observeAll()
        .map { anchors -> anchors.associate { it.hash to it.displayName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val meowProtocolUnlocked: StateFlow<Boolean> = app.settingsRepository.meowProtocolUnlocked
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val meshRelayEnabled: StateFlow<Boolean> = app.settingsRepository.meshRelayEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    // BUGFIX ("jeden z trzech telefonów w ogóle nie wysyła"): some Bluetooth chipsets can't
    // transmit BLE advertisements at all (scanning/receiving still works fine on them) — this
    // used to fail completely silently. Surfaced here so the Dashboard can show a clear banner
    // instead of looking like an unexplained, random app bug on that one specific phone.
    val bleAdvertisingSupported: Boolean = runCatching { app.meshController.bleAdvertisingSupported }.getOrDefault(true)
    val bleAdvertiseError: StateFlow<String?> = app.meshController.bleAdvertiseError
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // BUGFIX (stats inconsistency after a crash/restart): this used to read Room's all-time,
    // disk-persisted "zablokowane fake pakiety" count, while nearbyNodeCount/relayedPacketCount
    // (meshStats above) are in-memory and reset on every process restart — so after a crash the
    // two other counters dropped to 0 but this one didn't, looking like a bug on its own.
    // MeshController already keeps its own in-memory blockedFakePacketCount for exactly this
    // reason; reading it here instead makes all three counters consistently session-scoped.
    val blockedFakeCount: StateFlow<Int> = meshStats.map { it.blockedFakePacketCount }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** "Moja lokalizacja" (spec 6.1/8.1): this device's own last-known Anchor_Hash — e.g. set by
     * the Live Demo panel's "Symuluj minięcie węzła" button. Previously tracked internally but
     * never surfaced to any screen, so the demo button appeared to do nothing. */
    val myAnchorHash: StateFlow<Long?> = app.meshController.myAnchorHash

    /** Raw GPS fix for display only (spec 6.2's opt-in) — independent of myAnchorHash, which is
     * the Zero-GPS fallback shown when GPS is off or no fix is available yet. */
    val myGpsFix: StateFlow<Pair<Double, Double>?> = app.meshController.myGpsFix

    /** "Wysłane wiadomości" list: the only place a text sender can see if/when it got an ACK back. */
    val sentTextMessages: StateFlow<List<SentTextMessageEntity>> = app.sentTextMessageRepository.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "Wyślij prywatnie" messages received by this device (spec extension), so the sender's
     * identity and content show up somewhere other than a fleeting notification. */
    val directMessages: StateFlow<List<MessageEntity>> = app.messageRepository.observeDirectMessages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Last 3 received group-broadcast text messages, shown right on the Dashboard — the full
     * history already lives on the Alerts screen's "Wiadomości" section, but a crisis user
     * shouldn't have to switch tabs to notice a new text arrived at all. */
    val recentTextMessages: StateFlow<List<MessageEntity>> = app.messageRepository.observeTextMessages()
        .map { it.take(3) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Family members we can actually send a private "wyślij prywatnie" message to — i.e. ones
     * we captured an X25519 public key for at pairing time (fresh QR code). Contacts paired
     * before this feature existed need to re-pair once before they appear here. */
    val dmCapableMembers: StateFlow<List<FamilyMemberEntity>> = familyMembers
        .map { members -> members.filter { it.peerDmPublicKeyHex != null } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Max UTF-8 bytes a single text/DM send can hold (spec 2.2's 8-fragment carousel cap) —
     * used by the compose box's live "67/92 B" counter so hitting the limit is visible instead
     * of surprising the user with a crash (old behaviour) or a silent failure. */
    val maxMessageBytes: Int = TextFragmentEncoder.maxPlaintextBytes(TextFragmentEncoder.MAX_FRAGMENTS)

    private val _lastSafeSendFeedback = MutableStateFlow<String?>(null)
    val lastSafeSendFeedback: StateFlow<String?> = _lastSafeSendFeedback.asStateFlow()

    private val _lastTextSendFeedback = MutableStateFlow<String?>(null)
    val lastTextSendFeedback: StateFlow<String?> = _lastTextSendFeedback.asStateFlow()

    /** Gates the quick-action buttons and message box: sending into an empty family list isn't
     * a security issue (K_rodzina stays on-device either way), just pointless — "dlaczego można
     * wysyłać wiadomości, jak się nie jest sparowanym z kimś?" — so the UI now shows an explicit
     * explanation instead of silently letting the user tap a button that reaches nobody. */
    val canSendMessages: StateFlow<Boolean> = familyMembers
        .map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        // Every message MeshController emits on these flows already carries its own icon prefix
        // (✅/📡/⚠/❌/ℹ️) describing the outcome, so this is a plain passthrough.
        viewModelScope.launch {
            app.meshController.textSendErrors.collect { message -> _lastTextSendFeedback.value = message }
        }
        // Resend-until-acked progress for quick-action status sends (BEZPIECZNY/SOS/...) surfaces
        // through this same feedback line the compose-box text sends already used.
        viewModelScope.launch {
            app.meshController.statusSendFeedback.collect { message -> _lastSafeSendFeedback.value = message }
        }
    }

    fun toggleMeshRelay(enabled: Boolean) {
        viewModelScope.launch { app.settingsRepository.setMeshRelayEnabled(enabled) }
    }

    /**
     * Big "BEZPIECZNY" button: PIN/Duress-PIN aware (spec 4.4). Genuine and Duress intentionally
     * show the identical green confirmation; only a truly wrong PIN (neither the real one nor its
     * reversal) gets a distinct error, since nothing was actually sent in that case.
     */
    fun sendSafeStatus(enteredPin: String) {
        viewModelScope.launch {
            when (app.meshController.sendSafeStatusWithPin(enteredPin)) {
                com.meow.straynet.crypto.DuressPin.Outcome.Genuine,
                com.meow.straynet.crypto.DuressPin.Outcome.Duress ->
                    _lastSafeSendFeedback.value = "Wysłano: JESTEM BEZPIECZNY"
                com.meow.straynet.crypto.DuressPin.Outcome.Rejected ->
                    _lastSafeSendFeedback.value = "Błędny PIN — nic nie wysłano"
            }
        }
    }

    fun sendQuickStatus(statusCode: StatusCode) {
        app.meshController.sendStatus(statusCode = statusCode, critSos = statusCode.isCritical, isMoving = false)
    }

    /** [recipientSigner1] null = broadcast to the whole family (shared K_rodzina); otherwise a
     * private "wyślij prywatnie" send to exactly that one contact (per-pair X25519 key). */
    fun sendShortText(text: String, recipientSigner1: Int? = null) {
        if (text.isBlank()) return
        val trimmed = text.trim()
        if (recipientSigner1 == null) {
            app.meshController.sendText(trimmed)
        } else {
            app.meshController.sendDirectText(recipientSigner1, trimmed)
        }
        // Spec 2.2: the Fragment Carousel loops for ~10-15s over BLE Advertising with no
        // connection/ack of its own — this is the only confirmation the sender ever gets that
        // the message actually went out (it won't appear anywhere else on this device). Any
        // validation failure (too long, no DM key for recipient, ...) overwrites this via the
        // textSendErrors collector above instead of crashing or silently doing nothing.
        _lastTextSendFeedback.value = "📡 Nadawanie w karuzeli fragmentów (~10-15s)…"
    }

    fun forceSurvivalMode() {
        viewModelScope.launch { app.settingsRepository.setForcedSurvivalMode(true) }
    }

    /** Usuwa osobę z listy "Rodzina" (np. dodaną pomyłkowo lub sparowaną z niewłaściwym telefonem). */
    fun removeMember(signer1: Int) {
        viewModelScope.launch { app.familyRepository.remove(signer1) }
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { DashboardViewModel(app) }
        }
    }
}
