package com.example.straynet

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.ScanCallback
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.straynet.ble.BleAdvertiser
import com.example.straynet.ble.BleScanner
import com.example.straynet.model.BlePacket
import com.example.straynet.ui.theme.StrayNetTheme
import com.example.straynet.util.BleUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

class MainActivity : ComponentActivity() {

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothManager.adapter
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            StrayNetTheme {
                BleTransceiverScreen(
                    bluetoothAdapter = bluetoothAdapter,
                    manufacturerId = BleUtils.DEFAULT_MANUFACTURER_ID
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BleTransceiverScreen(
    bluetoothAdapter: BluetoothAdapter?,
    manufacturerId: Int
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    // Scanner state
    var isScanning by remember { mutableStateOf(false) }
    var currentScanCallback by remember { mutableStateOf<ScanCallback?>(null) }
    val receivedMessages = remember { mutableStateListOf<BlePacket>() }

    // Advertiser (Sender) state
    var messageInput by remember { mutableStateOf("") }
    var activeBroadcastMessage by remember { mutableStateOf<String?>(null) }
    var currentAdvertiseCallback by remember { mutableStateOf<AdvertiseCallback?>(null) }

    // Pending action to run after permissions are granted
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // --- PERIODIC CLEANUP OF EXPIRED MESSAGES (>30 seconds) ---
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(1000L)
            val currentTime = System.currentTimeMillis()
            receivedMessages.removeAll { currentTime - it.receivedTimeMillis >= BleUtils.MESSAGE_EXPIRATION_MS }
        }
    }

    // --- BLE SCAN FUNCTIONS ---
    @SuppressLint("MissingPermission")
    fun startBleScan() {
        currentScanCallback?.let {
            BleScanner.stopScan(bluetoothAdapter, it)
        }

        val callback = BleScanner.startScan(
            bluetoothAdapter = bluetoothAdapter,
            manufacturerId = manufacturerId,
            onPacketReceived = { packet ->
                // Deduplicate: If packet with same message exists, update in place; otherwise add to top
                val existingIndex = receivedMessages.indexOfFirst { it.message == packet.message }
                if (existingIndex >= 0) {
                    receivedMessages[existingIndex] = packet
                } else {
                    receivedMessages.add(0, packet)
                }
            },
            onError = { errorMsg ->
                Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
                isScanning = false
            }
        )

        if (callback != null) {
            currentScanCallback = callback
            isScanning = true
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan() {
        BleScanner.stopScan(bluetoothAdapter, currentScanCallback)
        currentScanCallback = null
        isScanning = false
    }

    // --- BLE ADVERTISE (SEND) FUNCTIONS ---
    @SuppressLint("MissingPermission")
    fun stopBleBroadcast() {
        BleAdvertiser.stopMessage(bluetoothAdapter, currentAdvertiseCallback)
        currentAdvertiseCallback = null
        activeBroadcastMessage = null
    }

    @SuppressLint("MissingPermission")
    fun startBleBroadcast(message: String) {
        // Stop any existing broadcast before starting new one
        stopBleBroadcast()

        val callback = BleAdvertiser.sendMessage(
            bluetoothAdapter = bluetoothAdapter,
            message = message,
            durationMs = BleUtils.DEFAULT_BROADCAST_DURATION_MS, // ~10 broadcasts over 1 second
            manufacturerId = manufacturerId,
            onStart = { msg ->
                activeBroadcastMessage = msg
            },
            onComplete = {
                activeBroadcastMessage = null
                currentAdvertiseCallback = null
            },
            onError = { errorMsg ->
                Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
            }
        )

        currentAdvertiseCallback = callback
    }

    // --- PERMISSIONS HANDLING ---
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            pendingAction?.invoke()
        } else {
            Toast.makeText(context, "Bluetooth permissions are required", Toast.LENGTH_SHORT).show()
        }
        pendingAction = null
    }

    fun runWithPermissions(action: () -> Unit) {
        val requiredPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }

        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            action()
        } else {
            pendingAction = action
            permissionLauncher.launch(requiredPermissions)
        }
    }

    // Clean up scanner and advertiser when leaving screen
    DisposableEffect(Unit) {
        onDispose {
            if (isScanning) stopBleScan()
            if (currentAdvertiseCallback != null) stopBleBroadcast()
        }
    }

    // --- UI ---
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("StrayNet BLE Transceiver") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            // ================= SENDER SECTION =================
            Text(
                text = "Send Broadcast Message",
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(8.dp))

            val byteCount = messageInput.toByteArray(Charsets.UTF_8).size

            OutlinedTextField(
                value = messageInput,
                onValueChange = { newText ->
                    messageInput = BleUtils.trimToMaxUtf8Bytes(newText, BleUtils.MAX_PAYLOAD_BYTES)
                },
                label = { Text("Enter message") },
                placeholder = { Text("SOS: EMERGENCY") },
                supportingText = { Text("$byteCount / 24 bytes") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        val trimmed = messageInput.trim()
                        if (trimmed.isNotEmpty()) {
                            runWithPermissions { startBleBroadcast(trimmed) }
                        }
                    },
                    enabled = messageInput.isNotBlank() && activeBroadcastMessage == null
                ) {
                    Text(if (activeBroadcastMessage == null) "Send (1s)" else "Broadcasting...")
                }

                if (activeBroadcastMessage != null) {
                    OutlinedButton(
                        onClick = { stopBleBroadcast() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Stop")
                    }
                }
            }

            if (activeBroadcastMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Text(
                        text = "Broadcasting (~10x / 1s): \"$activeBroadcastMessage\"",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            // ================= RECEIVER SECTION =================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (isScanning) stopBleScan() else runWithPermissions { startBleScan() }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isScanning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text(if (isScanning) "Stop Listening" else "Start Listening")
                }

                if (receivedMessages.isNotEmpty()) {
                    TextButton(onClick = { receivedMessages.clear() }) {
                        Text("Clear")
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (isScanning) "Scanning for broadcasts (Auto-clears after 30s)..." else "Scanner idle",
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(receivedMessages, key = { it.message }) { packet ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = packet.message,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )

                                OutlinedButton(
                                    onClick = {
                                        messageInput = packet.message
                                        runWithPermissions { startBleBroadcast(packet.message) }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text("Forward")
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "From: ${packet.address}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "${packet.rssi} dBm",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                text = "Time: ${packet.timestamp}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}
