package com.example.straynet.data

import android.content.Context
import android.content.SharedPreferences
import com.example.straynet.crypto.StrayCrypto

class PreferencesManager(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("straynet_prefs", Context.MODE_PRIVATE)

    var deviceUuid: String
        get() {
            var uuid = prefs.getString("device_uuid", null)
            if (uuid == null) {
                uuid = StrayCrypto.generateDeviceUuid()
                prefs.edit().putString("device_uuid", uuid).apply()
            }
            return uuid
        }
        set(value) = prefs.edit().putString("device_uuid", value).apply()

    val mySignerId: Int
        get() = StrayCrypto.deriveSigner1(deviceUuid)

    var userName: String
        get() {
            val defaultName = "Użytkownik #%04X".format(mySignerId)
            return prefs.getString("user_name", defaultName) ?: defaultName
        }
        set(value) = prefs.edit().putString("user_name", value).apply()

    var myFamilyKeyHex: String
        get() {
            var key = prefs.getString("my_family_key_hex", null)
            if (key == null) {
                // Default shared demo key ensures out-of-the-box interoperability between test devices without manual QR pairing
                key = "0123456789abcdef0123456789abcdef"
                prefs.edit().putString("my_family_key_hex", key).apply()
            }
            return key
        }
        set(value) = prefs.edit().putString("my_family_key_hex", value).apply()

    var masterPin: String
        get() = prefs.getString("master_pin", "1234") ?: "1234"
        set(value) = prefs.edit().putString("master_pin", value).apply()

    var meshRelayEnabled: Boolean
        get() = prefs.getBoolean("mesh_relay_enabled", true)
        set(value) = prefs.edit().putBoolean("mesh_relay_enabled", value).apply()

    var optionalGpsEnabled: Boolean
        get() = prefs.getBoolean("optional_gps_enabled", false)
        set(value) = prefs.edit().putBoolean("optional_gps_enabled", value).apply()

    var zeroKnowledgeBridgeEnabled: Boolean
        get() = prefs.getBoolean("zk_bridge_enabled", false)
        set(value) = prefs.edit().putBoolean("zk_bridge_enabled", value).apply()

    var survivalModeActive: Boolean
        get() = prefs.getBoolean("survival_mode_active", false)
        set(value) = prefs.edit().putBoolean("survival_mode_active", value).apply()

    var meowProtocolActive: Boolean
        get() = prefs.getBoolean("meow_protocol_active", false)
        set(value) = prefs.edit().putBoolean("meow_protocol_active", value).apply()

    var ttsEnabled: Boolean
        get() = prefs.getBoolean("tts_enabled", true)
        set(value) = prefs.edit().putBoolean("tts_enabled", value).apply()

    var currentAnchorHash: Long
        get() = prefs.getLong("current_anchor_hash", 0L)
        set(value) = prefs.edit().putLong("current_anchor_hash", value).apply()

    var currentAnchorName: String
        get() = prefs.getString("current_anchor_name", "Zero-GPS: Brak węzła") ?: "Zero-GPS: Brak węzła"
        set(value) = prefs.edit().putString("current_anchor_name", value).apply()
}
