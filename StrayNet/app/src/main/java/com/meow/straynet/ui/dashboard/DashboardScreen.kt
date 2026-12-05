package com.meow.straynet.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meow.straynet.data.db.FamilyMemberEntity
import com.meow.straynet.protocol.BatteryNibble
import com.meow.straynet.protocol.StatusCode
import com.meow.straynet.ui.rememberApp

@Composable
fun DashboardScreen(onOpenRadar: (Int) -> Unit) {
    val app = rememberApp()
    val viewModel: DashboardViewModel = viewModel(factory = DashboardViewModel.factory(app))

    val familyMembers by viewModel.familyMembers.collectAsStateWithLifecycle()
    val meshStats by viewModel.meshStats.collectAsStateWithLifecycle()
    val relayEnabled by viewModel.meshRelayEnabled.collectAsStateWithLifecycle()
    val blockedCount by viewModel.blockedFakeCount.collectAsStateWithLifecycle()
    val feedback by viewModel.lastSafeSendFeedback.collectAsStateWithLifecycle()
    val survivalModeActive by viewModel.survivalModeActive.collectAsStateWithLifecycle()
    val anchorNames by viewModel.anchorNames.collectAsStateWithLifecycle()
    val meowProtocolUnlocked by viewModel.meowProtocolUnlocked.collectAsStateWithLifecycle()

    var showPinDialog by remember { mutableStateOf(false) }
    var messageText by remember { mutableStateOf("") }

    LazyColumn(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ShieldStatusBar(
                nearbyNodes = meshStats.nearbyNodeCount,
                relayed = meshStats.relayedPacketCount,
                blocked = blockedCount,
                relayEnabled = relayEnabled,
                onToggleRelay = viewModel::toggleMeshRelay,
                onForceSurvival = viewModel::forceSurvivalMode,
            )
        }

        if (survivalModeActive) {
            item {
                Text(
                    "🔋 Tryb <20% Survival aktywny: nadawanie BLE wyłączone, odbiór w cyklu 2s/60s.",
                    color = com.meow.straynet.ui.theme.WarningAmber,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                )
            }
        }

        item { Text("Szybkie akcje", style = androidx.compose.material3.MaterialTheme.typography.titleMedium) }

        item {
            QuickActionsRow(
                enabled = !survivalModeActive,
                onSafeClick = { showPinDialog = true },
                onSosClick = { viewModel.sendQuickStatus(StatusCode.SOS_UWIEZIONY) },
                onWaterClick = { viewModel.sendQuickStatus(StatusCode.POTRZEBNA_WODA_JEDZENIE) },
                onMedsClick = { viewModel.sendQuickStatus(StatusCode.POTRZEBNE_LEKI) },
            )
        }

        feedback?.let { message ->
            item { Text(message, color = com.meow.straynet.ui.theme.SafeGreen) }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = messageText,
                    onValueChange = { messageText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Krótka wiadomość (Karuzela 22B)") },
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { viewModel.sendShortText(messageText); messageText = "" }) {
                    Text("Wyślij")
                }
            }
        }

        item { Text("Rodzina", style = androidx.compose.material3.MaterialTheme.typography.titleMedium) }

        items(familyMembers, key = { it.signer1 }) { member ->
            FamilyTile(member = member, anchorNames = anchorNames, catModeOn = meowProtocolUnlocked, onOpenRadar = { onOpenRadar(member.signer1) })
        }
    }

    if (showPinDialog) {
        PinEntryDialog(
            onDismiss = { showPinDialog = false },
            onConfirm = { pin -> viewModel.sendSafeStatus(pin); showPinDialog = false },
        )
    }
}

@Composable
private fun ShieldStatusBar(
    nearbyNodes: Int,
    relayed: Int,
    blocked: Int,
    relayEnabled: Boolean,
    onToggleRelay: (Boolean) -> Unit,
    onForceSurvival: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Tarcza: Aktywna", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
            Text("Węzły w pobliżu: $nearbyNodes · Przekazane: $relayed · Zablokowane fake: $blocked")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Mesh Relay")
                Spacer(Modifier.height(8.dp))
                Switch(checked = relayEnabled, onCheckedChange = onToggleRelay)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onForceSurvival) { Text("Wymuś tryb <20%") }
            }
        }
    }
}

@Composable
private fun QuickActionsRow(
    enabled: Boolean,
    onSafeClick: () -> Unit,
    onSosClick: () -> Unit,
    onWaterClick: () -> Unit,
    onMedsClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSafeClick, enabled = enabled, modifier = Modifier.weight(1f)) { Text("BEZPIECZNY") }
            Button(onClick = onSosClick, enabled = enabled, modifier = Modifier.weight(1f)) { Text("SOS UWIĘZIONY") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onWaterClick, enabled = enabled, modifier = Modifier.weight(1f)) { Text("POTRZEBNA WODA") }
            Button(onClick = onMedsClick, enabled = enabled, modifier = Modifier.weight(1f)) { Text("POTRZEBNE LEKI") }
        }
    }
}

@Composable
private fun FamilyTile(member: FamilyMemberEntity, anchorNames: Map<Long, String>, catModeOn: Boolean, onOpenRadar: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(member.displayName, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                if (member.critSos) {
                    Icon(Icons.Filled.LocalHospital, contentDescription = "SOS", tint = com.meow.straynet.ui.theme.AlertRed)
                }
            }
            val statusLabel = member.lastStatusCode?.let {
                runCatching { com.meow.straynet.ui.CatLanguage.label(StatusCode.fromNibble(it), catModeOn) }.getOrNull()
            }
            Text("Status: ${statusLabel ?: "—"}")
            Text("Lokalizacja: ${locationLabel(member, anchorNames)}")
            if (!member.pairedExplicitly) {
                // Spec 4.3: Auth_Tag matched our K_rodzina, but this Signer_1 never completed
                // an explicit QR/PAIR_HELLO handshake — likely a swapped/new device on the key.
                Text(
                    "⚠ Uwaga: zweryfikowano klucz, ale nadano z nowego/nieznanego urządzenia",
                    color = com.meow.straynet.ui.theme.AlertRed,
                )
            }
            Text(
                if (member.deliveredAckEpochMillis != null) "✅✅ Odebrane" else "Wysłano w sieć"
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bateria: ${member.batteryPercent ?: "?"}%  ")
                Text("Hop: ${member.hopCount ?: "?"}  ")
                if (member.isMoving) {
                    Icon(Icons.Filled.DirectionsRun, contentDescription = "W ruchu")
                }
            }
            if (member.hopCount == 0 || member.critSos) {
                TextButton(onClick = onOpenRadar) {
                    Icon(Icons.Filled.RadioButtonChecked, contentDescription = null)
                    Text("Radar SAR")
                }
            }
        }
    }
}

/** Spec 8.1: last-known location, either a named offline Anchor_Hash or decoded GPS coords. */
private fun locationLabel(member: FamilyMemberEntity, anchorNames: Map<Long, String>): String {
    val lat = member.lastDeltaLat
    val lon = member.lastDeltaLon
    if (lat != null && lon != null) {
        val (latitude, longitude) = com.meow.straynet.protocol.GpsLocationCodec.decodeDelta(
            com.meow.straynet.protocol.GpsLocationCodec.Delta(lat, lon)
        )
        return "%.4f, %.4f (GPS)".format(latitude, longitude)
    }
    val hash = member.lastAnchorHash
    if (hash != null && hash != 0L) {
        return anchorNames[hash] ?: "Węzeł %08x".format(hash)
    }
    return "Brak danych"
}

@Composable
private fun PinEntryDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Potwierdź PIN") },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pin = it },
                label = { Text("PIN (4 cyfry)") },
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(pin) }, enabled = pin.length == 4) { Text("Wyślij") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } },
    )
}
