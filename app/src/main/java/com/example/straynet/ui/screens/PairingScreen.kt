package com.example.straynet.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.straynet.data.StrayRepository
import com.example.straynet.util.QrCodeUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(
    repository: StrayRepository,
    onSendPairHello: (String, Int) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    // User's own pairing credentials
    var myName by remember { mutableStateOf(repository.prefs.userName) }
    val mySigner1 = repository.prefs.mySignerId
    val myKeyHex = repository.prefs.myFamilyKeyHex

    val myPairingUri = remember(myName, mySigner1, myKeyHex) {
        QrCodeUtils.generatePairingUri(myKeyHex, mySigner1, myName)
    }

    val qrBitmap: Bitmap? = remember(myPairingUri) {
        try {
            QrCodeUtils.generateQrBitmap(myPairingUri, 512)
        } catch (_: Exception) {
            null
        }
    }

    // Manual scan input
    var manualScanInput by remember { mutableStateOf("") }
    var scanStatusMessage by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {

        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Mój kod QR") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Skanuj / Dodaj") }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (selectedTab == 0) {
            // TAB 0: MY QR CODE
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Zeskanuj ten kod na drugim telefonie",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = myName,
                    onValueChange = {
                        myName = it
                        repository.prefs.userName = it
                    },
                    label = { Text("Moja nazwa użytkownika") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "ID Urządzenia: #%04X".format(mySigner1),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (qrBitmap != null) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "My Pairing QR Code",
                        modifier = Modifier.size(240.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "URI Parowania:",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = myPairingUri,
                            fontSize = 11.sp,
                            color = Color.Gray
                        )
                    }
                }
            }
        } else {
            // TAB 1: SCAN / PAIR FRIEND
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Zeskanuj lub wklej URI parowania bliskiego",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = manualScanInput,
                    onValueChange = { manualScanInput = it },
                    label = { Text("Wklej URI (straynet://pair?...)") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        val parsed = QrCodeUtils.parsePairingUri(manualScanInput.trim())
                        if (parsed != null) {
                            repository.prefs.myFamilyKeyHex = parsed.familyKeyHex
                            repository.addFamilyMember(
                                name = parsed.name,
                                familyKeyHex = parsed.familyKeyHex,
                                signer1 = parsed.signer1
                            )
                            onSendPairHello(parsed.familyKeyHex, parsed.signer1)
                            scanStatusMessage = "✅ Dodano: ${parsed.name}! Wysłano ramkę PAIR_HELLO (0xF)."
                            manualScanInput = ""
                        } else {
                            scanStatusMessage = "❌ Błąd: Nieprawidłowy format kodu QR / URI."
                        }
                    },
                    enabled = manualScanInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sparuj Urządzenie Natychmiast")
                }

                if (scanStatusMessage != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Text(
                            text = scanStatusMessage!!,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
