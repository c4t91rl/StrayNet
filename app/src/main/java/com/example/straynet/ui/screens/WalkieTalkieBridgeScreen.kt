package com.example.straynet.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.straynet.audio.FskModem
import com.example.straynet.crypto.StrayCrypto
import com.example.straynet.data.StrayRepository
import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode
import com.example.straynet.model.StatusCode

@Composable
fun WalkieTalkieBridgeScreen(
    repository: StrayRepository
) {
    var isListening by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var decoderWorker by remember { mutableStateOf<FskModem.AudioDecoderWorker?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            decoderWorker?.stopListening()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Most Krótkofalówkowy PMR446 (FSK Audio)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "Koduje 22-bajtowe ramki w ~1.5-sekundowy sygnał dźwiękowy AFSK (1200 Hz / 2200 Hz) i przesyła przez zwykłą krótkofalówkę PMR446 bez internetu.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.Gray
        )

        Spacer(modifier = Modifier.height(24.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "1. Nadawanie Dźwiękiem (Speaker -> PMR446)",
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Przyłóż głośnik telefonu do mikrofonu krótkofalówki i naciśnij PTT na radiu.",
                    fontSize = 12.sp,
                    color = Color.DarkGray
                )
                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        val member = repository.familyMembers.value.firstOrNull()
                        val kAuth = if (member != null) StrayCrypto.deriveKAuth(member.familyKeyHex) else ByteArray(32)
                        val sampleTag = StrayCrypto.computeAuthTag(kAuth, StrayCrypto.getCurrentT(), 0x0, 101, ByteArray(4))

                        val frame = Frame22B(
                            packetMode = PacketMode.STATUS_ZERO_GPS,
                            critSos = false,
                            isMoving = false,
                            hopCount = 0,
                            statusCode = StatusCode.BEZPIECZNY,
                            batteryNibble = 15,
                            signer1 = repository.prefs.mySignerId,
                            msgSeq = repository.getNextMsgSeq(),
                            ttl = 60,
                            authTag = sampleTag
                        )

                        FskModem.playFrameAudio(frame.toByteArray())
                        statusMessage = "🔊 Odtworzono 1.5s sygnał AFSK/FSK przez głośnik!"
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.VolumeUp, contentDescription = "Play")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Nadaj Ostatnią Ramkę Dźwiękiem (AFSK)")
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "2. Odbiór z Krótkofalówki (MIC -> Goertzel -> Mesh)",
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Przyłóż mikrofon telefonu do głośnika krótkofalówki PMR446.",
                    fontSize = 12.sp,
                    color = Color.DarkGray
                )
                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        if (isListening) {
                            decoderWorker?.stopListening()
                            decoderWorker = null
                            isListening = false
                            statusMessage = "Nasłuch audio wyłączony."
                        } else {
                            val worker = FskModem.AudioDecoderWorker { decodedFrame ->
                                repository.incrementRelayedPackets()
                                statusMessage = "✅ Zdekodowano ramkę AFSK przez Mikrofon! Signer: #%04X".format(decodedFrame.signer1)
                            }
                            worker.startListening()
                            decoderWorker = worker
                            isListening = true
                            statusMessage = "🎙️ Słucham sygnałów AFSK z mikrofonu..."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.Mic, contentDescription = "Mic")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isListening) "Zatrzymaj Nasłuch Audio" else "Uruchom Nasłuch z Mikrofonu")
                }
            }
        }

        if (statusMessage != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text(
                    text = statusMessage!!,
                    modifier = Modifier.padding(12.dp),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
    }
}
