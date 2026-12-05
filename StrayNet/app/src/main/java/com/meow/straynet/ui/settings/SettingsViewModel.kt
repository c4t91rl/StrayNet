package com.meow.straynet.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.db.DemoAnchors
import com.meow.straynet.data.repository.NotificationMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val app: StrayNetApplication) : ViewModel() {

    val gpsOptIn: StateFlow<Boolean> = app.settingsRepository.gpsOptIn
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val internetBridgeEnabled: StateFlow<Boolean> = app.settingsRepository.internetBridgeEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val zeroSightAccessibility: StateFlow<Boolean> = app.settingsRepository.zeroSightAccessibility
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val notificationMode: StateFlow<NotificationMode> = app.settingsRepository.notificationMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationMode.FAMILY_AND_OFFICIAL)
    val forcedSurvivalMode: StateFlow<Boolean> = app.settingsRepository.forcedSurvivalMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var meowTapCount = 0
    private val _meowProtocolUnlocked = MutableStateFlow(false)
    val meowProtocolUnlocked: StateFlow<Boolean> = _meowProtocolUnlocked.asStateFlow()

    fun setGpsOptIn(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setGpsOptIn(enabled) }
    fun setInternetBridgeEnabled(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setInternetBridgeEnabled(enabled) }
    fun setZeroSightAccessibility(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setZeroSightAccessibility(enabled) }
    fun setNotificationMode(mode: NotificationMode) = viewModelScope.launch { app.settingsRepository.setNotificationMode(mode) }

    fun setPin(pin: String) = viewModelScope.launch { app.deviceIdentityRepository.setPin(pin) }

    /** 5 taps on the M.E.O.W. logo within the About screen unlocks the "cat language" Easter egg. */
    fun onTeamLogoTapped() {
        meowTapCount++
        if (meowTapCount >= 5) {
            meowTapCount = 0
            _meowProtocolUnlocked.value = !_meowProtocolUnlocked.value
            viewModelScope.launch { app.settingsRepository.setMeowProtocolUnlocked(_meowProtocolUnlocked.value) }
        }
    }

    // --- Live Jury Demo Controls (spec section 8.6) ---

    fun demoSimulatePassingShelter() {
        app.meshController.simulateAnchorEncounter(DemoAnchors.SCHRON_POLITECHNIKA)
    }

    fun demoInjectForgedPacket() {
        app.meshController.injectForgedPacketForDemo()
    }

    /** Broadcasts a genuinely Ed25519-signed OFFICIAL_CRYPTO alert for the jury demo (spec 4.5). */
    fun demoSendOfficialAlert() {
        app.meshController.sendOfficialAlertForDemo()
    }

    fun demoForceLowBattery() = viewModelScope.launch {
        app.settingsRepository.setForcedSurvivalMode(true)
    }

    fun demoClearForcedSurvival() = viewModelScope.launch {
        app.settingsRepository.setForcedSurvivalMode(false)
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { SettingsViewModel(app) }
        }
    }
}
