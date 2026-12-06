package com.meow.straynet.data.repository

import com.meow.straynet.data.db.MessageDao
import com.meow.straynet.data.db.MessageEntity
import kotlinx.coroutines.flow.Flow

class MessageRepository(private val dao: MessageDao) {
    fun observeRecent(): Flow<List<MessageEntity>> = dao.observeRecent()
    fun observeByStatus(statusCode: Int): Flow<List<MessageEntity>> = dao.observeByStatus(statusCode)
    fun observeVerifiedOfficial(): Flow<List<MessageEntity>> = dao.observeVerifiedOfficial()
    fun observeTextMessages(): Flow<List<MessageEntity>> = dao.observeTextMessages()
    fun observeDirectMessages(): Flow<List<MessageEntity>> = dao.observeDirectMessages()
    fun observeBlockedFakeCount(): Flow<Int> = dao.observeBlockedCount()

    suspend fun log(entity: MessageEntity): Long = dao.insert(entity)
    suspend fun attachOfficialText(signer1: Int, msgSeq: Int, text: String) = dao.attachOfficialText(signer1, msgSeq, text)
}
