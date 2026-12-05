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
import com.meow.straynet.ui.rememberApp

@Composable
fun SettingsAndDemoScreen() {
    val app = rememberApp()
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(app))

    val gpsOptIn by viewModel.gpsOptIn.collectAsStateWithLifecycle()
    val internetBridge by viewModel.internetBridgeEnabled.collectAsStateWithLifecycle()
    val zeroSight by viewModel.zeroSightAccessibility.collectAsStateWithLifecycle()
    val forcedSurvival by viewModel.forcedSurvivalMode.collectAsStateWithLifecycle()
    val meowUnlocked by viewModel.meowProtocolUnlocked.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf("") }

    LazyColumn(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        item { Text("Ustawienia", style = MaterialTheme.typography.titleLarge) }

        item { SettingRow("Dołączaj pozycję GPS (gdy dostępna)", gpsOptIn, viewModel::setGpsOptIn) }
        item { SettingRow("Most internetowy Zero-Knowledge", internetBridge, viewModel::setInternetBridgeEnabled) }
        item { SettingRow("Tryb bezwzrokowy (TTS + przyciski głośności)", zeroSight, viewModel::setZeroSightAccessibility) }
        item { SettingRow("Wymuś tryb <20% Survival", forcedSurvival, { if (it) viewModel.demoForceLowBattery() else viewModel.demoClearForcedSurvival() }) }

        item { Divider(Modifier.padding(vertical = 12.dp)) }
        item { Text("PIN / Duress PIN", style = MaterialTheme.typography.titleMedium) }
        item {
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
                OutlinedButton(onClick = viewModel::demoSendOfficialAlert) {
                    Text("Symuluj zweryfikowany alert sztabu (OFFICIAL_CRYPTO)")
                }
                OutlinedButton(onClick = viewModel::demoForceLowBattery) {
                    Text("Wymuś baterię 18%")
                }
            }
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
