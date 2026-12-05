package com.meow.straynet.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FamilyMemberDao {
    @Query("SELECT * FROM family_members ORDER BY displayName ASC")
    fun observeAll(): Flow<List<FamilyMemberEntity>>

    @Query("SELECT * FROM family_members WHERE signer1 = :signer1 LIMIT 1")
    suspend fun findBySigner1(signer1: Int): FamilyMemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FamilyMemberEntity)

    @Update
    suspend fun update(entity: FamilyMemberEntity)

    @Query("DELETE FROM family_members WHERE signer1 = :signer1")
    suspend fun delete(signer1: Int)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY receivedAtEpochMillis DESC LIMIT 200")
    fun observeRecent(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE statusCode = :statusCode ORDER BY receivedAtEpochMillis DESC")
    fun observeByStatus(statusCode: Int): Flow<List<MessageEntity>>

    // OFFICIAL_CRYPTO (spec 4.5): PacketMode is a wire-level axis independent of Status_Code,
    // so a verified official alert can carry any status (e.g. a crypto-signed SCHRON_OTWARTY).
    // The Alerts screen cares about every cryptographically-verified official broadcast.
    @Query("SELECT * FROM messages WHERE isOfficial = 1 AND verified = 1 ORDER BY receivedAtEpochMillis DESC")
    fun observeVerifiedOfficial(): Flow<List<MessageEntity>>

    @Insert
    suspend fun insert(entity: MessageEntity): Long

    @Query("SELECT COUNT(*) FROM messages WHERE verified = 0")
    fun observeBlockedCount(): Flow<Int>
}

@Dao
interface PointOfInterestDao {
    @Query("SELECT * FROM points_of_interest WHERE active = 1 ORDER BY reportedAtEpochMillis DESC")
    fun observeActive(): Flow<List<PointOfInterestEntity>>

    @Insert
    suspend fun insert(entity: PointOfInterestEntity): Long

    @Query("UPDATE points_of_interest SET active = 0 WHERE id = :id")
    suspend fun deactivate(id: Long)
}

@Dao
interface AnchorDao {
    @Query("SELECT * FROM anchors")
    fun observeAll(): Flow<List<AnchorEntity>>

    @Query("SELECT displayName FROM anchors WHERE hash = :hash LIMIT 1")
    suspend fun nameFor(hash: Long): String?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entities: List<AnchorEntity>)
}
