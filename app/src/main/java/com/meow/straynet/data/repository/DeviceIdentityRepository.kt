package com.meow.straynet.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meow.straynet.crypto.DeviceIdentity
import com.meow.straynet.crypto.FamilyKeyMaterial
import com.meow.straynet.crypto.X25519Util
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

    // "Ja" ("Me") used to be the fallback here, which meant anyone who never bothered to set a
    // real name would show up as the literal word "Ja" in every other family member's contact
    // list after they scan this device's QR code — the opposite of identification. This fallback
    // is deliberately obvious-looking instead, so an unset name is impossible to mistake for a
    // real one.
    val displayName: Flow<String> = context.identityDataStore.data.map { it[KEY_DISPLAY_NAME] ?: "" }
    val hasCustomDisplayName: Flow<Boolean> = context.identityDataStore.data.map { !it[KEY_DISPLAY_NAME].isNullOrBlank() }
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

    /**
     * True if a family key is already configured AND [newKFamily] is a *different* key: scanning
     * a second, unrelated QR code silently replaces K_rodzina and permanently cuts off every
     * previously-paired family member (they'd need to re-pair too) — this lets the UI warn before
     * that happens instead of leaving the user wondering why "communication stopped working".
     */
    suspend fun wouldReplaceExistingFamilyKey(newKFamily: ByteArray): Boolean {
        val prefs = context.identityDataStore.data.first()
        val existing = prefs[KEY_FAMILY_KEY] ?: return false
        return existing != bytesToHex(newKFamily)
    }

    /** Short, human-comparable fingerprint of the current family key (spec doesn't require this,
     * but there is otherwise no way for two people to confirm "are we actually in the same
     * family group" without comparing raw secret hex). Never exposes the actual key material. */
    suspend fun familyKeyFingerprint(): String {
        val material = ensureFamilyKey()
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(material.kFamily)
        return digest.take(3).joinToString("") { "%02X".format(it) }
    }

    /**
     * X25519 keypair used only for the per-contact "wyślij prywatnie" direct-message feature
     * (spec extension): independent of K_rodzina, generated once, and shared via QR (spec 4.2's
     * pairing code gains a `dm=` field) so exactly two devices — not the whole family — can
     * derive a private message key between them.
     */
    suspend fun ensureDmKeyPair(): X25519Util.KeyPair {
        val prefs = context.identityDataStore.data.first()
        val existingPriv = prefs[KEY_DM_PRIVATE]
        val existingPub = prefs[KEY_DM_PUBLIC]
        if (existingPriv != null && existingPub != null) {
            return X25519Util.KeyPair(publicKey = hexToBytes(existingPub), privateKey = hexToBytes(existingPriv))
        }
        val keyPair = X25519Util.generateKeyPair()
        context.identityDataStore.edit {
            it[KEY_DM_PRIVATE] = bytesToHex(keyPair.privateKey)
            it[KEY_DM_PUBLIC] = bytesToHex(keyPair.publicKey)
        }
        return keyPair
    }

    private fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    companion object {
        private val KEY_DEVICE_UUID = stringPreferencesKey("device_uuid_hex")
        private val KEY_FAMILY_KEY = stringPreferencesKey("family_key_hex")
        private val KEY_DISPLAY_NAME = stringPreferencesKey("display_name")
        private val KEY_PIN = stringPreferencesKey("configured_pin")
        private val KEY_DM_PRIVATE = stringPreferencesKey("dm_private_key_hex")
        private val KEY_DM_PUBLIC = stringPreferencesKey("dm_public_key_hex")
        private const val DEFAULT_PIN = "1234"
    }
}
