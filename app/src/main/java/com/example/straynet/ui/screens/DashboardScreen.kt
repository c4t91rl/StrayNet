package com.example.straynet.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.straynet.crypto.DuressHandler
import com.example.straynet.data.StrayRepository
import com.example.straynet.model.DeliveryState
import com.example.straynet.model.FamilyMember
import com.example.straynet.model.StatusCode
import com.example.straynet.ui.MeowTranslator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    repository: StrayRepository,
    onNavigateToRadar: (FamilyMember) -> Unit,
    onSendStatus: (StatusCode, Boolean) -> Unit,
    onSendTextMessage: (String) -> Unit
) {
    val familyMembers by repository.familyMembers.collectAsState()
    val relayedCount by repository.relayedPacketsCount.collectAsState()
    val blockedCount by repository.blockedFakePacketsCount.collectAsState()
    val activeNodes by repository.activeNodesCount.collectAsState()

    var showPinDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var textInput by remember { mutableStateOf("") }
    var isRelayOn by remember { mutableStateOf(repository.prefs.meshRelayEnabled) }
    var isSurvivalOn by remember { mutableStateOf(repository.prefs.survivalModeActive) }

    val isMeow = repository.prefs.meowProtocolActive
    val bgModifier = if (isSurvivalOn) {
        Modifier.fillMaxSize().background(Color.Black)
    } else {
        Modifier.fillMaxSize()
    }

    Column(modifier = bgModifier.padding(16.dp)) {

        // ================= 1. SHIELD STATUS BAR =================
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (isSurvivalOn) Color(0xFF121212) else MaterialTheme.colorScheme.primaryContainer
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = "Shield",
                            tint = if (isSurvivalOn) Color.Green else MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = MeowTranslator.translate("Tarcza Aktywna", isMeow),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isSurvivalOn) Color.Green else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (isSurvivalOn) "<20% Survival" else "Mesh Relay",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Switch(
                            checked = isRelayOn,
                            onCheckedChange = { checked ->
                                isRelayOn = checked
                                repository.prefs.meshRelayEnabled = checked
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Węzły: $activeNodes", style = MaterialTheme.typography.bodySmall)
                    Text(text = "Przekazano: $relayedCount", style = MaterialTheme.typography.bodySmall)
                    Text(text = "Zablokowano: $blockedCount", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ================= 2. QUICK STATUS BUTTONS =================
        Text(
            text = "Szybkie wysłanie statusu",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { showPinDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                modifier = Modifier.weight(1f)
            ) {
                Text(MeowTranslator.translate("BEZPIECZNY", isMeow), fontSize = 12.sp)
            }

            Button(
                onClick = { onSendStatus(StatusCode.SOS_UWIEZIONY, true) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.weight(1f)
            ) {
                Text("SOS: Uwięziony", fontSize = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onSendStatus(StatusCode.POTRZEBNA_WODA_JEDZENIE, false) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Woda / Jedzenie", fontSize = 11.sp)
            }

            OutlinedButton(
                onClick = { onSendStatus(StatusCode.POTRZEBNE_LEKI, false) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Potrzebne Leki", fontSize = 11.sp)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ================= 3. TEXT MESSAGES CAROUSEL BOX =================
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = textInput,
                onValueChange = { textInput = it },
                placeholder = { Text("Wiadomość tekstowa (Karuzela 22B)...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (textInput.isNotBlank()) {
                        onSendTextMessage(textInput.trim())
                        textInput = ""
                    }
                },
                enabled = textInput.isNotBlank()
            ) {
                Icon(imageVector = Icons.Default.Send, contentDescription = "Send Text")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ================= 4. FAMILY MEMBERS CARDS =================
        Text(
            text = "Rodzina i Bliscy (${familyMembers.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(familyMembers, key = { it.signer1 }) { member ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (member.lastStatusCode == StatusCode.SOS_UWIEZIONY || member.lastStatusCode == StatusCode.SOS_RANNY) {
                            Color(0xFF3E1212)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = member.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "#%04X".format(member.signer1),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray
                                )
                            }

                            ElevatedButton(
                                onClick = { onNavigateToRadar(member) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Radar,
                                    contentDescription = "Radar",
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Radar SAR", fontSize = 11.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Status Badge
                        if (member.lastStatusCode != null) {
                            val statusText = member.lastStatusCode.labelPl
                            val badgeColor = when (member.lastStatusCode) {
                                StatusCode.BEZPIECZNY -> Color(0xFF2E7D32)
                                StatusCode.SOS_UWIEZIONY, StatusCode.SOS_RANNY -> Color.Red
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Text(
                                text = MeowTranslator.translate(statusText, isMeow),
                                color = badgeColor,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        if (member.lastTextMessage != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                color = Color(0xFF1B2E3C),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "💬 Wiadomość: \"${member.lastTextMessage}\"",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    color = Color(0xFF81D4FA),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (member.deviceInconsistent) {
                            Text(
                                text = "⚠️ Uwaga: Zmieniono urządzenie / nieznany ID!",
                                color = Color(0xFFFF9800),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Lokalizacja: ${member.lastLocationDesc}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.BatteryFull,
                                    contentDescription = "Battery",
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "${member.lastBatteryPct}%",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Delivery ACK State
                            val deliveryText = when (member.lastDeliveryState) {
                                DeliveryState.NOT_SENT -> "Nie wysłano"
                                DeliveryState.SENT_INTO_MESH -> "Wysłano w sieć mesh..."
                                DeliveryState.RECEIVED_ACK -> {
                                    val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(member.lastAckTimeMillis))
                                    "✅✅ Odebrane: $timeStr"
                                }
                            }
                            Text(
                                text = deliveryText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (member.lastDeliveryState == DeliveryState.RECEIVED_ACK) Color(0xFF2E7D32) else Color.Gray
                            )

                            Text(
                                text = "Skoki: ${member.hopCount} | RSSI: ${member.lastRssi} dBm",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }

    // PIN / DURESS PIN DIALOG
    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Autoryzacja statusu JESTEM BEZPIECZNY") },
            text = {
                Column {
                    Text("Wpisz 4-cyfrowy PIN autoryzacji (lub PIN przymusu):")
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 4) pinInput = it },
                        label = { Text("PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (pinError != null) {
                        Text(text = pinError!!, color = Color.Red, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val validation = DuressHandler.validatePin(pinInput, repository.prefs.masterPin)
                        val resolved = DuressHandler.resolveStatusForPinResult(StatusCode.BEZPIECZNY, validation)
                        if (validation == DuressHandler.PinValidationResult.INVALID) {
                            pinError = "Błąd: Nieprawidłowy PIN"
                        } else {
                            showPinDialog = false
                            pinInput = ""
                            pinError = null
                            onSendStatus(resolved.statusCode, resolved.critSos)
                        }
                    }
                ) {
                    Text("Potwierdź i Wyślij")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) {
                    Text("Anuluj")
                }
            }
        )
    }
}
