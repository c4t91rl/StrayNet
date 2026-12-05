package com.example.straynet.ble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.straynet.data.StrayRepository
import com.example.straynet.mesh.MeshRouter

class BleMeshService : Service() {

    companion object {
        const val CHANNEL_ID = "straynet_mesh_channel"
        const val NOTIF_ID = 1001

        fun startService(context: Context) {
            val intent = Intent(context, BleMeshService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            context.stopService(Intent(context, BleMeshService::class.java))
        }
    }

    private lateinit var repository: StrayRepository
    private lateinit var meshRouter: MeshRouter

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        manager.adapter
    }

    private var scanCallback: ScanCallback? = null
    private var isServiceRunning = false

    override fun onCreate() {
        super.onCreate()
        repository = StrayRepository(applicationContext)
        meshRouter = MeshRouter(repository, bluetoothAdapter)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, createNotification())
        if (!isServiceRunning) {
            isServiceRunning = true
            startContinuousScan()
        }
        return START_STICKY
    }

    private fun startContinuousScan() {
        scanCallback?.let { StrayBleScanner.stopScan(bluetoothAdapter, it) }

        val scanMode = if (repository.prefs.survivalModeActive) {
            ScanSettings.SCAN_MODE_LOW_POWER
        } else {
            ScanSettings.SCAN_MODE_LOW_LATENCY
        }

        val cb = StrayBleScanner.startScan(
            bluetoothAdapter = bluetoothAdapter,
            scanMode = scanMode,
            onFrameReceived = { frame, rssi ->
                meshRouter.processIncomingFrame(frame, rssi)
                updateNotification()
            },
            onError = {}
        )
        scanCallback = cb
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Tarcza StrayNet Mesh",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Stale skanuje i przesyła bezpieczne komunikaty w sieci Mesh"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val relayed = repository.relayedPacketsCount.value
        val blocked = repository.blockedFakePacketsCount.value

        val content = "Tarcza Aktywna | Przekazano: $relayed | Zablokowano: $blocked | Bateria: ~1.5%/doba"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("StrayNet - Zero-Internet Mesh Active")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun updateNotification() {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIF_ID, createNotification())
        } catch (_: Exception) {
            // Ignored
        }
    }

    override fun onDestroy() {
        isServiceRunning = false
        scanCallback?.let { StrayBleScanner.stopScan(bluetoothAdapter, it) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
