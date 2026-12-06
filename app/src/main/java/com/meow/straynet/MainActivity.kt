package com.meow.straynet

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.meow.straynet.mesh.QrPairingUri
import com.meow.straynet.service.ShieldForegroundService
import com.meow.straynet.ui.navigation.StrayNetNavHost
import com.meow.straynet.ui.theme.StrayNetTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    // IMPORTANT: on Android 14+ (targetSdk 35), a `connectedDevice`-type foreground service
    // (our ShieldForegroundService) can only be started once at least one Bluetooth runtime
    // permission is already granted — starting it before the user answers the permission
    // dialog throws and crashes the app on first launch. So the service is only started here,
    // after the permission result comes back (and again on every onResume as a safety net, in
    // case the user grants permissions later from system Settings).
    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startShieldServiceIfPermitted()
    }

    // Zero-Sight accessibility (spec 7.3): volume-down tap/hold handling.
    private var volumeDownHeld = false
    private var volumeDownLongPressFired = false
    private var volumeDownLongPressJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handlePairingDeepLink(intent)
        requestPermissions.launch(requiredPermissions())
        startShieldServiceIfPermitted()

        setContent {
            val app = application as StrayNetApplication
            // Spec 7.2: survival mode is driven by MeshController's combined
            // forced-toggle-OR-real-battery<20% state, not just the manual demo switch.
            val survivalMode by app.meshController.survivalModeActive.collectAsStateWithLifecycle(initialValue = false)
            StrayNetTheme(survivalMode = survivalMode) {
                StrayNetNavHost()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Safety net: covers the user granting a previously-denied Bluetooth permission from
        // system Settings and coming back, without needing to relaunch the app.
        startShieldServiceIfPermitted()
    }

    /**
     * Starts the Tarcza foreground service only once it's actually safe to: on Android 12+
     * it needs at least one Bluetooth permission already granted (Android 14+ enforces this
     * for a `connectedDevice` foreground service type and crashes otherwise); pre-12, the
     * legacy BLUETOOTH/BLUETOOTH_ADMIN permissions are normal and granted at install time, so
     * there's nothing to wait for. Safe to call repeatedly — Android no-ops a duplicate start.
     */
    private fun startShieldServiceIfPermitted() {
        val hasBluetoothPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            ).any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
        } else {
            true
        }
        if (!hasBluetoothPermission) return
        // BUGFIX ("nie da się wyłączyć działania aplikacji w tle"): this used to start the
        // service unconditionally on every onCreate/onResume, so turning the Shield off in
        // Settings never actually stuck — the very next time the activity resumed, it came right
        // back. Now it only auto-(re)starts if the user hasn't explicitly disabled it.
        lifecycleScope.launch {
            val app = application as StrayNetApplication
            if (app.settingsRepository.shieldEnabled.first()) {
                ShieldForegroundService.start(this@MainActivity)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePairingDeepLink(intent)
    }

    private fun handlePairingDeepLink(intent: Intent?) {
        val uri = intent?.data?.toString() ?: return
        val payload = QrPairingUri.parse(uri) ?: return
        lifecycleScope.launch {
            (application as StrayNetApplication).handlePairingPayload(payload)
        }
    }

    /**
     * Repurposes the physical volume-down button when Zero-Sight accessibility is on (spec
     * 7.3): 3 short taps within 2s sends BEZPIECZNY, a 3s hold sends CRITICAL_SOS. Normal
     * volume behaviour is left untouched whenever the setting is off.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val app = application as StrayNetApplication
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && app.zeroSightAccessibility.enabled.value) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (!volumeDownHeld) {
                        volumeDownHeld = true
                        volumeDownLongPressFired = false
                        volumeDownLongPressJob = lifecycleScope.launch {
                            delay(3_000)
                            volumeDownLongPressFired = true
                            app.zeroSightAccessibility.onVolumeDownLongPress()
                        }
                    }
                    return true
                }
                KeyEvent.ACTION_UP -> {
                    if (volumeDownHeld) {
                        volumeDownHeld = false
                        volumeDownLongPressJob?.cancel()
                        if (!volumeDownLongPressFired) {
                            app.zeroSightAccessibility.onVolumeDownTap()
                        }
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun requiredPermissions(): Array<String> {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            // BUGFIX ("GPS nie działa wcale"): the optional GPS switch in Settings
            // (spec 6.2) needs this regardless of SDK level — it was previously only ever
            // requested implicitly as a side-effect of the pre-Android-12 BLE-scan branch
            // below, so GpsLocationProvider.currentFix() always returned null on every device,
            // opt-in toggle or not.
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions += Manifest.permission.BLUETOOTH_ADVERTISE
            permissions += Manifest.permission.BLUETOOTH_SCAN
            permissions += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            permissions += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        return permissions.toTypedArray()
    }
}
