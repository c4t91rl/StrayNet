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
    ): Long = dao.insert(
        PointOfInterestEntity(
            statusCode = statusCode,
            anchorHash = anchorHash,
            label = label,
            reportedAtEpochMillis = reportedAtEpochMillis,
            reporterSigner1 = reporterSigner1,
        )
    )

    suspend fun resolve(id: Long) = dao.deactivate(id)
}
