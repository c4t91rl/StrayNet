package com.meow.straynet.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "straynet_settings")

enum class NotificationMode { ALL, FAMILY_AND_OFFICIAL, SILENT }

/**
 * User-facing toggles from Settings & Demo Panel (spec sections 6, 7, 8.6). Everything here
 * defaults to the privacy-preserving / battery-preserving option (Zero-GPS, relay on,
 * notifications limited to family+official).
 */
class SettingsRepository(private val context: Context) {

    // BUGFIX ("nie da się wyłączyć działania aplikacji w tle"): previously there was no way to
    // actually turn the always-on Tarcza off — the foreground service had no stop() path and
    // MainActivity re-started it on every onCreate/onResume no matter what. This persists the
    // user's explicit choice so a disabled Shield stays disabled across restarts.
    val shieldEnabled: Flow<Boolean> = read(KEY_SHIELD_ENABLED, default = true)
    val meshRelayEnabled: Flow<Boolean> = read(KEY_MESH_RELAY, default = true)
    val gpsOptIn: Flow<Boolean> = read(KEY_GPS_OPT_IN, default = false)
    val internetBridgeEnabled: Flow<Boolean> = read(KEY_INTERNET_BRIDGE, default = false)
    val forcedSurvivalMode: Flow<Boolean> = read(KEY_FORCED_SURVIVAL, default = false)
    val zeroSightAccessibility: Flow<Boolean> = read(KEY_ZERO_SIGHT, default = false)
    val meowProtocolUnlocked: Flow<Boolean> = read(KEY_MEOW_PROTOCOL, default = false)

    val notificationMode: Flow<NotificationMode> = context.settingsDataStore.data.map { prefs ->
        prefs[KEY_NOTIFICATION_MODE]?.let { runCatching { NotificationMode.valueOf(it) }.getOrNull() }
            ?: NotificationMode.FAMILY_AND_OFFICIAL
    }

    suspend fun setShieldEnabled(enabled: Boolean) = write(KEY_SHIELD_ENABLED, enabled)
    suspend fun setMeshRelayEnabled(enabled: Boolean) = write(KEY_MESH_RELAY, enabled)
    suspend fun setGpsOptIn(enabled: Boolean) = write(KEY_GPS_OPT_IN, enabled)
    suspend fun setInternetBridgeEnabled(enabled: Boolean) = write(KEY_INTERNET_BRIDGE, enabled)
    suspend fun setForcedSurvivalMode(enabled: Boolean) = write(KEY_FORCED_SURVIVAL, enabled)
    suspend fun setZeroSightAccessibility(enabled: Boolean) = write(KEY_ZERO_SIGHT, enabled)
    suspend fun setMeowProtocolUnlocked(enabled: Boolean) = write(KEY_MEOW_PROTOCOL, enabled)

    suspend fun setNotificationMode(mode: NotificationMode) {
        context.settingsDataStore.edit { it[KEY_NOTIFICATION_MODE] = mode.name }
    }

    private fun read(key: androidx.datastore.preferences.core.Preferences.Key<Boolean>, default: Boolean): Flow<Boolean> =
        context.settingsDataStore.data.map { it[key] ?: default }

    private suspend fun write(key: androidx.datastore.preferences.core.Preferences.Key<Boolean>, value: Boolean) {
        context.settingsDataStore.edit { it[key] = value }
    }

    companion object {
        private val KEY_SHIELD_ENABLED = booleanPreferencesKey("shield_enabled")
        private val KEY_MESH_RELAY = booleanPreferencesKey("mesh_relay_enabled")
        private val KEY_GPS_OPT_IN = booleanPreferencesKey("gps_opt_in")
        private val KEY_INTERNET_BRIDGE = booleanPreferencesKey("internet_bridge_enabled")
        private val KEY_FORCED_SURVIVAL = booleanPreferencesKey("forced_survival_mode")
        private val KEY_ZERO_SIGHT = booleanPreferencesKey("zero_sight_accessibility")
        private val KEY_MEOW_PROTOCOL = booleanPreferencesKey("meow_protocol_unlocked")
        private val KEY_NOTIFICATION_MODE = stringPreferencesKey("notification_mode")
    }
}
