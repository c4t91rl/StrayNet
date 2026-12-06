package com.meow.straynet.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.db.DemoAnchors
import com.meow.straynet.data.repository.NotificationMode
import com.meow.straynet.service.ShieldForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val app: StrayNetApplication) : ViewModel() {

    val shieldEnabled: StateFlow<Boolean> = app.settingsRepository.shieldEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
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
    val configuredPin: StateFlow<String> = app.deviceIdentityRepository.configuredPin
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "1234")

    private var meowTapCount = 0
    private val _meowProtocolUnlocked = MutableStateFlow(false)
    val meowProtocolUnlocked: StateFlow<Boolean> = _meowProtocolUnlocked.asStateFlow()

    // Every demo button below has an effect that lands on a *different* screen (Dashboard's
    // counters, the Alerts list, ...) or isn't visible until a later send — with nothing shown
    // here, pressing them looked like they did nothing at all. This surfaces an immediate,
    // on-screen confirmation of exactly what just happened and where to go look for the result.
    private val _demoFeedback = MutableStateFlow<String?>(null)
    val demoFeedback: StateFlow<String?> = _demoFeedback.asStateFlow()

    /** Real "turn the always-on Tarcza off" action (spec 7.1's missing counterpart) — persists
     * the choice (so it survives app restart) and immediately starts/stops the actual
     * foreground service + its BLE scan/advertise loops, instead of just a cosmetic switch. */
    fun setShieldEnabled(enabled: Boolean) = viewModelScope.launch {
        app.settingsRepository.setShieldEnabled(enabled)
        if (enabled) ShieldForegroundService.start(app) else ShieldForegroundService.stop(app)
    }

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
        _demoFeedback.value = "📍 Oznaczono „Schron Politechnika” — pojawi się jako Twoja lokalizacja " +
            "przy kolejnej wysyłce i w wiadomościach, które przekażesz dalej jako węzeł mesh."
    }

    fun demoInjectForgedPacket() {
        app.meshController.injectForgedPacketForDemo()
        _demoFeedback.value = "🛑 Wstrzyknięto sfałszowany pakiet (zły HMAC) — sprawdź licznik " +
            "„Zablokowane fake” na Pulpicie, powinien właśnie wzrosnąć o 1."
    }

    /** Broadcasts a genuinely Ed25519-signed OFFICIAL_CRYPTO alert for the jury demo (spec 4.5).
     * [messageText], if non-blank, goes out as a companion free-text Fragment Carousel (spec
     * extension — the 22B status header itself has no spare bytes for free text, see
     * OfficialTextKey's doc) and shows up attached to the alert on the Alerts screen. */
    fun demoSendOfficialAlert(messageText: String = DEFAULT_OFFICIAL_ALERT_TEXT) {
        app.meshController.sendOfficialAlertForDemo(messageText = messageText)
        _demoFeedback.value = "✅ Wysłano i zweryfikowano podpisany alert sztabu (z treścią) — sprawdź zakładkę " +
            "„Alerty i punkty”, powinien pojawić się z odznaką ZWERYFIKOWANO."
    }

    fun demoForceLowBattery() = viewModelScope.launch {
        app.settingsRepository.setForcedSurvivalMode(true)
        _demoFeedback.value = "🔋 Wymuszono tryb <20% Survival — nadawanie BLE wyłączone, Pulpit pokaże baner."
    }

    fun demoClearForcedSurvival() = viewModelScope.launch {
        app.settingsRepository.setForcedSurvivalMode(false)
        _demoFeedback.value = "🔋 Wyłączono wymuszony tryb <20% Survival."
    }

    companion object {
        const val DEFAULT_OFFICIAL_ALERT_TEXT =
            "Sztab kryzysowy: trwa ewakuacja rejonu, prosimy kierować się do najbliższego punktu zbiórki."

        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { SettingsViewModel(app) }
        }
    }
}
