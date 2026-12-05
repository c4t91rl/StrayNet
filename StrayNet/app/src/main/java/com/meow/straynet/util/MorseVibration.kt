package com.meow.straynet.util

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Accessibility / Zero-Sight mode haptic feedback (spec section 7.3). */
object MorseVibration {
    private const val DOT_MS = 120L
    private const val DASH_MS = 320L
    private const val GAP_MS = 180L

    /** Two short confirmation pulses, used after sending BEZPIECZNY via volume buttons. */
    fun twoShortPulses(vibrator: Vibrator) {
        playPattern(vibrator, longArrayOf(0, DOT_MS, GAP_MS, DOT_MS))
    }

    /** Morse "SOS" (... --- ...), used after triggering CRITICAL_SOS via volume buttons. */
    fun sosPattern(vibrator: Vibrator) {
        val timings = mutableListOf(0L)
        fun dot() { timings += DOT_MS; timings += GAP_MS }
        fun dash() { timings += DASH_MS; timings += GAP_MS }
        repeat(3) { dot() }
        repeat(3) { dash() }
        repeat(3) { dot() }
        playPattern(vibrator, timings.toLongArray())
    }

    private fun playPattern(vibrator: Vibrator, timings: LongArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(timings, -1)
        }
    }

    fun systemVibrator(context: android.content.Context): Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as Vibrator
        }
}
