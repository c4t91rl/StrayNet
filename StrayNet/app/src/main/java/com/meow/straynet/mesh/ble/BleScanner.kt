package com.meow.straynet.mesh.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Passive BLE scan with a hardware [ScanFilter] on the StrayNet manufacturer ID, so the chipset
 * (not the app CPU) discards every non-StrayNet advertisement before it ever reaches Kotlin
 * code (spec section 2.1).
 */
class BleScanner(context: Context) {
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val filters = listOf(
        ScanFilter.Builder()
            .setManufacturerData(STRAYNET_MANUFACTURER_ID, ByteArray(0))
            .build()
    )

    private val settings = ScanSettings.Builder()
        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        .build()

    data class RawFrame(val frameBytes: ByteArray, val rssi: Int, val deviceAddress: String)

    @SuppressLint("MissingPermission")
    fun observeFrames(): Flow<RawFrame> = callbackFlow {
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val payload = result.scanRecord
                    ?.getManufacturerSpecificData(STRAYNET_MANUFACTURER_ID)
                    ?: return
                if (payload.size != 22) return
                trySend(RawFrame(payload, result.rssi, result.device.address))
            }
        }
        // Defensive: BLUETOOTH_SCAN/ACCESS_FINE_LOCATION can be missing or revoked at runtime;
        // never let that crash the always-on Shield service's scan loop.
        try {
            adapter?.bluetoothLeScanner?.startScan(filters, settings, callback)
        } catch (e: SecurityException) {
            Log.w("BleScanner", "startScan denied (missing BLUETOOTH_SCAN?)", e)
        }
        awaitClose {
            try {
                adapter?.bluetoothLeScanner?.stopScan(callback)
            } catch (e: SecurityException) {
                Log.w("BleScanner", "stopScan denied", e)
            }
        }
    }
}
