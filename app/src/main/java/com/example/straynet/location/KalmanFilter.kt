package com.example.straynet.location

import kotlin.math.pow

class KalmanFilter(
    private var processNoise: Double = 0.125,
    private var measurementNoise: Double = 4.0,
    private var state: Double = -70.0,
    private var covariance: Double = 1.0
) {
    fun filter(rssi: Double): Double {
        covariance += processNoise
        val kalmanGain = covariance / (covariance + measurementNoise)
        state += kalmanGain * (rssi - state)
        covariance *= (1.0 - kalmanGain)
        return state
    }

    companion object {
        fun estimateDistanceMeters(rssi: Double, txPower: Double = -59.0, n: Double = 2.5): Double {
            if (rssi >= 0) return 0.1
            val ratio = (txPower - rssi) / (10.0 * n)
            return 10.0.pow(ratio)
        }
    }
}
