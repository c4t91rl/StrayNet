package com.example.straynet

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import com.example.straynet.accessibility.HapticFeedback
import com.example.straynet.accessibility.TtsManager
import com.example.straynet.accessibility.VolumeKeyHandler
import com.example.straynet.ble.BleMeshService
import com.example.straynet.ble.StrayBleAdvertiser
import com.example.straynet.crypto.StrayCrypto
import com.example.straynet.data.StrayRepository
import com.example.straynet.mesh.FragmentCarousel
import com.example.straynet.model.Frame22B
import com.example.straynet.model.PacketMode
import com.example.straynet.model.StatusCode
import com.example.straynet.ui.MainNavigationScreen
import com.example.straynet.ui.theme.StrayNetTheme
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {

    private lateinit var repository: StrayRepository
    private lateinit var ttsManager: TtsManager
    private lateinit var volumeKeyHandler: VolumeKeyHandler

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        manager.adapter
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions.values.all { it }
        if (granted) {
            BleMeshService.startService(applicationContext)
        } else {
            Toast.makeText(this, "Wymagane uprawnienia Bluetooth i mikrofonu dla StrayNet Mesh", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        repository = StrayRepository(applicationContext)
        ttsManager = TtsManager(applicationContext)

        // Initialize Volume Key Handler for Accessibility / Zero-Sight
        volumeKeyHandler = VolumeKeyHandler(
            onTripleVolDown = {
                HapticFeedback.vibrateTwoShort(this)
                sendStatusBroadcast(StatusCode.BEZPIECZNY, false)
                Toast.makeText(this, "TRYB BEZWZROKOWY: Wysłano status JESTEM BEZPIECZNY", Toast.LENGTH_SHORT).show()
            },
            onLongVolDown = {
                HapticFeedback.vibrateMorseSos(this)
                sendStatusBroadcast(StatusCode.SOS_UWIEZIONY, true)
                Toast.makeText(this, "TRYB BEZWZROKOWY: Wysłano CRITICAL SOS!", Toast.LENGTH_SHORT).show()
            }
        )

        requestRequiredPermissions()

        setContent {
            StrayNetTheme {
                // TTS Alert Listener
                LaunchedEffect(Unit) {
                    repository.ttsAlertFlow.collectLatest { alertText ->
                        if (repository.prefs.ttsEnabled) {
                            ttsManager.speak(alertText)
                        }
                    }
                }

                MainNavigationScreen(
                    repository = repository,
                    onSendStatus = { status, critSos ->
                        sendStatusBroadcast(status, critSos)
                    },
                    onSendTextMessage = { text ->
                        sendTextMessageCarousel(text)
                    },
                    onSendPairHello = { familyKeyHex, targetSigner1 ->
                        sendPairHello(familyKeyHex, targetSigner1)
                    }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (volumeKeyHandler.onKeyDown(keyCode, event)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun sendStatusBroadcast(statusCode: StatusCode, critSos: Boolean) {
        val members = repository.familyMembers.value
        val mySigner1 = repository.prefs.mySignerId
        val msgSeq = repository.getNextMsgSeq()
        val currentT = StrayCrypto.getCurrentT()

        val locBytes = if (repository.prefs.optionalGpsEnabled) {
            Frame22B.createLocationBytesForGps(0, 0)
        } else {
            Frame22B.createLocationBytesForAnchor(repository.prefs.currentAnchorHash)
        }

        val mode = if (repository.prefs.optionalGpsEnabled) PacketMode.STATUS_GPS else PacketMode.STATUS_ZERO_GPS

        for (member in members) {
            val kAuth = StrayCrypto.deriveKAuth(member.familyKeyHex)
            val authTag = StrayCrypto.computeAuthTag(kAuth, currentT, statusCode.code, msgSeq, locBytes)

            val frame = Frame22B(
                packetMode = mode,
                critSos = critSos,
                isMoving = false,
                hopCount = 0,
                statusCode = statusCode,
                batteryNibble = 15,
                signer1 = mySigner1,
                msgSeq = msgSeq,
                ttl = 60,
                locationBytes = locBytes,
                authTag = authTag
            )

            StrayBleAdvertiser.advertiseFrame(
                bluetoothAdapter = bluetoothAdapter,
                frame = frame,
                durationMs = 1200L,
                onStart = {
                    repository.markMemberSent(member.signer1)
                }
            )
        }
        Toast.makeText(this, "Wysłano status: ${statusCode.labelPl}", Toast.LENGTH_SHORT).show()
    }

    private fun sendTextMessageCarousel(text: String) {
        val members = repository.familyMembers.value
        val mySigner1 = repository.prefs.mySignerId
        val msgSeq = repository.getNextMsgSeq()

        if (members.isEmpty()) {
            Toast.makeText(this, "Dodaj przynajmniej jedną osobę do rodziny, aby wysłać wiadomość", Toast.LENGTH_SHORT).show()
            return
        }

        for (member in members) {
            val kAuth = StrayCrypto.deriveKAuth(member.familyKeyHex)
            val kEnc = StrayCrypto.deriveKEnc(member.familyKeyHex)

            val chunked = FragmentCarousel.encodeTextMessage(
                text = text,
                signer1 = mySigner1,
                msgSeq = msgSeq,
                kAuth = kAuth,
                kEnc = kEnc
            )

            StrayBleAdvertiser.advertiseFragmentCarousel(
                bluetoothAdapter = bluetoothAdapter,
                frames = chunked.frames,
                totalDurationMs = 12000L
            )
        }
        repository.markAllMembersSent()
        Toast.makeText(this, "Wysłano wiadomość tekstową w Karuzeli 22B!", Toast.LENGTH_SHORT).show()
    }

    private fun sendPairHello(familyKeyHex: String, targetSigner1: Int) {
        val mySigner1 = repository.prefs.mySignerId
        val msgSeq = repository.getNextMsgSeq()
        val kAuth = StrayCrypto.deriveKAuth(familyKeyHex)
        val currentT = StrayCrypto.getCurrentT()

        val authTag = StrayCrypto.computeAuthTag(kAuth, currentT, StatusCode.PAIR_HELLO.code, msgSeq, ByteArray(4))

        val frame = Frame22B(
            packetMode = PacketMode.STATUS_ZERO_GPS,
            critSos = false,
            isMoving = false,
            hopCount = 0,
            statusCode = StatusCode.PAIR_HELLO,
            batteryNibble = 15,
            signer1 = mySigner1,
            msgSeq = msgSeq,
            ttl = 60,
            authTag = authTag
        )

        StrayBleAdvertiser.advertiseFrame(
            bluetoothAdapter = bluetoothAdapter,
            frame = frame,
            durationMs = 2000L
        )
    }

    private fun requestRequiredPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            BleMeshService.startService(applicationContext)
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    override fun onDestroy() {
        ttsManager.shutdown()
        super.onDestroy()
    }
}
