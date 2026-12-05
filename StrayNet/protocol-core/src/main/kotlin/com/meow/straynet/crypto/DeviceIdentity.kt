package com.meow.straynet.crypto

import com.meow.straynet.protocol.ByteUtils
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Zero-PKI device identity (spec section 4.1): a random 128-bit Device_UUID and the
 * 2-byte Signer_1 derived from it, used to tag every frame this device originates.
 */
data class DeviceIdentity(val deviceUuid: ByteArray, val signer1: Int) {

    companion object {
        fun generate(): DeviceIdentity {
            val uuid = ByteArray(16)
            SecureRandom().nextBytes(uuid)
            return fromUuid(uuid)
        }

        fun fromUuid(deviceUuid: ByteArray): DeviceIdentity {
            require(deviceUuid.size == 16)
            val digest = MessageDigest.getInstance("SHA-256").digest(deviceUuid)
            val signer1 = ByteUtils.readUInt16(digest, 0)
            return DeviceIdentity(deviceUuid, signer1)
        }
    }
}
