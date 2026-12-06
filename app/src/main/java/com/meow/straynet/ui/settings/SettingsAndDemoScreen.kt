package com.meow.straynet.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.meow.straynet.data.repository.NotificationMode
import com.meow.straynet.ui.rememberApp

@Composable
fun SettingsAndDemoScreen() {
    val app = rememberApp()
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(app))

    val shieldEnabled by viewModel.shieldEnabled.collectAsStateWithLifecycle()
    val gpsOptIn by viewModel.gpsOptIn.collectAsStateWithLifecycle()
    val internetBridge by viewModel.internetBridgeEnabled.collectAsStateWithLifecycle()
    val zeroSight by viewModel.zeroSightAccessibility.collectAsStateWithLifecycle()
    val forcedSurvival by viewModel.forcedSurvivalMode.collectAsStateWithLifecycle()
    val meowUnlocked by viewModel.meowProtocolUnlocked.collectAsStateWithLifecycle()
    val demoFeedback by viewModel.demoFeedback.collectAsStateWithLifecycle()
    val notificationMode by viewModel.notificationMode.collectAsStateWithLifecycle()
    val configuredPin by viewModel.configuredPin.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf("") }
    var officialAlertText by remember { mutableStateOf(SettingsViewModel.DEFAULT_OFFICIAL_ALERT_TEXT) }

    LazyColumn(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        item { Text("Ustawienia", style = MaterialTheme.typography.titleLarge) }

        item { SettingRow("Tarcza StrayNet (usługa w tle)", shieldEnabled, viewModel::setShieldEnabled) }
        if (!shieldEnabled) {
            item {
                Text(
                    "Wyłączone: urządzenie nie nadaje, nie nasłuchuje ani nie przekazuje niczego w sieci mesh " +
                        "i nie odbierze żadnych statusów ani alertów, dopóki nie włączysz tego ponownie.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        item { SettingRow("Dołączaj pozycję GPS (gdy dostępna)", gpsOptIn, viewModel::setGpsOptIn) }
        if (gpsOptIn) {
            item {
                Text(
                    "Status/punkt wysłany z włączonym GPS niesie prawdziwe, zaszyfrowane współrzędne " +
                        "zamiast Anchor_Hash. Wymaga realnego sygnału GPS na dworze — w budynku/piwnicy " +
                        "telefon może długo nie złapać pozycji i wtedy status wraca do trybu Anchor_Hash " +
                        "(patrz: „Moja lokalizacja” na Pulpicie).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { SettingRow("Most internetowy Zero-Knowledge", internetBridge, viewModel::setInternetBridgeEnabled) }
        item {
            Text(
                "Ten przełącznik włącza tylko *gotowość* mostu — StrayNet celowo nie ma jeszcze " +
                    "żadnego prawdziwego serwera przekaźnikowego po drugiej stronie (konkurs nie " +
                    "definiował jego protokołu), więc nawet po włączeniu nic faktycznie się przez " +
                    "internet nie wyśle. To świadomie pozostawiony interfejs na przyszłość (sekcja " +
                    "„Perspektywy rozwoju” niżej), a nie błąd.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { SettingRow("Tryb bezwzrokowy (TTS + przyciski głośności)", zeroSight, viewModel::setZeroSightAccessibility) }
        if (zeroSight) {
            item {
                Text(
                    "• 3x „Ciszej” w ciągu 2 sekund → wysyła „BEZPIECZNY” (potwierdzenie: 2 krótkie wibracje)\n" +
                        "• Przytrzymaj „Ciszej” przez 3 sekundy → wysyła „SOS UWIĘZIONY” (potwierdzenie: wibracja Morse'a ... --- ...)\n" +
                        "• Odebrane statusy i komunikaty rodziny/sztabu są automatycznie odczytywane na głos (Syntezator Mowy PL)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                )
            }
        }
        item { SettingRow("Wymuś tryb <20% Survival", forcedSurvival, { if (it) viewModel.demoForceLowBattery() else viewModel.demoClearForcedSurvival() }) }

        item { Divider(Modifier.padding(vertical = 12.dp)) }
        item { Text("Powiadomienia", style = MaterialTheme.typography.titleMedium) }
        item { NotificationModeRow(selected = notificationMode, onSelect = viewModel::setNotificationMode) }

        item { Divider(Modifier.padding(vertical = 12.dp)) }
        item { Text("PIN / Duress PIN", style = MaterialTheme.typography.titleMedium) }
        item {
            Text(
                "Aktualny PIN: $configuredPin. Wpisanie go na przycisku „BEZPIECZNY” wysyła normalny " +
                    "status. Wpisanie go odwróconego cyfrowo (tutaj: ${configuredPin.reversed()}) wysyła po cichu " +
                    "ukryte SOS, pokazując dokładnie to samo potwierdzenie — przydatne pod przymusem.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pin = it },
                    label = { Text("Nowy PIN (4 cyfry)") },
                )
                Button(onClick = { viewModel.setPin(pin); pin = "" }, enabled = pin.length == 4, modifier = Modifier.padding(start = 8.dp)) {
                    Text("Zapisz")
                }
            }
        }

        item { Divider(Modifier.padding(vertical = 12.dp)) }
        item { Text("O aplikacji / Perspektywy rozwoju", style = MaterialTheme.typography.titleMedium) }
        item {
            Text(
                "Węzły solarne ESP32 z nadawaniem Wi-Fi SSID (ramki SN:<Base64>) to kierunek rozwoju " +
                    "dla stacjonarnych punktów sztabowych — nieobecny w tej aplikacji mobilnej.",
                modifier = Modifier.padding(vertical = 4.dp),
            )
            Text(
                "M.E.O.W.",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.clickable { viewModel.onTeamLogoTapped() }.padding(vertical = 8.dp),
            )
            if (meowUnlocked) {
                Text("🐾 Tryb M.E.O.W. Protocol odblokowany: „Mama: Mruczy bezpiecznie”")
            }
        }

        item { Divider(Modifier.padding(vertical = 12.dp)) }
        item { Text("Panel Symulacji na Demo", style = MaterialTheme.typography.titleMedium) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::demoSimulatePassingShelter) {
                    Text("Symuluj minięcie węzła „Schron Politechnika”")
                }
                OutlinedButton(onClick = viewModel::demoInjectForgedPacket) {
                    Text("Wstrzyknij sfałszowany pakiet")
                }
                OutlinedTextField(
                    value = officialAlertText,
                    onValueChange = { officialAlertText = it },
                    label = { Text("Treść alertu sztabu") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = { viewModel.demoSendOfficialAlert(officialAlertText) }) {
                    Text("Symuluj zweryfikowany alert sztabu (OFFICIAL_CRYPTO)")
                }
                OutlinedButton(onClick = viewModel::demoForceLowBattery) {
                    Text("Wymuś baterię 18%")
                }
            }
        }
        demoFeedback?.let { message ->
            item {
                Text(
                    message,
                    color = com.meow.straynet.ui.theme.SafeGreen,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun NotificationModeRow(selected: NotificationMode, onSelect: (NotificationMode) -> Unit) {
    val options = listOf(
        NotificationMode.ALL to "Wszystkie",
        NotificationMode.FAMILY_AND_OFFICIAL to "Tylko Rodzina i Służby",
        NotificationMode.SILENT to "Wyciszone",
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = selected == mode,
                onClick = { onSelect(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun SettingRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
