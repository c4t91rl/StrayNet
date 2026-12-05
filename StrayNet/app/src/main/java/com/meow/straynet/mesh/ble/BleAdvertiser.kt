package com.meow.straynet.mesh.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.util.Log
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * Connectionless BLE Legacy Advertising of single 22-byte StrayNet frames, and the
 * Round-Robin "Fragment Carousel" for the 22B text-chunking transport (spec sections
 * 2.1 / 2.2). Deliberately never touches BluetoothGatt — every frame is broadcast-only.
 *
 * NOTE: Android does not let an app directly schedule BLE Resolvable Private Address
 * rotation on a 15-minute cadence; this relies on the OS/chipset's own BLE privacy address
 * rotation (typically already on the order of minutes) rather than app-level control.
 */
class BleAdvertiser(context: Context) {
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter
    private val advertiser: BluetoothLeAdvertiser? get() = adapter?.bluetoothLeAdvertiser

    private val settings: AdvertiseSettings = AdvertiseSettings.Builder()
        .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
        .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
        .setConnectable(false)
        .build()

    @SuppressLint("MissingPermission")
    fun broadcastOnce(frameBytes: ByteArray, callback: AdvertiseCallback? = null) {
        require(frameBytes.size == 22) { "StrayNet frames are always 22 bytes" }
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(STRAYNET_MANUFACTURER_ID, frameBytes)
            .build()
        // Defensive: BLUETOOTH_ADVERTISE can be revoked at runtime (system Settings) after the
        // app already started; never let that crash the always-on Shield service.
        try {
            advertiser?.startAdvertising(settings, data, callback ?: NoopCallback)
        } catch (e: SecurityException) {
            Log.w("BleAdvertiser", "startAdvertising denied (missing BLUETOOTH_ADVERTISE?)", e)
        }
    }

    @SuppressLint("MissingPermission")
    fun stop(callback: AdvertiseCallback? = null) {
        try {
            advertiser?.stopAdvertising(callback ?: NoopCallback)
        } catch (e: SecurityException) {
            Log.w("BleAdvertiser", "stopAdvertising denied", e)
        }
    }

    /**
     * Rotates through [fragments] every 250-300ms for ~10-15s (spec section 2.2), so any
     * passive scanner has many chances to catch each chunk regardless of arrival order.
     */
    suspend fun runFragmentCarousel(
        fragments: List<ByteArray>,
        totalDurationMillis: Long = 12_000,
        random: Random = Random.Default,
    ) {
        if (fragments.isEmpty()) return
        val start = System.currentTimeMillis()
        var index = 0
        while (System.currentTimeMillis() - start < totalDurationMillis) {
            val frame = fragments[index % fragments.size]
            stop()
            broadcastOnce(frame)
            delay(random.nextLong(250, 301))
            index++
        }
        stop()
    }

    private object NoopCallback : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            Log.w("BleAdvertiser", "startAdvertising failed: errorCode=$errorCode")
        }
    }
}
