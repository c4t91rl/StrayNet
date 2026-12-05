package com.example.straynet.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import com.example.straynet.model.BlePacket
import com.example.straynet.util.BleUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BleScanner {

    @SuppressLint("MissingPermission")
    fun startScan(
        bluetoothAdapter: BluetoothAdapter?,
        manufacturerId: Int = BleUtils.DEFAULT_MANUFACTURER_ID,
        onPacketReceived: (BlePacket) -> Unit,
        onError: (String) -> Unit
    ): ScanCallback? {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            onError("Please enable Bluetooth first")
            return null
        }

        val scanner = bluetoothAdapter.bluetoothLeScanner
        if (scanner == null) {
            onError("BLE Scanner not available")
            return null
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                super.onScanResult(callbackType, result)
                val scanRecord = result.scanRecord ?: return

                val data = scanRecord.getManufacturerSpecificData(manufacturerId)
                if (data != null && data.isNotEmpty()) {
                    val message = String(data, Charsets.UTF_8)
                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

                    val packet = BlePacket(
                        address = result.device.address ?: "Unknown",
                        message = message,
                        rssi = result.rssi,
                        timestamp = time,
                        receivedTimeMillis = System.currentTimeMillis()
                    )

                    onPacketReceived(packet)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                super.onScanFailed(errorCode)
                onError("Scan failed with error: $errorCode")
            }
        }

        try {
            scanner.startScan(null, settings, callback)
        } catch (e: Exception) {
            onError("Error starting scan: ${e.localizedMessage}")
            return null
        }

        return callback
    }

    @SuppressLint("MissingPermission")
    fun stopScan(
        bluetoothAdapter: BluetoothAdapter?,
        callback: ScanCallback?
    ) {
        if (bluetoothAdapter != null && callback != null) {
            try {
                bluetoothAdapter.bluetoothLeScanner?.stopScan(callback)
            } catch (e: Exception) {
                // Ignore exception on stop
            }
        }
    }
}
