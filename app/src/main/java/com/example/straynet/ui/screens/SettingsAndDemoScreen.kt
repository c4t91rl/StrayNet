package com.example.straynet.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.straynet.crypto.OfficialCrypto
import com.example.straynet.data.StrayRepository
import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode
import com.example.straynet.model.StatusCode

@Composable
fun SettingsAndDemoScreen(
    repository: StrayRepository
) {
    var gpsEnabled by remember { mutableStateOf(repository.prefs.optionalGpsEnabled) }
    var zkBridgeEnabled by remember { mutableStateOf(repository.prefs.zeroKnowledgeBridgeEnabled) }
    var ttsEnabled by remember { mutableStateOf(repository.prefs.ttsEnabled) }
    var masterPin by remember { mutableStateOf(repository.prefs.masterPin) }
    var meowActive by remember { mutableStateOf(repository.prefs.meowProtocolActive) }

    var meowClickCount by remember { mutableIntStateOf(0) }
    var demoStatusMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "Ustawienia i Bezpieczeństwo",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Switches
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Dołączaj pozycję GPS", fontWeight = FontWeight.Bold)
                        Text("Szyfruje i dołącza pozycję GPS (gdy jest fix). Domyślnie Wyłączone.", fontSize = 11.sp, color = Color.Gray)
                    }
                    Switch(
                        checked = gpsEnabled,
                        onCheckedChange = {
                            gpsEnabled = it
                            repository.prefs.optionalGpsEnabled = it
                        }
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Zero-Knowledge Internet Bridge", fontWeight = FontWeight.Bold)
                        Text("Wysyła ramki na serwer przekaźnikowy po wykryciu LTE/Wi-Fi.", fontSize = 11.sp, color = Color.Gray)
                    }
                    Switch(
                        checked = zkBridgeEnabled,
                        onCheckedChange = {
                            zkBridgeEnabled = it
                            repository.prefs.zeroKnowledgeBridgeEnabled = it
                        }
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tryb Bezwzrokowy (Syntezator mowy TTS)", fontWeight = FontWeight.Bold)
                        Text("Czyta na głos przychodzące statusy rodziny i alerty.", fontSize = 11.sp, color = Color.Gray)
                    }
                    Switch(
                        checked = ttsEnabled,
                        onCheckedChange = {
                            ttsEnabled = it
                            repository.prefs.ttsEnabled = it
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // PIN Configuration
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("PIN Autoryzacji & Duress PIN", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Obecny PIN: $masterPin | PIN Przymusu (odwrotność): ${masterPin.reversed()}",
                    fontSize = 12.sp,
                    color = Color.Gray
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = masterPin,
                    onValueChange = {
                        if (it.length <= 4 && it.all { char -> char.isDigit() }) {
                            masterPin = it
                            repository.prefs.masterPin = it
                        }
                    },
                    label = { Text("Zmień 4-cyfrowy PIN") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ================= LIVE JURY DEMO CONTROLS =================
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.BugReport, contentDescription = "Demo")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("LIVE JURY DEMO CONTROLS", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        val anchorHash = 0x504F4C49L // "POLI"
                        repository.prefs.currentAnchorHash = anchorHash
                        repository.prefs.currentAnchorName = "Schron Politechnika (#504F4C49)"
                        demoStatusMsg = "✅ Zaktualizowano lokalizację Zero-GPS: Schron Politechnika!"
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("1. Symuluj minięcie 'Schron Politechnika'")
                }

                Spacer(modifier = Modifier.height(6.dp))

                Button(
                    onClick = {
                        // Inject invalid fake packet
                        val invalidAuthTag = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88.toByte())
                        val fakeFrame = Frame22B(
                            packetMode = PacketMode.OFFICIAL_ALERT,
                            critSos = true,
                            isMoving = false,
                            hopCount = 0,
                            statusCode = StatusCode.OFFICIAL_ALERT,
                            batteryNibble = 15,
                            signer1 = 0xFAFA,
                            msgSeq = 999,
                            ttl = 60,
                            authTag = invalidAuthTag
                        )

                        val isOfficialValid = OfficialCrypto.verifyOfficialFrame(fakeFrame)
                        if (!isOfficialValid) {
                            repository.incrementBlockedFakePackets()
                            demoStatusMsg = "🛡️ Wykryto i Zablokowano fałszywy pakiet! Licznik zablokowanych +1."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("2. Wstrzyknij Sfałszowany Pakiet (Fake HMAC)")
                }

                Spacer(modifier = Modifier.height(6.dp))

                Button(
                    onClick = {
                        repository.prefs.survivalModeActive = true
                        demoStatusMsg = "🔋 Wymuszono poziom baterii 18%: Aktywowano tryb <20% Survival Mode (OLED Black, low power RX)!"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("3. Wymuś Baterię 18% (<20% Survival Mode)")
                }

                if (demoStatusMsg != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = demoStatusMsg!!,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ABOUT & MEOW PROTOCOL EASTER EGG
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .padding(14.dp)
                    .clickable {
                        meowClickCount++
                        if (meowClickCount >= 5) {
                            meowClickCount = 0
                            meowActive = !meowActive
                            repository.prefs.meowProtocolActive = meowActive
                            demoStatusMsg = if (meowActive) "🐾 Odblokowano M.E.O.W. Protocol! Język koci aktywny!" else "Przywrócono standardowy język UI."
                        }
                    }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Pets, contentDescription = "Pets", tint = Color(0xFFFF4081))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "O Aplikacji: StrayNet (Zespół M.E.O.W.)",
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Konkurs: Best Hacking League (BHL) 2026 – Cyfrowa Tarcza.\nPerspektywy rozwoju: Węzły stacjonarne ESP32 z solarnym zasilaniem i rozgłaszaniem ramek SN:<Base64> przez Wi-Fi SSID.",
                    fontSize = 11.sp,
                    color = Color.Gray
                )

                if (meowActive) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "🐾 M.E.O.W. PROTOCOL IS ACTIVE 🐱",
                        color = Color(0xFFFF4081),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
