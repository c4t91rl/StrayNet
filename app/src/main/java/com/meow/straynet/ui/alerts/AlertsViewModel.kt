package com.meow.straynet.ui.alerts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.db.MessageEntity
import com.meow.straynet.data.db.PointOfInterestEntity
import com.meow.straynet.protocol.StatusCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AlertsViewModel(private val app: StrayNetApplication) : ViewModel() {

    // OFFICIAL_CRYPTO (spec 4.5): a verified official broadcast can carry any Status_Code,
    // so this lists every message cryptographically verified via the crisis-command Ed25519
    // key, not just ones literally tagged OFFICIAL_ALERT (0xE).
    val officialAlerts: StateFlow<List<MessageEntity>> =
        app.messageRepository.observeVerifiedOfficial()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val points: StateFlow<List<PointOfInterestEntity>> = app.pointsRepository.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Decoded Karuzela Fragmentów 22B text messages (spec 2.2) — otherwise only a transient
     * notification ever showed these, with no way to look back at message history in-app. */
    val textMessages: StateFlow<List<MessageEntity>> = app.messageRepository.observeTextMessages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Anchor_Hash -> human place name (spec 6.1), reused to label points the same way family tiles do. */
    val anchorNames: StateFlow<Map<Long, String>> = app.anchorRepository.observeAll()
        .map { anchors -> anchors.associate { it.hash to it.displayName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val meowProtocolUnlocked: StateFlow<Boolean> = app.settingsRepository.meowProtocolUnlocked
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _reportFeedback = MutableStateFlow<String?>(null)
    val reportFeedback: StateFlow<String?> = _reportFeedback.asStateFlow()

    /** This device's own Signer_1, loaded once — used so the UI only offers "Usuń" on points
     * this device itself reported (spec doesn't say points are ever deletable by anyone else,
     * and letting any phone wipe any other phone's hazard/SOS report off the whole mesh would be
     * a real safety bug). Points reported by other people simply stay visible until their TTL
     * expires on its own, exactly like a status nobody acked. */
    private val _ownSigner1 = MutableStateFlow<Int?>(null)
    val ownSigner1: StateFlow<Int?> = _ownSigner1.asStateFlow()

    init {
        viewModelScope.launch { _ownSigner1.value = app.deviceIdentityRepository.ensureDeviceIdentity().signer1 }
    }

    /** 1-click report: broadcasts the point to the mesh (publicly verifiable, unpaired-visible
     * key — see PublicCitizenKey) and shows it locally right away. Centralized in
     * MeshController.reportPoint so the local Room row and the broadcast frame share the exact
     * same Msg_Seq, which [resolvePoint] later needs to correlate a retraction to this report. */
    fun reportPoint(statusCode: StatusCode) {
        viewModelScope.launch {
            app.meshController.reportPoint(statusCode)
            // Spec 3.2's TTL is in minutes: a reported point auto-expires and disappears from
            // every phone's list on its own, exactly like it would if nobody kept relaying it.
            _reportFeedback.value = "Zgłoszono: ${statusCode.name} (zniknie automatycznie po 3h, chyba że usuniesz je wcześniej)"
        }
    }

    /** Removes a point/hazard from the list immediately (e.g. "already fixed"/"already resolved")
     * — and broadcasts that removal so it disappears from *every* phone's list right away, not
     * just locally (previously only each phone's own TTL expiry ever removed it elsewhere).
     * Only works for points this device itself reported (see [ownSigner1]) — the UI already
     * hides the button otherwise, this is the defense-in-depth check on the write path itself. */
    fun resolvePoint(id: Long) {
        viewModelScope.launch {
            val own = _ownSigner1.value ?: app.deviceIdentityRepository.ensureDeviceIdentity().signer1
            val point = app.pointsRepository.findById(id)
            app.pointsRepository.resolve(id, own)
            if (point != null && point.reporterSigner1 == own) {
                app.meshController.retractPoint(StatusCode.fromNibble(point.statusCode), point.reporterMsgSeq)
            }
        }
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { AlertsViewModel(app) }
        }
    }
}
