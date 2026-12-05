package com.example.straynet

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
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
import com.example.straynet.ui.theme.StrayNetTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BlePacket(
    val address: String,
    val message: String,
    val rssi: Int,
    val timestamp: String
)

// Ensures the string never exceeds the 24-byte UTF-8 BLE payload limit
fun trimToMaxUtf8Bytes(text: String, maxBytes: Int = 24): String {
    var current = text
    while (current.toByteArray(Charsets.UTF_8).size > maxBytes && current.isNotEmpty()) {
        current = current.dropLast(1)
        if (current.isNotEmpty() && current.last().isHighSurrogate()) {
            current = current.dropLast(1)
        }
    }
    return current
}

class MainActivity : ComponentActivity() {

    private val manufacturerId = 0xFFFF // Matches C code Company ID 0xFFFF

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
                    manufacturerId = manufacturerId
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
    val receivedMessages = remember { mutableStateListOf<BlePacket>() }

    // Advertiser (Sender) state
    var messageInput by remember { mutableStateOf("") }
    var activeBroadcastMessage by remember { mutableStateOf<String?>(null) }
    var currentAdvertiseCallback by remember { mutableStateOf<AdvertiseCallback?>(null) }

    // Pending action to run after permissions are granted
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // --- SCANNER CALLBACK ---
    val scanCallback = remember {
        object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                super.onScanResult(callbackType, result)
                val scanRecord = result.scanRecord ?: return

                val data = scanRecord.getManufacturerSpecificData(manufacturerId)
                if (data != null && data.isNotEmpty()) {
                    val message = String(data, Charsets.UTF_8)
                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

                    val packet = BlePacket(
                        address = result.device.address,
                        message = message,
                        rssi = result.rssi,
                        timestamp = time
                    )

                    receivedMessages.add(0, packet)
                    if (receivedMessages.size > 100) {
                        receivedMessages.removeAt(receivedMessages.lastIndex)
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                super.onScanFailed(errorCode)
                Toast.makeText(context, "Scan failed with error: $errorCode", Toast.LENGTH_SHORT).show()
                isScanning = false
            }
        }
    }

    // --- BLE SCAN FUNCTIONS ---
    @SuppressLint("MissingPermission")
    fun startBleScan() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            Toast.makeText(context, "Please enable Bluetooth first", Toast.LENGTH_SHORT).show()
            return
        }

        val scanner = bluetoothAdapter.bluetoothLeScanner
        if (scanner == null) {
            Toast.makeText(context, "BLE Scanner not available", Toast.LENGTH_SHORT).show()
            return
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanner.startScan(null, settings, scanCallback)
        isScanning = true
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan() {
        bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        isScanning = false
    }

    // --- BLE ADVERTISE (SEND) FUNCTIONS ---
    @SuppressLint("MissingPermission")
    fun stopBleBroadcast() {
        currentAdvertiseCallback?.let { callback ->
            bluetoothAdapter?.bluetoothLeAdvertiser?.stopAdvertising(callback)
        }
        currentAdvertiseCallback = null
        activeBroadcastMessage = null
    }

    @SuppressLint("MissingPermission")
    fun startBleBroadcast(message: String) {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            Toast.makeText(context, "Please enable Bluetooth first", Toast.LENGTH_SHORT).show()
            return
        }

        val advertiser = bluetoothAdapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            Toast.makeText(context, "BLE Advertising not supported on this device", Toast.LENGTH_SHORT).show()
            return
        }

        // Stop previous broadcast if already sending
        stopBleBroadcast()

        // Matches C code: ~100ms interval, non-connectable (ADV_NONCONN_IND)
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()

        val payloadBytes = trimToMaxUtf8Bytes(message, 24).toByteArray(Charsets.UTF_8)

        // Omit device name & TX power so full 24 bytes remain available for payload
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(manufacturerId, payloadBytes)
            .build()

        val newCallback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                super.onStartSuccess(settingsInEffect)
                activeBroadcastMessage = message
            }

            override fun onStartFailure(errorCode: Int) {
                super.onStartFailure(errorCode)
                activeBroadcastMessage = null
                currentAdvertiseCallback = null
                Toast.makeText(context, "Broadcast failed (error $errorCode)", Toast.LENGTH_SHORT).show()
            }
        }

        currentAdvertiseCallback = newCallback
        advertiser.startAdvertising(settings, data, newCallback)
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

    // Clean up both scanner and advertiser when leaving screen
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
                    messageInput = trimToMaxUtf8Bytes(newText, 24)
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
                    enabled = messageInput.isNotBlank()
                ) {
                    Text(if (activeBroadcastMessage == null) "Send" else "Update Message")
                }

                if (activeBroadcastMessage != null) {
                    OutlinedButton(
                        onClick = { stopBleBroadcast() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Stop Sending")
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
                        text = "Broadcasting: \"$activeBroadcastMessage\"",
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
                text = if (isScanning) "Scanning for broadcasts (ID: 0xFFFF)..." else "Scanner idle",
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(receivedMessages) { packet ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = packet.message,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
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