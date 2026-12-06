package com.meow.straynet.data.repository

import com.meow.straynet.data.db.SentTextMessageDao
import com.meow.straynet.data.db.SentTextMessageEntity
import kotlinx.coroutines.flow.Flow

class SentTextMessageRepository(private val dao: SentTextMessageDao) {
    fun observeRecent(): Flow<List<SentTextMessageEntity>> = dao.observeRecent()

    suspend fun recordSent(
        msgSeq: Int,
        textContent: String,
        sentAtEpochMillis: Long,
        recipientSigner1: Int? = null,
    ): Long = dao.insert(
        SentTextMessageEntity(
            msgSeq = msgSeq,
            textContent = textContent,
            sentAtEpochMillis = sentAtEpochMillis,
            recipientSigner1 = recipientSigner1,
        )
    )

    /** No-op if [msgSeq] doesn't match anything we sent (e.g. the ACK was for a status, not a text). */
    suspend fun markDeliveredIfOurs(msgSeq: Int, ackedBySigner1: Int, ackEpochMillis: Long) =
        dao.markDelivered(msgSeq, ackedBySigner1, ackEpochMillis)

    /** Used by MeshController's resend-until-acked loop (spec 2.2's carousel has no transport-level
     * acknowledgement of its own — this is purely the app-level Reverse-ACK from spec 5.2). */
    suspend fun isDelivered(msgSeq: Int): Boolean = dao.countDelivered(msgSeq) > 0
}
