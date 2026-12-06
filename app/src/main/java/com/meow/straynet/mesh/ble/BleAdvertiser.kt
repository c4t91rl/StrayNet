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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    // BUGFIX ("jeden telefon w ogóle nie nadaje, mimo że skanuje i odbiera poprawnie"): a real,
    // non-trivial number of (mostly budget) Android chipsets either don't expose a
    // BluetoothLeAdvertiser at all (adapter.bluetoothLeAdvertiser == null — the whole radio can
    // receive/scan but not transmit advertisements) or silently deny BLUETOOTH_ADVERTISE at
    // runtime. Before this fix every such failure was swallowed into a logcat-only Log.w with no
    // UI-visible trace whatsoever — from the user's side it looked exactly like "communication
    // doesn't work", with zero way to tell a hardware/permission limitation apart from an actual
    // app bug. Surfaced here so MeshController -> DashboardScreen can show a plain-language
    // warning banner instead.
    private val _lastAdvertiseError = MutableStateFlow<String?>(null)
    val lastAdvertiseError: StateFlow<String?> = _lastAdvertiseError.asStateFlow()

    /** False on chipsets whose Bluetooth radio simply cannot transmit BLE advertisements at all
     * (common on some budget Android devices) — scanning/receiving still works fine on these.
     * BUGFIX: this is read eagerly the moment the Dashboard opens (DashboardViewModel's
     * property initializer), so any unexpected exception here — e.g. some OEM Bluetooth stacks
     * throwing out of getBluetoothLeAdvertiser() instead of just returning null — would crash the
     * entire app on every single launch, making every feature look broken at once. Never let that
     * happen; worst case this just falls back to reporting "not supported". */
    val isAdvertisingSupported: Boolean
        get() = try {
            advertiser != null
        } catch (e: Exception) {
            Log.w("BleAdvertiser", "isAdvertisingSupported check failed", e)
            false
        }

    private val settings: AdvertiseSettings = AdvertiseSettings.Builder()
        .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
        .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
        .setConnectable(false)
        .build()

    // A BLE advertiser only has one (or a handful of) native advertising slot(s). Legacy
    // advertising keeps repeating the same payload *forever* until explicitly stopped — so
    // every public entry point here funnels through this mutex and always stops whatever was
    // previously advertising before starting the next one. Without this, the very first
    // broadcastOnce()/runFragmentCarousel() call would occupy the slot permanently and every
    // later send (the next status, the automatic ACK, a mesh relay rebroadcast) would silently
    // fail with ADVERTISE_FAILED_TOO_MANY_ADVERTISERS/ALREADY_STARTED — which is exactly what
    // made real-device communication appear completely dead after the first message.
    private val advertisingLock = Mutex()

    /**
     * Broadcasts a single 22-byte frame for [durationMillis] (long enough for a passive
     * scanner's duty cycle to catch it), then stops so the advertiser slot is free again.
     */
    suspend fun broadcastOnce(
        frameBytes: ByteArray,
        durationMillis: Long = DEFAULT_SINGLE_FRAME_DURATION_MS,
        callback: AdvertiseCallback? = null,
    ) {
        require(frameBytes.size == 22) { "StrayNet frames are always 22 bytes" }
        advertisingLock.withLock {
            stopRaw(callback)
            startRaw(frameBytes, callback)
            delay(durationMillis)
            stopRaw(callback)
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
        advertisingLock.withLock {
            val start = System.currentTimeMillis()
            var index = 0
            while (System.currentTimeMillis() - start < totalDurationMillis) {
                val frame = fragments[index % fragments.size]
                stopRaw(null)
                startRaw(frame, null)
                delay(random.nextLong(250, 301))
                index++
            }
            stopRaw(null)
        }
    }

    /** Stops whatever is currently advertising, if anything (safe to call speculatively). */
    suspend fun stop(callback: AdvertiseCallback? = null) {
        advertisingLock.withLock { stopRaw(callback) }
    }

    /**
     * Re-broadcasts the same frame [repeats] times with a short gap in between, instead of a
     * single ~1.2s shot. Used for sends that have no higher-level resend-until-acked loop of
     * their own (point/hazard reports and retractions, Reverse-ACKs, PAIR_HELLO, the official
     * alert header) — a single broadcastOnce() only has a narrow window for a passive scanner on
     * another phone to actually be listening at that exact moment, which was a real source of
     * "it sometimes just doesn't arrive" on real devices.
     */
    suspend fun broadcastBurst(
        frameBytes: ByteArray,
        repeats: Int = 3,
        singleDurationMillis: Long = 900L,
        gapMillis: Long = 300L,
    ) {
        repeat(repeats) { index ->
            broadcastOnce(frameBytes, singleDurationMillis)
            if (index != repeats - 1) delay(gapMillis)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRaw(frameBytes: ByteArray, callback: AdvertiseCallback?) {
        val adv = advertiser
        if (adv == null) {
            _lastAdvertiseError.value =
                "To urządzenie nie udostępnia nadajnika BLE Advertising (chipset nie obsługuje " +
                    "nadawania) — może tylko odbierać/skanować, nigdy nie będzie w stanie wysłać " +
                    "statusu/wiadomości do innych telefonów."
            return
        }
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(STRAYNET_MANUFACTURER_ID, frameBytes)
            .build()
        // Defensive: BLUETOOTH_ADVERTISE can be revoked at runtime (system Settings) after the
        // app already started; never let that crash the always-on Shield service.
        try {
            adv.startAdvertising(settings, data, callback ?: diagnosticCallback)
        } catch (e: SecurityException) {
            _lastAdvertiseError.value =
                "Brak uprawnienia BLUETOOTH_ADVERTISE — włącz je ręcznie w Ustawieniach systemowych " +
                    "aplikacji, inaczej ten telefon nigdy nic nie wyśle."
            Log.w("BleAdvertiser", "startAdvertising denied (missing BLUETOOTH_ADVERTISE?)", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopRaw(callback: AdvertiseCallback?) {
        try {
            advertiser?.stopAdvertising(callback ?: diagnosticCallback)
        } catch (e: SecurityException) {
            Log.w("BleAdvertiser", "stopAdvertising denied", e)
        }
    }

    // IMPORTANT: must stay a single persistent instance reused identically as the default
    // callback in both startRaw and stopRaw — BluetoothLeAdvertiser.stopAdvertising(callback)
    // only actually cancels the matching startAdvertising(callback) call if given the exact same
    // callback object reference. A fresh object per call would silently break stopAdvertising.
    private val diagnosticCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            _lastAdvertiseError.value = null
        }

        override fun onStartFailure(errorCode: Int) {
            Log.w("BleAdvertiser", "startAdvertising failed: errorCode=$errorCode")
            _lastAdvertiseError.value = when (errorCode) {
                ADVERTISE_FAILED_DATA_TOO_LARGE ->
                    "Ramka za duża dla nadawania BLE (ADVERTISE_FAILED_DATA_TOO_LARGE)."
                ADVERTISE_FAILED_TOO_MANY_ADVERTISERS ->
                    "Zbyt wiele jednoczesnych nadajników BLE na tym telefonie (ADVERTISE_FAILED_TOO_MANY_ADVERTISERS)."
                ADVERTISE_FAILED_ALREADY_STARTED ->
                    "Nadawanie BLE już trwało w momencie startu nowego (ADVERTISE_FAILED_ALREADY_STARTED)."
                ADVERTISE_FAILED_INTERNAL_ERROR ->
                    "Wewnętrzny błąd sterownika Bluetooth tego telefonu (ADVERTISE_FAILED_INTERNAL_ERROR)."
                ADVERTISE_FAILED_FEATURE_UNSUPPORTED ->
                    "Ten chipset Bluetooth nie obsługuje nadawania BLE Advertising wcale (ADVERTISE_FAILED_FEATURE_UNSUPPORTED)."
                else -> "Nieznany błąd nadawania BLE (kod $errorCode)."
            }
        }
    }

    companion object {
        private const val DEFAULT_SINGLE_FRAME_DURATION_MS = 1_200L
    }
}
