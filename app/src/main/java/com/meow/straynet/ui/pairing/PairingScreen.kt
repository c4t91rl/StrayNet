package com.meow.straynet.ui.pairing

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.meow.straynet.mesh.QrPairingUri
import com.meow.straynet.ui.rememberApp

@Composable
fun PairingScreen() {
    val app = rememberApp()
    val viewModel: PairingViewModel = viewModel(factory = PairingViewModel.factory(app))
    var tabIndex by remember { mutableIntStateOf(0) }

    val scanOutcome by viewModel.scanOutcome.collectAsStateWithLifecycle()
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { viewModel.onQrScanned(it) }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Mój kod QR") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Skanuj kod bliskiego") })
        }

        when (tabIndex) {
            0 -> MyQrTab(viewModel)
            1 -> ScanTab(onStartScan = {
                scanLauncher.launch(
                    ScanOptions()
                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt("Zeskanuj kod QR bliskiej osoby")
                        .setBeepEnabled(true)
                        // BUGFIX ("skaner jest horyzontalny"): zxing's ORIENTATION_LOCKED intent
                        // extra defaults to true, which makes CaptureActivity lock to whatever
                        // physical orientation the phone happened to be in *at the moment it
                        // launched* (by calling setRequestedOrientation itself) — silently
                        // overriding the AndroidManifest's screenOrientation="portrait" override
                        // below it. Explicitly disabling it here is what actually lets the
                        // manifest's portrait lock take effect.
                        .setOrientationLocked(false)
                )
            })
        }

        scanOutcome?.let { outcome ->
            when (outcome) {
                is ScanOutcome.Added -> {
                    LaunchedEffect(outcome) {
                        kotlinx.coroutines.delay(2500)
                        viewModel.consumeScanOutcome()
                    }
                    Text("Dodano do rodziny: ${outcome.displayName}")
                }
                ScanOutcome.InvalidCode -> {
                    LaunchedEffect(outcome) {
                        kotlinx.coroutines.delay(2500)
                        viewModel.consumeScanOutcome()
                    }
                    Text("Nieprawidłowy kod StrayNet")
                }
                is ScanOutcome.ConfirmOverwrite -> {
                    // Deliberately no auto-dismiss timer here: this needs an explicit decision,
                    // since confirming silently cuts off every family member already paired.
                    AlertDialog(
                        onDismissRequest = viewModel::consumeScanOutcome,
                        title = { Text("Zmienić klucz rodzinny?") },
                        text = {
                            Text(
                                "Ten kod QR należy do innej rodziny/innego klucza niż Twój obecny. " +
                                    "Zeskanowanie go zastąpi Twój obecny klucz rodzinny — wszyscy " +
                                    "dotychczas sparowani bliscy przestaną się z Tobą komunikować, " +
                                    "dopóki nie sparujecie się ponownie."
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { viewModel.confirmOverwriteAndPair(outcome.payload) }) {
                                Text("Zamień klucz i paruj", color = com.meow.straynet.ui.theme.AlertRed)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = viewModel::consumeScanOutcome) { Text("Anuluj") }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MyQrTab(viewModel: PairingViewModel) {
    val bitmap by viewModel.myQrBitmap.collectAsStateWithLifecycle()
    val myName by viewModel.myDisplayName.collectAsStateWithLifecycle()
    val fingerprint by viewModel.familyKeyFingerprint.collectAsStateWithLifecycle()
    var nameField by remember(myName) { mutableStateOf(myName) }

    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // BUGFIX: this device used to have no way at all to set its own name — every QR code it
        // generated silently encoded the fallback "Ja" ("Me"), so everyone who scanned it saw
        // the literal word "Ja" show up in their own family list instead of a real identity.
        OutlinedTextField(
            value = nameField,
            onValueChange = { nameField = it },
            label = { Text("Twoje imię (widoczne u innych po zeskanowaniu)") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { viewModel.setMyDisplayName(nameField.trim()) },
            enabled = nameField.isNotBlank() && nameField.trim() != myName,
            modifier = Modifier.padding(top = 8.dp),
        ) { Text("Zapisz imię") }

        if (myName.isBlank()) {
            Text(
                "⚠ Nie ustawiono jeszcze imienia — bliscy zobaczą „Nowy kontakt” zamiast Twojej nazwy.",
                color = com.meow.straynet.ui.theme.WarningAmber,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        val current = bitmap
        if (current == null) {
            CircularProgressIndicator(modifier = Modifier.padding(top = 24.dp))
        } else {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = "Mój kod parowania QR",
                modifier = Modifier.size(260.dp).padding(top = 16.dp),
            )
            Text("Poproś bliską osobę o zeskanowanie tego kodu.")
            if (fingerprint.isNotBlank()) {
                Text(
                    "Odcisk klucza rodziny: $fingerprint — porównaj głośno z drugim telefonem, " +
                        "żeby upewnić się, że macie ten sam klucz.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ScanTab(onStartScan: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Zeskanuj kod QR wyświetlony na telefonie bliskiej osoby.")
        Button(onClick = onStartScan, modifier = Modifier.padding(top = 16.dp)) { Text("Otwórz skaner") }
    }
}
