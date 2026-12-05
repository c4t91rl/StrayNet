package com.example.straynet.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.os.Handler
import android.os.Looper
import com.example.straynet.util.BleUtils

object BleAdvertiser {

    /**
     * Broadcasts a BLE message for [durationMs] (default 1000ms, approx 10 transmissions)
     * and automatically stops when the duration expires.
     *
     * Returns an [AdvertiseCallback] that can be passed to [stopMessage] to stop manually.
     */
    @SuppressLint("MissingPermission")
    fun sendMessage(
        bluetoothAdapter: BluetoothAdapter?,
        message: String,
        durationMs: Long = BleUtils.DEFAULT_BROADCAST_DURATION_MS,
        manufacturerId: Int = BleUtils.DEFAULT_MANUFACTURER_ID,
        onStart: (String) -> Unit = {},
        onComplete: () -> Unit = {},
        onError: (String) -> Unit = {}
    ): AdvertiseCallback? {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            onError("Please enable Bluetooth first")
            onComplete()
            return null
        }

        val advertiser = bluetoothAdapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            onError("BLE Advertising not supported on this device")
            onComplete()
            return null
        }

        // Mode low latency advertises roughly every 100ms
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()

        val payloadBytes = BleUtils.trimToMaxUtf8Bytes(message, BleUtils.MAX_PAYLOAD_BYTES)
            .toByteArray(Charsets.UTF_8)

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(manufacturerId, payloadBytes)
            .build()

        val handler = Handler(Looper.getMainLooper())
        var callbackRef: AdvertiseCallback? = null
        var isStopped = false

        val stopRunnable = Runnable {
            if (!isStopped) {
                isStopped = true
                callbackRef?.let { callback ->
                    try {
                        advertiser.stopAdvertising(callback)
                    } catch (e: Exception) {
                        // Ignore failure during stop
                    }
                }
                onComplete()
            }
        }

        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                super.onStartSuccess(settingsInEffect)
                onStart(message)
                if (durationMs > 0) {
                    handler.postDelayed(stopRunnable, durationMs)
                }
            }

            override fun onStartFailure(errorCode: Int) {
                super.onStartFailure(errorCode)
                handler.removeCallbacks(stopRunnable)
                onError("Broadcast failed (error $errorCode)")
                onComplete()
            }
        }

        callbackRef = callback

        try {
            advertiser.startAdvertising(settings, data, callback)
        } catch (e: Exception) {
            onError("Error starting broadcast: ${e.localizedMessage}")
            onComplete()
            return null
        }

        return callback
    }

    /**
     * Manually stops an active BLE broadcast callback.
     */
    @SuppressLint("MissingPermission")
    fun stopMessage(
        bluetoothAdapter: BluetoothAdapter?,
        callback: AdvertiseCallback?
    ) {
        if (bluetoothAdapter != null && callback != null) {
            try {
                bluetoothAdapter.bluetoothLeAdvertiser?.stopAdvertising(callback)
            } catch (e: Exception) {
                // Ignore exception on stop
            }
        }
    }
}
