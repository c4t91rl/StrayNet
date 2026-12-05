package com.meow.straynet.data.repository

import com.meow.straynet.data.db.FamilyMemberDao
import com.meow.straynet.data.db.FamilyMemberEntity
import kotlinx.coroutines.flow.Flow

class FamilyRepository(private val dao: FamilyMemberDao) {
    fun observeAll(): Flow<List<FamilyMemberEntity>> = dao.observeAll()

    suspend fun findBySigner1(signer1: Int): FamilyMemberEntity? = dao.findBySigner1(signer1)

    /** Called right after a successful QR scan (spec 4.2): add the tile immediately. */
    suspend fun addPairedMember(signer1: Int, displayName: String, pairedAtEpochMillis: Long) {
        dao.upsert(
            FamilyMemberEntity(
                signer1 = signer1,
                displayName = displayName,
                pairedAtEpochMillis = pairedAtEpochMillis,
            )
        )
    }

    suspend fun applyStatusUpdate(
        signer1: Int,
        displayNameIfNew: String,
        statusCode: Int,
        msgSeq: Int,
        updatedAtEpochMillis: Long,
        batteryPercent: Int,
        hopCount: Int,
        isMoving: Boolean,
        critSos: Boolean,
        anchorHash: Long?,
        deltaLat: Int?,
        deltaLon: Int?,
    ) {
        val existing = dao.findBySigner1(signer1)
        val merged = (existing ?: FamilyMemberEntity(
            signer1 = signer1,
            displayName = displayNameIfNew,
            pairedAtEpochMillis = updatedAtEpochMillis,
            // Spec 4.3: this contact was never explicitly paired (no QR scan / PAIR_HELLO) —
            // its status frame simply verified against our shared K_rodzina. Flag it so the
            // dashboard can warn "zweryfikowano klucz, ale nadano z nowego/nieznanego urządzenia".
            pairedExplicitly = false,
        )).copy(
            lastStatusCode = statusCode,
            lastMsgSeq = msgSeq,
            lastUpdatedEpochMillis = updatedAtEpochMillis,
            batteryPercent = batteryPercent,
            hopCount = hopCount,
            isMoving = isMoving,
            critSos = critSos,
            lastAnchorHash = anchorHash ?: existing?.lastAnchorHash,
            lastDeltaLat = deltaLat ?: existing?.lastDeltaLat,
            lastDeltaLon = deltaLon ?: existing?.lastDeltaLon,
        )
        dao.upsert(merged)
    }

    /**
     * A PAIR_HELLO beacon is the explicit handshake proving a device holds K_rodzina on
     * purpose (spec 4.2/4.3). If we'd already auto-added this signer1 from a bare status frame
     * (pairedExplicitly=false), upgrade it instead of discarding the accumulated status.
     */
    suspend fun confirmExplicitPairing(signer1: Int, displayNameIfNew: String, pairedAtEpochMillis: Long) {
        val existing = dao.findBySigner1(signer1)
        if (existing == null) {
            addPairedMember(signer1, displayNameIfNew, pairedAtEpochMillis)
        } else if (!existing.pairedExplicitly) {
            dao.upsert(existing.copy(pairedExplicitly = true))
        }
    }

    suspend fun markDelivered(signer1: Int, targetMsgSeq: Int, ackEpochMillis: Long) {
        val existing = dao.findBySigner1(signer1) ?: return
        if (existing.lastMsgSeq == targetMsgSeq) {
            dao.upsert(existing.copy(deliveredAckEpochMillis = ackEpochMillis))
        }
    }

    suspend fun remove(signer1: Int) = dao.delete(signer1)
}
