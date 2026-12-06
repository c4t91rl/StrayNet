package com.meow.straynet.data.repository

import com.meow.straynet.data.db.PointOfInterestDao
import com.meow.straynet.data.db.PointOfInterestEntity
import kotlinx.coroutines.flow.Flow

class PointsRepository(private val dao: PointOfInterestDao) {
    fun observeActive(): Flow<List<PointOfInterestEntity>> = dao.observeActive()

    suspend fun reportPoint(
        statusCode: Int,
        anchorHash: Long?,
        label: String,
        reporterSigner1: Int,
        reportedAtEpochMillis: Long,
        deltaLat: Int? = null,
        deltaLon: Int? = null,
        ttlMinutes: Int = 180,
        hopCount: Int = 0,
        reporterMsgSeq: Int = 0,
    ): Long = dao.insert(
        PointOfInterestEntity(
            statusCode = statusCode,
            anchorHash = anchorHash,
            deltaLat = deltaLat,
            deltaLon = deltaLon,
            label = label,
            reportedAtEpochMillis = reportedAtEpochMillis,
            reporterSigner1 = reporterSigner1,
            ttlMinutes = ttlMinutes,
            expiresAtEpochMillis = reportedAtEpochMillis + ttlMinutes * 60_000L,
            hopCount = hopCount,
            reporterMsgSeq = reporterMsgSeq,
        )
    )

    suspend fun findById(id: Long) = dao.findById(id)

    /** Manual "resolve/remove" action (e.g. the Alerts screen's delete button). Only the
     * original reporter can remove their own report — a no-op (nothing deactivated) if
     * [requesterSigner1] doesn't match who actually reported point [id]. */
    suspend fun resolve(id: Long, requesterSigner1: Int) = dao.deactivateIfOwnedBy(id, requesterSigner1)

    /** Applied when a retraction frame (critSos-as-retract-flag, see MeshController) arrives
     * from the mesh, matching it back to the original report by (Signer_1, Msg_Seq) so the
     * point disappears on every phone, not just the reporter's own. */
    suspend fun retractByReport(reporterSigner1: Int, reporterMsgSeq: Int) =
        dao.deactivateByReport(reporterSigner1, reporterMsgSeq)

    /** Called periodically by MeshController so stale points drop off the list on their own. */
    suspend fun purgeExpired(nowEpochMillis: Long) = dao.deactivateExpired(nowEpochMillis)
}
