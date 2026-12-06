package com.meow.straynet

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.meow.straynet.data.db.AppDatabase
import com.meow.straynet.data.repository.AnchorRepository
import com.meow.straynet.data.repository.DeviceIdentityRepository
import com.meow.straynet.data.repository.FamilyRepository
import com.meow.straynet.data.repository.MessageRepository
import com.meow.straynet.data.repository.PointsRepository
import com.meow.straynet.data.repository.SentTextMessageRepository
import com.meow.straynet.data.repository.SettingsRepository
import com.meow.straynet.accessibility.ZeroSightAccessibility
import com.meow.straynet.mesh.MeshController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers

/**
 * Root composition point for the whole app: Room database, DataStore-backed settings,
 * device identity, and the mesh controller that ties protocol-core to Android's BLE APIs.
 * Deliberately simple manual DI (no Hilt/Dagger) to keep the skeleton easy to read.
 */
class StrayNetApplication : Application() {

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase by lazy { AppDatabase.build(this) }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val deviceIdentityRepository: DeviceIdentityRepository by lazy { DeviceIdentityRepository(this) }
    val familyRepository: FamilyRepository by lazy { FamilyRepository(database.familyMemberDao()) }
    val messageRepository: MessageRepository by lazy { MessageRepository(database.messageDao()) }
    val pointsRepository: PointsRepository by lazy { PointsRepository(database.pointOfInterestDao()) }
    val anchorRepository: AnchorRepository by lazy { AnchorRepository(database.anchorDao()) }
    val sentTextMessageRepository: SentTextMessageRepository by lazy { SentTextMessageRepository(database.sentTextMessageDao()) }

    val meshController: MeshController by lazy {
        MeshController(
            context = this,
            scope = applicationScope,
            deviceIdentityRepository = deviceIdentityRepository,
            familyRepository = familyRepository,
            messageRepository = messageRepository,
            pointsRepository = pointsRepository,
            settingsRepository = settingsRepository,
            sentTextMessageRepository = sentTextMessageRepository,
        )
    }

    val zeroSightAccessibility: ZeroSightAccessibility by lazy {
        ZeroSightAccessibility(
            context = this,
            scope = applicationScope,
            settingsRepository = settingsRepository,
            messageRepository = messageRepository,
            familyRepository = familyRepository,
            meshController = meshController,
        )
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        zeroSightAccessibility.start()
    }

    /**
     * True if scanning/adopting [payload] would silently replace this device's current family
     * key with a *different* one — e.g. scanning a stranger's or a second family's code — which
     * would permanently cut off every previously-paired family member (they'd all need to
     * re-pair too) with zero warning. The caller (PairingViewModel) should confirm with the user
     * before calling [handlePairingPayload] when this returns true.
     */
    suspend fun wouldReplaceFamilyKey(payload: com.meow.straynet.mesh.QrPairingUri.PairingPayload): Boolean {
        val kFamily = com.meow.straynet.mesh.QrPairingUri.kFamilyBytes(payload)
        return deviceIdentityRepository.wouldReplaceExistingFamilyKey(kFamily)
    }

    /**
     * Shared pairing-adoption logic (spec section 4.2), used both by the in-app QR scanner
     * (PairingScreen) and by the straynet://pair deep link (MainActivity), so a contact can be
     * added either by scanning or by tapping a shared pairing link.
     */
    suspend fun handlePairingPayload(payload: com.meow.straynet.mesh.QrPairingUri.PairingPayload) {
        val kFamily = com.meow.straynet.mesh.QrPairingUri.kFamilyBytes(payload)
        val theirSigner1 = com.meow.straynet.mesh.QrPairingUri.signer1(payload)
        // Spec extension ("wyślij prywatnie"): captures the other device's X25519 public key, if
        // their QR code carries one, so a private per-pair message key can be derived later
        // (see DirectMessageKeyMaterial) — null for pre-DM-feature QR codes, meaning this contact
        // can only receive/send family-wide broadcast texts until re-paired with a fresh code.
        val theirDmPublicKey = com.meow.straynet.mesh.QrPairingUri.dmPublicKeyBytes(payload)
        val theirDmPublicKeyHex = theirDmPublicKey?.joinToString("") { "%02x".format(it) }

        deviceIdentityRepository.adoptFamilyKey(kFamily)
        meshController.refreshIdentity()
        familyRepository.addPairedMember(
            signer1 = theirSigner1,
            displayName = payload.displayName.ifBlank { "Nowy kontakt" },
            pairedAtEpochMillis = System.currentTimeMillis(),
            peerDmPublicKeyHex = theirDmPublicKeyHex,
        )
        meshController.sendPairHello()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)

        manager.createNotificationChannel(
            NotificationChannel(
                SHIELD_CHANNEL_ID,
                "Tarcza StrayNet",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Stały status mesh (węzły, przekazane/zablokowane pakiety)." }
        )

        manager.createNotificationChannel(
            NotificationChannel(
                CRITICAL_CHANNEL_ID,
                "Alerty krytyczne",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "SOS rodziny i oficjalne alerty sztabu kryzysowego." }
        )
    }

    companion object {
        const val SHIELD_CHANNEL_ID = "straynet_shield"
        const val CRITICAL_CHANNEL_ID = "straynet_critical"
    }
}
