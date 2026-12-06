package com.meow.straynet.ui.radar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.util.RssiDistanceEstimator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

data class RadarUiState(
    val rssiDbm: Double? = null,
    val distanceMeters: Double? = null,
    /** True once this contact *was* seen but hasn't sent anything for a while — distinct from
     * "never seen yet" so the screen can say "sygnał utracony" instead of "szukam sygnału". */
    val signalLost: Boolean = false,
)

class SarRadarViewModel(app: StrayNetApplication, signer1: Int) : ViewModel() {

    // BUGFIX ("jak nie będzie przez dłuższy czas sygnału od członka rodziny, to trzeba robić,
    // żeby ten radar się wyłączał"): rssiBySigner1 is a plain map that only changes when a new
    // frame arrives, so without this ticker the UI would never re-evaluate staleness just because
    // time passed with nothing incoming — it would keep showing the last reading forever.
    private val ticker = flow {
        while (true) {
            emit(Unit)
            delay(5_000)
        }
    }

    val uiState: StateFlow<RadarUiState> = combine(
        app.meshController.rssiBySigner1,
        app.meshController.lastSeenEpochBySigner1,
        ticker,
    ) { rssiMap, lastSeenMap, _ ->
        val lastSeen = lastSeenMap[signer1]
        val staleMillis = lastSeen?.let { System.currentTimeMillis() - it }
        if (lastSeen == null) {
            RadarUiState()
        } else if (staleMillis!! > SIGNAL_LOST_THRESHOLD_MS) {
            RadarUiState(signalLost = true)
        } else {
            val rssi = rssiMap[signer1]
            RadarUiState(rssi, rssi?.let { RssiDistanceEstimator.estimateMeters(it) })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RadarUiState())

    companion object {
        // 2 minutes with no frame at all from this contact — well past the 90s presence-heartbeat
        // interval MeshController keeps re-transmitting at, so one missed beacon doesn't yet
        // flip this to "lost".
        private const val SIGNAL_LOST_THRESHOLD_MS = 120_000L

        fun factory(app: StrayNetApplication, signer1: Int) = viewModelFactory {
            initializer { SarRadarViewModel(app, signer1) }
        }
    }
}
