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

    @Query("UPDATE family_members SET deliveredAckEpochMillis = NULL")
    suspend fun clearAllDeliveryAcks()

    /** Every paired contact we hold a direct-message public key for — the candidate set tried
     * when a received text fragment doesn't decrypt with the shared family key (see
     * MeshController.processFragmentFrame). Small list in practice (one family), cheap to try all. */
    @Query("SELECT * FROM family_members WHERE peerDmPublicKeyHex IS NOT NULL")
    suspend fun findAllWithDmKey(): List<FamilyMemberEntity>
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
    // LIMIT 100: a single spamming device broadcasting many statuses/alerts shouldn't be able to
    // grow this list without bound and bury genuinely new official alerts arbitrarily far down.
    @Query("SELECT * FROM messages WHERE isOfficial = 1 AND verified = 1 ORDER BY receivedAtEpochMillis DESC LIMIT 100")
    fun observeVerifiedOfficial(): Flow<List<MessageEntity>>

    // Spec 2.2/8.1: the Karuzela Fragmentów 22B text carousel's decoded result has no screen of
    // its own anywhere in the app — this backs a simple "Wiadomości" list on the Alerts screen.
    @Query("SELECT * FROM messages WHERE textContent IS NOT NULL AND isDirect = 0 ORDER BY receivedAtEpochMillis DESC LIMIT 100")
    fun observeTextMessages(): Flow<List<MessageEntity>>

    /** "Wyślij prywatnie" direct messages addressed to this device (spec extension, not group text). */
    @Query("SELECT * FROM messages WHERE textContent IS NOT NULL AND isDirect = 1 ORDER BY receivedAtEpochMillis DESC LIMIT 100")
    fun observeDirectMessages(): Flow<List<MessageEntity>>

    @Insert
    suspend fun insert(entity: MessageEntity): Long

    @Query("SELECT COUNT(*) FROM messages WHERE verified = 0")
    fun observeBlockedCount(): Flow<Int>

    /** Attaches free-text decoded via OfficialTextKey's companion Fragment Carousel (spec
     * extension, see OfficialTextKey doc) to the matching verified OFFICIAL_CRYPTO row, by the
     * same (Signer_1, Msg_Seq) the status header and this text carousel both carry. A no-op if
     * the header hasn't been verified/inserted yet — MeshController retries via pendingOfficialTexts. */
    @Query("UPDATE messages SET textContent = :text WHERE signer1 = :signer1 AND msgSeq = :msgSeq AND isOfficial = 1")
    suspend fun attachOfficialText(signer1: Int, msgSeq: Int, text: String)
}

@Dao
interface PointOfInterestDao {
    @Query("SELECT * FROM points_of_interest WHERE active = 1 ORDER BY reportedAtEpochMillis DESC")
    fun observeActive(): Flow<List<PointOfInterestEntity>>

    @Insert
    suspend fun insert(entity: PointOfInterestEntity): Long

    @Query("UPDATE points_of_interest SET active = 0 WHERE id = :id")
    suspend fun deactivate(id: Long)

    /** Only the original reporter may remove their own point/hazard report (otherwise anyone
     * could silently delete someone else's SOS/hazard off every phone in the mesh). */
    @Query("UPDATE points_of_interest SET active = 0 WHERE id = :id AND reporterSigner1 = :requesterSigner1")
    suspend fun deactivateIfOwnedBy(id: Long, requesterSigner1: Int)

    @Query("UPDATE points_of_interest SET active = 0 WHERE active = 1 AND expiresAtEpochMillis <= :nowEpochMillis")
    suspend fun deactivateExpired(nowEpochMillis: Long)

    @Query("SELECT * FROM points_of_interest WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): PointOfInterestEntity?

    /** Matches a retraction frame's (Signer_1, Msg_Seq) back to the original report it is
     * cancelling (spec extension — see PointOfInterestEntity.reporterMsgSeq doc). */
    @Query("UPDATE points_of_interest SET active = 0 WHERE reporterSigner1 = :reporterSigner1 AND reporterMsgSeq = :reporterMsgSeq")
    suspend fun deactivateByReport(reporterSigner1: Int, reporterMsgSeq: Int)
}

@Dao
interface SentTextMessageDao {
    @Query("SELECT * FROM sent_text_messages ORDER BY sentAtEpochMillis DESC LIMIT 50")
    fun observeRecent(): Flow<List<SentTextMessageEntity>>

    @Insert
    suspend fun insert(entity: SentTextMessageEntity): Long

    @Query(
        "UPDATE sent_text_messages SET deliveredAckEpochMillis = :ackEpochMillis, ackedBySigner1 = :ackedBySigner1 " +
            "WHERE msgSeq = :msgSeq AND deliveredAckEpochMillis IS NULL"
    )
    suspend fun markDelivered(msgSeq: Int, ackedBySigner1: Int, ackEpochMillis: Long)

    /** Used by the resend-until-acked loop to decide whether to keep re-broadcasting a text
     * carousel or stop because someone already confirmed receipt. */
    @Query("SELECT COUNT(*) FROM sent_text_messages WHERE msgSeq = :msgSeq AND deliveredAckEpochMillis IS NOT NULL")
    suspend fun countDelivered(msgSeq: Int): Int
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
