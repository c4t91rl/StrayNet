package com.meow.straynet.ui.dashboard

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meow.straynet.mesh.ble.BleReadiness
import com.meow.straynet.data.db.FamilyMemberEntity
import com.meow.straynet.data.db.MessageEntity
import com.meow.straynet.data.db.SentTextMessageEntity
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
    val myAnchorHash by viewModel.myAnchorHash.collectAsStateWithLifecycle()
    val myGpsFix by viewModel.myGpsFix.collectAsStateWithLifecycle()
    val meowProtocolUnlocked by viewModel.meowProtocolUnlocked.collectAsStateWithLifecycle()
    val textSendFeedback by viewModel.lastTextSendFeedback.collectAsStateWithLifecycle()
    val sentTextMessages by viewModel.sentTextMessages.collectAsStateWithLifecycle()
    val directMessages by viewModel.directMessages.collectAsStateWithLifecycle()
    val recentTextMessages by viewModel.recentTextMessages.collectAsStateWithLifecycle()
    val dmCapableMembers by viewModel.dmCapableMembers.collectAsStateWithLifecycle()
    val canSendMessages by viewModel.canSendMessages.collectAsStateWithLifecycle()
    val bleAdvertiseError by viewModel.bleAdvertiseError.collectAsStateWithLifecycle()

    // BUGFIX ("2 na 3 telefony nie widzą żadnych węzłów w pobliżu"): the most common real-device
    // cause is Bluetooth being off or the user having denied the Bluetooth/location permission
    // dialog on first launch — both failed completely silently before. Re-checked on every
    // ON_RESUME so coming back from system Settings (after fixing it) updates this without
    // needing to restart the app.
    val context = LocalContext.current
    var bleReadiness by remember { mutableStateOf(BleReadiness.check(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) bleReadiness = BleReadiness.check(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showPinDialog by remember { mutableStateOf(false) }
    var messageText by remember { mutableStateOf("") }
    // null = broadcast to the whole family; otherwise the Signer_1 of a "wyślij prywatnie" target.
    var messageRecipient by remember { mutableStateOf<Int?>(null) }
    var memberPendingDeletion by remember { mutableStateOf<FamilyMemberEntity?>(null) }
    val messageByteLength = messageText.toByteArray(Charsets.UTF_8).size
    val overLimit = messageByteLength > viewModel.maxMessageBytes

    LazyColumn(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!bleReadiness.bluetoothOn) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "⚠️ Bluetooth jest wyłączony",
                            color = com.meow.straynet.ui.theme.AlertRed,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "Bez włączonego Bluetootha ten telefon nie zobaczy żadnych węzłów w " +
                                "pobliżu i nic nie wyśle. Włącz go i wróć do aplikacji.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = { context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) {
                            Text("Włącz Bluetooth")
                        }
                    }
                }
            }
        } else if (bleReadiness.missingPermissions.isNotEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "⚠️ Brak uprawnień: " + bleReadiness.missingPermissions.joinToString { BleReadiness.permissionLabel(it) },
                            color = com.meow.straynet.ui.theme.AlertRed,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "Bez tych uprawnień ten telefon nie może skanować ani nadawać w sieci mesh " +
                                "— to zwykle wynika z odrzucenia pytania o uprawnienia przy pierwszym " +
                                "uruchomieniu. Otwórz ustawienia aplikacji i włącz je ręcznie w sekcji " +
                                "„Uprawnienia”.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                )
                            )
                        }) {
                            Text("Otwórz ustawienia uprawnień")
                        }
                    }
                }
            }
        } else if (bleReadiness.locationServicesRequired && !bleReadiness.locationServicesOn) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "⚠️ Lokalizacja systemowa jest wyłączona",
                            color = com.meow.straynet.ui.theme.AlertRed,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "Na tej wersji Androida (starszej niż 12) system w ogóle nie dostarcza " +
                                "wyników skanowania Bluetooth LE, dopóki przełącznik Lokalizacji w " +
                                "Ustawieniach systemowych jest wyłączony — nawet gdy aplikacja ma już " +
                                "przyznane uprawnienie. To właśnie dlatego ten telefon nie widzi żadnych " +
                                "węzłów w pobliżu, mimo że Bluetooth jest włączony. Sama aplikacja nie " +
                                "odczytuje Twojej pozycji GPS przez to ustawienie (zgodnie z zasadą " +
                                "Zero-GPS), to wyłącznie wymóg systemu do samego skanowania BLE.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        }) {
                            Text("Otwórz ustawienia lokalizacji")
                        }
                    }
                }
            }
        }
        if (!viewModel.bleAdvertisingSupported) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "⚠️ Ten telefon nie ma nadajnika BLE Advertising",
                            color = com.meow.straynet.ui.theme.WarningAmber,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "Chipset Bluetooth tego urządzenia potrafi tylko odbierać/skanować, nie potrafi " +
                                "nadawać. Ten telefon będzie widział statusy/wiadomości innych, ale jego " +
                                "własne statusy, wiadomości i ACK-i nigdy nie dotrą do nikogo. To ograniczenie " +
                                "sprzętowe, nie da się go naprawić w aplikacji.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else {
            bleAdvertiseError?.let { error ->
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "⚠️ Problem z nadawaniem BLE",
                                color = com.meow.straynet.ui.theme.WarningAmber,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            ShieldStatusBar(
                nearbyNodes = meshStats.nearbyNodeCount,
                relayed = meshStats.relayedPacketCount,
                blocked = blockedCount,
                relayEnabled = relayEnabled,
                myLocationLabel = myGpsFix?.let { (lat, lon) -> "%.5f, %.5f (GPS)".format(lat, lon) }
                    ?: myAnchorHash?.let { hash -> anchorNames[hash] ?: "Węzeł %08x".format(hash) },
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

        if (!canSendMessages) {
            item {
                Text(
                    "Sparuj się z kimś w zakładce „Parowanie”, żeby móc wysyłać wiadomości — " +
                        "bez tego nikt nie odbierze Twojego statusu.",
                    color = com.meow.straynet.ui.theme.WarningAmber,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        item {
            QuickActionsRow(
                enabled = !survivalModeActive && canSendMessages,
                onSafeClick = { showPinDialog = true },
                onSosClick = { viewModel.sendQuickStatus(StatusCode.SOS_UWIEZIONY) },
                onWaterClick = { viewModel.sendQuickStatus(StatusCode.POTRZEBNA_WODA_JEDZENIE) },
                onMedsClick = { viewModel.sendQuickStatus(StatusCode.POTRZEBNE_LEKI) },
            )
        }

        feedback?.let { message ->
            val isError = message.startsWith("Błędny") || message.startsWith("⚠")
            item {
                Text(
                    message,
                    color = if (isError) com.meow.straynet.ui.theme.AlertRed else com.meow.straynet.ui.theme.SafeGreen,
                )
            }
        }

        item {
            Text(
                "Do kogo: wybierz „Cała rodzina” dla zwykłej (grupowej) wiadomości, albo jedną " +
                    "osobę dla prywatnej wiadomości, którą tylko ona może odszyfrować.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = messageRecipient == null,
                        onClick = { messageRecipient = null },
                        label = { Text("Cała rodzina (grupa)") },
                    )
                }
                items(familyMembers, key = { it.signer1 }) { member ->
                    val canDm = dmCapableMembers.any { it.signer1 == member.signer1 }
                    FilterChip(
                        selected = messageRecipient == member.signer1,
                        onClick = { if (canDm) messageRecipient = member.signer1 },
                        enabled = canDm,
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                        label = { Text(member.displayName) },
                    )
                }
            }
        }
        if (familyMembers.any { member -> dmCapableMembers.none { it.signer1 == member.signer1 } }) {
            item {
                Text(
                    "🔒 oznacza prywatną wiadomość. Osoby bez tej ikony dostępnej do wyboru trzeba " +
                        "ponownie sparować (nowy kod QR), żeby obsługiwały prywatne wiadomości.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = messageText,
                    onValueChange = { messageText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Krótka wiadomość (Karuzela 22B)") },
                    isError = overLimit,
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.sendShortText(messageText, messageRecipient)
                        messageText = ""
                    },
                    enabled = messageText.isNotBlank() && !overLimit && canSendMessages,
                ) {
                    Text("Wyślij")
                }
            }
        }
        item {
            // BUGFIX: sending a message over the 92-byte limit used to throw an uncaught
            // exception from inside MeshController and crash the whole app. This counter makes
            // the limit visible before that can happen, and the Send button above is disabled
            // past it as a second line of defense.
            Text(
                "$messageByteLength/${viewModel.maxMessageBytes} B",
                color = if (overLimit) com.meow.straynet.ui.theme.AlertRed else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        textSendFeedback?.let { message ->
            val isWarning = message.startsWith("⚠")
            item {
                Text(
                    message,
                    color = if (isWarning) com.meow.straynet.ui.theme.AlertRed else com.meow.straynet.ui.theme.SafeGreen,
                )
            }
        }

        if (sentTextMessages.isNotEmpty()) {
            item { Text("Wysłane wiadomości", style = MaterialTheme.typography.titleSmall) }
            items(sentTextMessages, key = { it.id }) { sent ->
                val recipientName = sent.recipientSigner1?.let { signer ->
                    familyMembers.find { it.signer1 == signer }?.displayName ?: "%04x".format(signer)
                }
                SentTextMessageRow(sent, recipientName)
            }
        }

        if (directMessages.isNotEmpty()) {
            item { Text("Wiadomości prywatne (odebrane)", style = MaterialTheme.typography.titleSmall) }
            items(directMessages, key = { it.id }) { message ->
                val senderName = familyMembers.find { it.signer1 == message.signer1 }?.displayName
                    ?: "%04x".format(message.signer1)
                DirectMessageRow(message, senderName)
            }
        }

        // Spec extension: full history lives on the Alerts screen's "Wiadomości" section — this
        // is just a quick "did anything new arrive" preview so the user doesn't have to switch
        // tabs to notice a text came in.
        if (recentTextMessages.isNotEmpty()) {
            item { Text("Ostatnie wiadomości grupowe", style = MaterialTheme.typography.titleSmall) }
            items(recentTextMessages, key = { it.id }) { message ->
                val senderName = familyMembers.find { it.signer1 == message.signer1 }?.displayName
                    ?: "%04x".format(message.signer1)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(message.textContent ?: "")
                        Text("Od: $senderName", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item { Text("Rodzina", style = androidx.compose.material3.MaterialTheme.typography.titleMedium) }

        items(familyMembers, key = { it.signer1 }) { member ->
            FamilyTile(
                member = member,
                anchorNames = anchorNames,
                catModeOn = meowProtocolUnlocked,
                onOpenRadar = { onOpenRadar(member.signer1) },
                onRemove = { memberPendingDeletion = member },
            )
        }
    }

    memberPendingDeletion?.let { member ->
        AlertDialog(
            onDismissRequest = { memberPendingDeletion = null },
            title = { Text("Usunąć z rodziny?") },
            text = { Text("Usuniesz \"${member.displayName}\" z listy. Historia statusów tej osoby zostanie utracona.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeMember(member.signer1)
                    memberPendingDeletion = null
                }) { Text("Usuń", color = com.meow.straynet.ui.theme.AlertRed) }
            },
            dismissButton = { TextButton(onClick = { memberPendingDeletion = null }) { Text("Anuluj") } },
        )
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
    myLocationLabel: String?,
    onToggleRelay: (Boolean) -> Unit,
    onForceSurvival: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Tarcza: Aktywna", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
            Text("Węzły w pobliżu: $nearbyNodes · Przekazane: $relayed · Zablokowane fake: $blocked")
            // "Moja lokalizacja": this device's own last-known Anchor_Hash (spec 6.1), e.g. set by
            // the Live Demo panel's "Symuluj minięcie węzła" button — previously tracked but
            // never shown anywhere, so the demo button looked like it did nothing.
            Text("Moja lokalizacja: ${myLocationLabel ?: "Nieznana (brak ostatniego węzła)"}")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Mesh Relay")
                Spacer(Modifier.width(8.dp))
                Switch(checked = relayEnabled, onCheckedChange = onToggleRelay)
                Spacer(Modifier.width(12.dp))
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
private fun FamilyTile(
    member: FamilyMemberEntity,
    anchorNames: Map<Long, String>,
    catModeOn: Boolean,
    onOpenRadar: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(member.displayName, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (member.critSos) {
                        Icon(Icons.Filled.LocalHospital, contentDescription = "SOS", tint = com.meow.straynet.ui.theme.AlertRed)
                    }
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Filled.Delete, contentDescription = "Usuń z rodziny")
                    }
                }
            }
            val statusLabel = member.lastStatusCode?.let {
                runCatching { com.meow.straynet.ui.CatLanguage.label(StatusCode.fromNibble(it), catModeOn) }.getOrNull()
            }
            Text("Status: ${statusLabel ?: "—"}")
            Text("Lokalizacja: ${locationLabel(member, anchorNames)}")
            member.lastUpdatedEpochMillis?.let { updatedAt ->
                Text("Wiek: ${ageMinutes(updatedAt)} min temu")
            }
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

@Composable
private fun SentTextMessageRow(sent: SentTextMessageEntity, recipientName: String?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("„${sent.textContent}”", style = MaterialTheme.typography.bodyMedium)
            Text(
                if (recipientName != null) "🔒 Prywatnie do: $recipientName" else "Do: Cała rodzina (grupa)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val status = if (sent.deliveredAckEpochMillis != null) {
                "✅ Odebrane przez %04x (%d min temu)".format(
                    sent.ackedBySigner1 ?: 0, ageMinutes(sent.deliveredAckEpochMillis),
                )
            } else {
                // No wire-format change needed/possible for this (22B frame has zero spare bits) —
                // this is a purely local/on-device timestamp from Room, never sent over the air.
                "📡 Wysłano %d min temu, oczekuje na potwierdzenie (ponawiane automatycznie)".format(
                    ageMinutes(sent.sentAtEpochMillis),
                )
            }
            Text(status, color = if (sent.deliveredAckEpochMillis != null) com.meow.straynet.ui.theme.SafeGreen else com.meow.straynet.ui.theme.WarningAmber)
        }
    }
}

@Composable
private fun DirectMessageRow(message: MessageEntity, senderName: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("🔒 „${message.textContent}”", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Od: $senderName · %d min temu".format(ageMinutes(message.receivedAtEpochMillis)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Spec 8.1: "Age_Min" — how many minutes old the member's last status update is. */
private fun ageMinutes(epochMillis: Long): Long =
    ((System.currentTimeMillis() - epochMillis) / 60_000L).coerceAtLeast(0)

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
