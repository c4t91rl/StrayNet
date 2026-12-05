package com.example.straynet.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import com.example.straynet.model.Frame22B

object StrayBleScanner {

    const val MANUFACTURER_ID = 0x534E

    @SuppressLint("MissingPermission")
    fun startScan(
        bluetoothAdapter: BluetoothAdapter?,
        scanMode: Int = ScanSettings.SCAN_MODE_LOW_LATENCY,
        onFrameReceived: (Frame22B, Int) -> Unit, // (Frame, RSSI)
        onError: (String) -> Unit
    ): ScanCallback? {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            onError("Bluetooth jest wyłączony")
            return null
        }

        val scanner = bluetoothAdapter.bluetoothLeScanner
        if (scanner == null) {
            onError("BLE Scanner jest niedostępny")
            return null
        }

        val settings = ScanSettings.Builder()
            .setScanMode(scanMode)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                super.onScanResult(callbackType, result)
                val scanRecord = result.scanRecord ?: return
                val data = scanRecord.getManufacturerSpecificData(MANUFACTURER_ID)
                if (data != null && data.size >= 22) {
                    val frame = Frame22B.parse(data)
                    if (frame != null) {
                        onFrameReceived(frame, result.rssi)
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                super.onScanFailed(errorCode)
                onError("Skanowanie BLE nie powiodło się (kod: $errorCode)")
            }
        }

        try {
            // Pass null for filters to ensure 100% reliable software filtering across all Android devices & vendors
            scanner.startScan(null, settings, callback)
        } catch (e: Exception) {
            onError("Błąd startu skanowania: ${e.localizedMessage}")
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
                // Ignore
            }
        }
    }
}
