package com.meow.straynet.data.repository

import com.meow.straynet.data.db.AnchorDao
import com.meow.straynet.data.db.AnchorEntity
import kotlinx.coroutines.flow.Flow

/** Known Anchor_Hash -> human-readable place name lookups (spec section 6.1). */
class AnchorRepository(private val dao: AnchorDao) {
    fun observeAll(): Flow<List<AnchorEntity>> = dao.observeAll()
    suspend fun nameFor(hash: Long): String? = dao.nameFor(hash)
}
