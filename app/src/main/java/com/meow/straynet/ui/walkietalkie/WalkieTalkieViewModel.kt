package com.meow.straynet.ui.walkietalkie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.mesh.acoustic.FskModem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BridgeState { IDLE, PLAYING, LISTENING, RELAYING }

class WalkieTalkieViewModel(private val app: StrayNetApplication) : ViewModel() {

    private val _state = MutableStateFlow(BridgeState.IDLE)
    val state: StateFlow<BridgeState> = _state.asStateFlow()

    private val _lastResult = MutableStateFlow<String?>(null)
    val lastResult: StateFlow<String?> = _lastResult.asStateFlow()

    /** Continuous relay mode (item 13 — "tryb ciągłego nasłuchu/przekazywania" for long-range
     * PMR446 repeater setups): listens on a loop instead of a single 8s window, injecting every
     * valid frame it decodes straight into the local mesh, until toggled off. */
    private val _continuousRelayActive = MutableStateFlow(false)
    val continuousRelayActive: StateFlow<Boolean> = _continuousRelayActive.asStateFlow()
    private var continuousRelayJob: Job? = null
    private val _continuousRelayCount = MutableStateFlow(0)
    val continuousRelayCount: StateFlow<Int> = _continuousRelayCount.asStateFlow()

    fun playLastPacket() {
        val frame = app.meshController.lastFrameBytesOrNull()
        if (frame == null) {
            _lastResult.value = "Brak ostatniego pakietu do wysłania."
            return
        }
        viewModelScope.launch {
            _state.value = BridgeState.PLAYING
            withContext(Dispatchers.Default) { FskModem.play(frame) }
            _state.value = BridgeState.IDLE
            _lastResult.value = "Nadano sygnał FSK (~1.5 s)."
        }
    }

    fun startListening() {
        viewModelScope.launch {
            _state.value = BridgeState.LISTENING
            val frame = withContext(Dispatchers.Default) { FskModem.listenForFrame() }
            _state.value = BridgeState.IDLE
            if (frame != null) {
                _lastResult.value = app.meshController.injectExternalFrame(frame)
            } else {
                _lastResult.value = "Nie wykryto poprawnej ramki."
            }
        }
    }

    /** Starts (or stops, if already running) the continuous listen-and-inject loop. Meant for a
     * stationary phone acting as a long-range repeater between a PMR446 radio and the local BLE
     * mesh for the whole session, instead of a one-shot manual press each time. */
    fun toggleContinuousRelay() {
        if (_continuousRelayActive.value) {
            continuousRelayJob?.cancel()
            continuousRelayJob = null
            _continuousRelayActive.value = false
            _state.value = BridgeState.IDLE
            return
        }
        _continuousRelayActive.value = true
        _continuousRelayCount.value = 0
        continuousRelayJob = viewModelScope.launch {
            _state.value = BridgeState.RELAYING
            while (isActive) {
                val frame = withContext(Dispatchers.Default) { FskModem.listenForFrame() }
                if (!isActive) break
                if (frame != null) {
                    val outcome = app.meshController.injectExternalFrame(frame)
                    _lastResult.value = outcome
                    _continuousRelayCount.value = _continuousRelayCount.value + 1
                }
                // listenForFrame's own timeout already paces the loop; no extra delay needed.
            }
        }
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { WalkieTalkieViewModel(app) }
        }
    }
}
