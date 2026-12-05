package com.example.straynet.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.os.Handler
import android.os.Looper
import com.example.straynet.model.Frame22B

object StrayBleAdvertiser {

    const val MANUFACTURER_ID = 0x534E

    @SuppressLint("MissingPermission")
    fun advertiseFrame(
        bluetoothAdapter: BluetoothAdapter?,
        frame: Frame22B,
        durationMs: Long = 1000L,
        onStart: () -> Unit = {},
        onComplete: () -> Unit = {},
        onError: (String) -> Unit = {}
    ): AdvertiseCallback? {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            onError("Bluetooth jest wyłączony")
            onComplete()
            return null
        }

        val advertiser = bluetoothAdapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            onError("Brak obsługi BLE Advertising w tym urządzeniu")
            onComplete()
            return null
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()

        val rawBytes = frame.toByteArray()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(MANUFACTURER_ID, rawBytes)
            .build()

        val handler = Handler(Looper.getMainLooper())
        var callbackRef: AdvertiseCallback? = null
        var isStopped = false

        val stopRunnable = Runnable {
            if (!isStopped) {
                isStopped = true
                callbackRef?.let { cb ->
                    try {
                        advertiser.stopAdvertising(cb)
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
                onStart()
                if (durationMs > 0) {
                    handler.postDelayed(stopRunnable, durationMs)
                }
            }

            override fun onStartFailure(errorCode: Int) {
                super.onStartFailure(errorCode)
                handler.removeCallbacks(stopRunnable)
                onError("Błąd reklamowania BLE (kod $errorCode)")
                onComplete()
            }
        }

        callbackRef = callback

        try {
            advertiser.startAdvertising(settings, data, callback)
        } catch (e: Exception) {
            onError("Błąd startu nadawania: ${e.localizedMessage}")
            onComplete()
            return null
        }

        return callback
    }

    /**
     * Round-robin advertising for Text Fragment Carousel
     */
    @SuppressLint("MissingPermission")
    fun advertiseFragmentCarousel(
        bluetoothAdapter: BluetoothAdapter?,
        frames: List<Frame22B>,
        totalDurationMs: Long = 12000L,
        onComplete: () -> Unit = {}
    ) {
        if (frames.isEmpty()) {
            onComplete()
            return
        }

        val handler = Handler(Looper.getMainLooper())
        var currentIndex = 0
        var activeCallback: AdvertiseCallback? = null
        val startTime = System.currentTimeMillis()

        fun rotateNext() {
            if (System.currentTimeMillis() - startTime >= totalDurationMs) {
                activeCallback?.let { cb ->
                    try {
                        bluetoothAdapter?.bluetoothLeAdvertiser?.stopAdvertising(cb)
                    } catch (e: Exception) {
                        // Ignore
                    }
                }
                onComplete()
                return
            }

            activeCallback?.let { cb ->
                try {
                    bluetoothAdapter?.bluetoothLeAdvertiser?.stopAdvertising(cb)
                } catch (e: Exception) {
                    // Ignore
                }
            }

            val currentFrame = frames[currentIndex % frames.size]
            currentIndex++

            activeCallback = advertiseFrame(
                bluetoothAdapter = bluetoothAdapter,
                frame = currentFrame,
                durationMs = 280L,
                onStart = {
                    handler.postDelayed({ rotateNext() }, 280L)
                },
                onComplete = {},
                onError = {
                    handler.postDelayed({ rotateNext() }, 280L)
                }
            )
        }

        rotateNext()
    }
}
