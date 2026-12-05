package com.meow.straynet.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.db.FamilyMemberEntity
import com.meow.straynet.mesh.MeshStats
import com.meow.straynet.protocol.StatusCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    val blockedFakeCount: StateFlow<Int> = app.messageRepository.observeBlockedFakeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _lastSafeSendFeedback = MutableStateFlow<String?>(null)
    val lastSafeSendFeedback: StateFlow<String?> = _lastSafeSendFeedback.asStateFlow()

    fun toggleMeshRelay(enabled: Boolean) {
        viewModelScope.launch { app.settingsRepository.setMeshRelayEnabled(enabled) }
    }

    /** Big "BEZPIECZNY" button: PIN/Duress-PIN aware, always shows the same confirmation (spec 4.4). */
    fun sendSafeStatus(enteredPin: String) {
        app.meshController.sendSafeStatusWithPin(enteredPin)
        _lastSafeSendFeedback.value = "Wysłano: JESTEM BEZPIECZNY"
    }

    fun sendQuickStatus(statusCode: StatusCode) {
        app.meshController.sendStatus(statusCode = statusCode, critSos = statusCode.isCritical, isMoving = false)
    }

    fun sendShortText(text: String) {
        if (text.isBlank()) return
        app.meshController.sendText(text.trim())
    }

    fun forceSurvivalMode() {
        viewModelScope.launch { app.settingsRepository.setForcedSurvivalMode(true) }
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { DashboardViewModel(app) }
        }
    }
}
