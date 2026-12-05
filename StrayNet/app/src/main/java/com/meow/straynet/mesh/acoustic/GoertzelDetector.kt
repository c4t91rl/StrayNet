package com.meow.straynet.mesh.acoustic

import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Single-bin Goertzel magnitude detector, used to discriminate the two AFSK tones
 * (1200 Hz for bit 0, 2200 Hz for bit 1) without running a full FFT (spec section 2.3).
 */
class GoertzelDetector(private val targetFrequencyHz: Double, private val sampleRateHz: Int) {

    fun magnitude(samples: ShortArray, offset: Int, length: Int): Double {
        val k = (0.5 + (length * targetFrequencyHz) / sampleRateHz).toInt()
        val omega = (2.0 * Math.PI * k) / length
        val coeff = 2.0 * cos(omega)

        var q0: Double
        var q1 = 0.0
        var q2 = 0.0
        for (i in 0 until length) {
            val sample = samples[offset + i].toDouble()
            q0 = coeff * q1 - q2 + sample
            q2 = q1
            q1 = q0
        }
        val real = q1 - q2 * cos(omega)
        val imag = q2 * kotlin.math.sin(omega)
        return sqrt(real * real + imag * imag)
    }
}
