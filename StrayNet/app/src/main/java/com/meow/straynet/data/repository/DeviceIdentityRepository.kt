package com.meow.straynet.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meow.straynet.crypto.DeviceIdentity
import com.meow.straynet.crypto.FamilyKeyMaterial
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.identityDataStore by preferencesDataStore(name = "straynet_identity")

/**
 * Zero-PKI device + family identity (spec section 4.1). NOTE: for a hackathon demo this keeps
 * K_rodzina in plain Preferences DataStore; a production build should move it into
 * EncryptedSharedPreferences / Android Keystore-wrapped storage instead.
 */
class DeviceIdentityRepository(private val context: Context) {

    val displayName: Flow<String> = context.identityDataStore.data.map { it[KEY_DISPLAY_NAME] ?: "Ja" }
    val configuredPin: Flow<String> = context.identityDataStore.data.map { it[KEY_PIN] ?: DEFAULT_PIN }

    suspend fun setDisplayName(name: String) {
        context.identityDataStore.edit { it[KEY_DISPLAY_NAME] = name }
    }

    suspend fun setPin(pin: String) {
        require(pin.length == 4 && pin.all(Char::isDigit))
        context.identityDataStore.edit { it[KEY_PIN] = pin }
    }

    /** Device_UUID + Signer_1, generated once on first launch. */
    suspend fun ensureDeviceIdentity(): DeviceIdentity {
        val prefs = context.identityDataStore.data.first()
        val existing = prefs[KEY_DEVICE_UUID]
        if (existing != null) return DeviceIdentity.fromUuid(hexToBytes(existing))

        val identity = DeviceIdentity.generate()
        context.identityDataStore.edit { it[KEY_DEVICE_UUID] = bytesToHex(identity.deviceUuid) }
        return identity
    }

    /** K_rodzina + derived K_auth/K_enc. Generated once, or adopted from a scanned QR code. */
    suspend fun ensureFamilyKey(): FamilyKeyMaterial {
        val prefs = context.identityDataStore.data.first()
        val existing = prefs[KEY_FAMILY_KEY]
        if (existing != null) return FamilyKeyMaterial.fromFamilyKey(hexToBytes(existing))

        val material = FamilyKeyMaterial.random()
        context.identityDataStore.edit { it[KEY_FAMILY_KEY] = bytesToHex(material.kFamily) }
        return material
    }

    /** Called after scanning someone else's QR code: adopt their family key as our own. */
    suspend fun adoptFamilyKey(kFamily: ByteArray): FamilyKeyMaterial {
        context.identityDataStore.edit { it[KEY_FAMILY_KEY] = bytesToHex(kFamily) }
        return FamilyKeyMaterial.fromFamilyKey(kFamily)
    }

    private fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    companion object {
        private val KEY_DEVICE_UUID = stringPreferencesKey("device_uuid_hex")
        private val KEY_FAMILY_KEY = stringPreferencesKey("family_key_hex")
        private val KEY_DISPLAY_NAME = stringPreferencesKey("display_name")
        private val KEY_PIN = stringPreferencesKey("configured_pin")
        private const val DEFAULT_PIN = "1234"
    }
}
