package com.meow.straynet.ui.alerts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.db.MessageEntity
import com.meow.straynet.data.db.PointOfInterestEntity
import com.meow.straynet.protocol.StatusCode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

    val meowProtocolUnlocked: StateFlow<Boolean> = app.settingsRepository.meowProtocolUnlocked
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** 1-click report: broadcasts the point to the mesh and shows it locally right away. */
    fun reportPoint(statusCode: StatusCode) {
        viewModelScope.launch {
            val identity = app.deviceIdentityRepository.ensureDeviceIdentity()
            val anchorHash = app.meshController.currentAnchorHash()
            app.pointsRepository.reportPoint(
                statusCode = statusCode.nibble,
                anchorHash = anchorHash,
                label = statusCode.name,
                reporterSigner1 = identity.signer1,
                reportedAtEpochMillis = System.currentTimeMillis(),
            )
            app.meshController.sendStatus(statusCode = statusCode, critSos = false, isMoving = false, ttlMinutes = 180)
        }
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { AlertsViewModel(app) }
        }
    }
}
