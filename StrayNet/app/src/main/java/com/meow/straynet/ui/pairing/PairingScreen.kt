package com.meow.straynet.ui.pairing

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
                )
            })
        }

        scanOutcome?.let { outcome ->
            LaunchedEffect(outcome) {
                kotlinx.coroutines.delay(2500)
                viewModel.consumeScanOutcome()
            }
            when (outcome) {
                is ScanOutcome.Added -> Text("Dodano do rodziny: ${outcome.displayName}")
                ScanOutcome.InvalidCode -> Text("Nieprawidłowy kod StrayNet")
            }
        }
    }
}

@Composable
private fun MyQrTab(viewModel: PairingViewModel) {
    val bitmap by viewModel.myQrBitmap.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val current = bitmap
        if (current == null) {
            CircularProgressIndicator()
        } else {
            Image(bitmap = current.asImageBitmap(), contentDescription = "Mój kod parowania QR", modifier = Modifier.size(280.dp))
            Text("Poproś bliską osobę o zeskanowanie tego kodu.")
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
