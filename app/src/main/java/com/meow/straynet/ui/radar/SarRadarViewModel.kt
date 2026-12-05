package com.meow.straynet.ui.radar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.util.RssiDistanceEstimator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class RadarUiState(val rssiDbm: Double? = null, val distanceMeters: Double? = null)

class SarRadarViewModel(app: StrayNetApplication, signer1: Int) : ViewModel() {

    val uiState: StateFlow<RadarUiState> = app.meshController.rssiBySigner1
        .map { map ->
            val rssi = map[signer1]
            RadarUiState(rssi, rssi?.let { RssiDistanceEstimator.estimateMeters(it) })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RadarUiState())

    companion object {
        fun factory(app: StrayNetApplication, signer1: Int) = viewModelFactory {
            initializer { SarRadarViewModel(app, signer1) }
        }
    }
}
