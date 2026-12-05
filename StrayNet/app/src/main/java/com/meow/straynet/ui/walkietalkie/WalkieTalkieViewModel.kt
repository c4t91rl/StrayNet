package com.meow.straynet.ui.walkietalkie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.mesh.acoustic.FskModem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BridgeState { IDLE, PLAYING, LISTENING }

class WalkieTalkieViewModel(private val app: StrayNetApplication) : ViewModel() {

    private val _state = MutableStateFlow(BridgeState.IDLE)
    val state: StateFlow<BridgeState> = _state.asStateFlow()

    private val _lastResult = MutableStateFlow<String?>(null)
    val lastResult: StateFlow<String?> = _lastResult.asStateFlow()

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
                app.meshController.injectExternalFrame(frame)
                _lastResult.value = "Odebrano ramkę audio i wstrzyknięto do mesh."
            } else {
                _lastResult.value = "Nie wykryto poprawnej ramki."
            }
        }
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { WalkieTalkieViewModel(app) }
        }
    }
}
