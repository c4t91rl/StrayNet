package com.meow.straynet.util

/**
 * Minimal 1D Kalman filter used to smooth raw BLE RSSI (spec section 6.3, SAR Radar).
 * Treats RSSI as a noisy scalar measurement of a slowly-varying true signal strength.
 */
class KalmanFilter1D(
    private val processNoise: Double = 0.8,
    private val measurementNoise: Double = 4.0,
) {
    private var estimate: Double? = null
    private var errorCovariance: Double = 1.0

    fun update(measurement: Double): Double {
        val previousEstimate = estimate
        if (previousEstimate == null) {
            estimate = measurement
            return measurement
        }
        val predictedCovariance = errorCovariance + processNoise
        val kalmanGain = predictedCovariance / (predictedCovariance + measurementNoise)
        val newEstimate = previousEstimate + kalmanGain * (measurement - previousEstimate)
        errorCovariance = (1 - kalmanGain) * predictedCovariance
        estimate = newEstimate
        return newEstimate
    }

    fun reset() {
        estimate = null
        errorCovariance = 1.0
    }
}

/** RSSI (dBm, smoothed) -> rough distance estimate in meters for the SAR radar UI. */
object RssiDistanceEstimator {
    private const val MEASURED_POWER_AT_1M = -59.0
    private const val PATH_LOSS_EXPONENT = 2.2

    fun estimateMeters(smoothedRssi: Double): Double {
        if (smoothedRssi == 0.0) return -1.0
        val ratio = (MEASURED_POWER_AT_1M - smoothedRssi) / (10 * PATH_LOSS_EXPONENT)
        return Math.pow(10.0, ratio)
    }
}
