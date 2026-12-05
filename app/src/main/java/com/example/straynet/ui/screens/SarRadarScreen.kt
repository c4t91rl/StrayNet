package com.example.straynet.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.straynet.accessibility.HapticFeedback
import com.example.straynet.location.KalmanFilter
import com.example.straynet.model.FamilyMember
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SarRadarScreen(
    member: FamilyMember?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val kalmanFilter = remember { KalmanFilter() }
    var currentRssi by remember { mutableDoubleStateOf((member?.lastRssi ?: -75).toDouble()) }
    var smoothedRssi by remember { mutableDoubleStateOf(currentRssi) }
    var estimatedMeters by remember { mutableDoubleStateOf(KalmanFilter.estimateDistanceMeters(smoothedRssi)) }

    // Pulsing Radar animation
    val infiniteTransition = rememberInfiniteTransition(label = "radar")
    val pulseRadius by infiniteTransition.animateFloat(
        initialValue = 20f,
        targetValue = 240f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )

    // Simulate RSSI fluctuations & Geiger vibration effect
    LaunchedEffect(member) {
        while (isActive) {
            val raw = (member?.lastRssi ?: -75) + kotlin.random.Random.nextInt(-3, 4)
            currentRssi = raw.toDouble()
            smoothedRssi = kalmanFilter.filter(currentRssi)
            estimatedMeters = KalmanFilter.estimateDistanceMeters(smoothedRssi)

            val factor = ((100.0 + smoothedRssi) / 60.0).coerceIn(0.1, 1.0).toFloat()
            HapticFeedback.vibrateGeigerPulse(context, factor)

            delay(600L)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Radar Zbliżeniowy SAR (Geiger BLE)") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Poszukiwany: ${member?.name ?: "Zgłoszenie SOS"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "ID: #%04X | Status: ${member?.lastStatusCode?.labelPl ?: "SOS"}".format(member?.signer1 ?: 0),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
            }

            // Canvas Radar Circle
            Box(
                modifier = Modifier
                    .size(280.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2, size.height / 2)

                    // Concentric circles
                    drawCircle(color = Color.DarkGray, radius = 240f, center = center, style = Stroke(width = 2f))
                    drawCircle(color = Color.DarkGray, radius = 160f, center = center, style = Stroke(width = 2f))
                    drawCircle(color = Color.DarkGray, radius = 80f, center = center, style = Stroke(width = 2f))

                    // Pulsing animated wave
                    drawCircle(color = Color(0x6600E676), radius = pulseRadius, center = center, style = Stroke(width = 4f))

                    // Target Blip
                    val blipOffset = (smoothedRssi.coerceIn(-95.0, -35.0) + 95.0) * 2.2
                    drawCircle(color = Color(0xFF00E676), radius = 16f, center = Offset(center.x, (center.y - blipOffset).toFloat()))
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val distStr = if (estimatedMeters < 0.8) "< 0.5 m" else "~%.1f m".format(estimatedMeters)
                    Text(
                        text = distStr,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF00E676)
                    )
                    Text(
                        text = "Kalman RSSI: %.1f dBm".format(smoothedRssi),
                        fontSize = 13.sp,
                        color = Color.LightGray
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Licznik Geigera BLE (Wibracja + Audio)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "Częstotliwość pulsowania rośnie w miarę przybliżania się do ratowanego pod gruzami.",
                        fontSize = 11.sp,
                        color = Color.DarkGray
                    )
                }
            }
        }
    }
}
