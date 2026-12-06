package com.meow.straynet.mesh.ble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/**
 * BUGFIX ("2 na 3 telefony w ogóle nie widzą węzłów w pobliżu, mimo że trzeci odbiera i wysyła
 * normalnie"): the single most common real-device cause of "scanning/advertising just silently
 * does nothing" is the user denying the Bluetooth/location runtime-permission dialog on first
 * launch (easy to do by accident — a single tap on "Nie zezwalaj"), or simply having Bluetooth
 * turned off. Both of those failed completely silently before this fix: BleScanner/BleAdvertiser
 * caught the resulting SecurityException and only logged it, so nothing anywhere told the user
 * *why* their phone was mesh-deaf and mesh-blind — it looked exactly like an unexplained app bug,
 * identical on the surface to a real transport/protocol bug. This gives the Dashboard a concrete,
 * actionable thing to check and fix.
 *
 * BUGFIX #2 (same symptom, different root cause): on Android 8–11 (SDK < 31), the OS silently
 * returns *zero* BLE scan results — no exception, no ScanCallback.onScanFailed(), nothing — if
 * the system-wide Location toggle is switched off, even when ACCESS_FINE_LOCATION is granted.
 * (`neverForLocation` on the BLUETOOTH_SCAN permission only exempts this requirement on Android
 * 12+.) This is exactly why "2 of 3 test phones never show any nearby nodes" kept happening even
 * after every permission was granted and Bluetooth was confirmed on: those two phones were older
 * Android versions with system Location switched off, which nothing in the app ever checked.
 */
object BleReadiness {
    data class Status(
        val bluetoothOn: Boolean,
        val missingPermissions: List<String>,
        val locationServicesRequired: Boolean,
        val locationServicesOn: Boolean,
    ) {
        val isReady: Boolean
            get() = bluetoothOn && missingPermissions.isEmpty() &&
                (!locationServicesRequired || locationServicesOn)
    }

    fun check(context: Context): Status {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        val bluetoothOn = adapter?.isEnabled == true
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        // Only pre-Android-12 devices need the system Location toggle on for BLE scan results.
        val locationServicesRequired = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locationServicesOn = locationManager?.let { LocationManagerCompat.isLocationEnabled(it) } ?: true
        return Status(bluetoothOn, missing, locationServicesRequired, locationServicesOn)
    }

    fun permissionLabel(permission: String): String = when (permission) {
        Manifest.permission.BLUETOOTH_SCAN -> "Skanowanie Bluetooth"
        Manifest.permission.BLUETOOTH_ADVERTISE -> "Nadawanie Bluetooth"
        Manifest.permission.BLUETOOTH_CONNECT -> "Łączenie Bluetooth"
        Manifest.permission.ACCESS_FINE_LOCATION -> "Lokalizacja (wymagana przez BLE na starszym Androidzie)"
        else -> permission
    }
}
