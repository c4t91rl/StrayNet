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

    val meshController: MeshController by lazy {
        MeshController(
            context = this,
            scope = applicationScope,
            deviceIdentityRepository = deviceIdentityRepository,
            familyRepository = familyRepository,
            messageRepository = messageRepository,
            pointsRepository = pointsRepository,
            settingsRepository = settingsRepository,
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
     * Shared pairing-adoption logic (spec section 4.2), used both by the in-app QR scanner
     * (PairingScreen) and by the straynet://pair deep link (MainActivity), so a contact can be
     * added either by scanning or by tapping a shared pairing link.
     */
    suspend fun handlePairingPayload(payload: com.meow.straynet.mesh.QrPairingUri.PairingPayload) {
        val kFamily = com.meow.straynet.mesh.QrPairingUri.kFamilyBytes(payload)
        val theirSigner1 = com.meow.straynet.mesh.QrPairingUri.signer1(payload)

        deviceIdentityRepository.adoptFamilyKey(kFamily)
        meshController.refreshIdentity()
        familyRepository.addPairedMember(
            signer1 = theirSigner1,
            displayName = payload.displayName.ifBlank { "Nowy kontakt" },
            pairedAtEpochMillis = System.currentTimeMillis(),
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
