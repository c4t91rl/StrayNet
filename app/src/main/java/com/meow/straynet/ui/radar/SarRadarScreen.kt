package com.meow.straynet.ui.radar

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meow.straynet.ui.rememberApp
import com.meow.straynet.ui.theme.ShieldTeal
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.min

/** Full-screen proximity radar (spec section 6.3 / 8.4): animated pulse + distance in meters. */
@Composable
fun SarRadarScreen(signer1: Int) {
    val app = rememberApp()
    val viewModel: SarRadarViewModel = viewModel(factory = SarRadarViewModel.factory(app, signer1))
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val transition = rememberInfiniteTransition(label = "sar-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "pulse",
    )

    GeigerCounterEffect(distanceMeters = state.distanceMeters)

    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Radar SAR", style = MaterialTheme.typography.headlineSmall)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = min(size.width, size.height) / 2 * pulse
                drawCircle(color = ShieldTeal, radius = radius, style = Stroke(width = 6f))
                drawCircle(color = ShieldTeal.copy(alpha = 0.15f), radius = radius)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    state.distanceMeters?.let { formatDistance(it) }
                        ?: if (state.signalLost) "📵 Sygnał utracony" else "Szukam sygnału…",
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(state.rssiDbm?.let { "${it.toInt()} dBm" } ?: "")
                if (state.signalLost) {
                    Text(
                        "Brak ramek od tej osoby od ponad 2 minut — oddaliła się poza zasięg BLE.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun formatDistance(meters: Double): String = when {
    meters < 0 -> "—"
    meters < 0.5 -> "< 0.5 m"
    meters < 100 -> "~${meters.toInt()} m"
    else -> "poza zasięgiem"
}

/**
 * Geiger-counter proximity feedback (spec section 6.3): a click (tone + short vibration)
 * repeats faster as the smoothed RSSI-derived distance shrinks. Silent/idle whenever no
 * distance estimate is available (e.g. contact out of direct BLE range).
 */
@Composable
private fun GeigerCounterEffect(distanceMeters: Double?) {
    val context = LocalContext.current
    val latestDistance = rememberUpdatedState(distanceMeters)
    val toneGenerator = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }
    val vibrator = remember { context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator }

    DisposableEffect(Unit) {
        onDispose { toneGenerator.release() }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            val distance = latestDistance.value
            if (distance != null) {
                toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 35)
                vibrator?.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
                delay(geigerClickIntervalMillis(distance))
            } else {
                delay(500)
            }
        }
    }
}

/** Closer contact -> faster clicks, like a real Geiger counter nearing its source. */
private fun geigerClickIntervalMillis(distanceMeters: Double): Long {
    val clamped = distanceMeters.coerceIn(0.3, 30.0)
    val t = (clamped - 0.3) / (30.0 - 0.3)
    return (80 + t * (1200 - 80)).toLong()
}
