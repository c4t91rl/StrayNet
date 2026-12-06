package com.meow.straynet.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One paired family member, with the latest status denormalized for the dashboard tile. */
@Entity(tableName = "family_members")
data class FamilyMemberEntity(
    @PrimaryKey val signer1: Int,
    val displayName: String,
    val pairedAtEpochMillis: Long,
    val lastStatusCode: Int? = null,
    val lastMsgSeq: Int? = null,
    val lastUpdatedEpochMillis: Long? = null,
    val batteryPercent: Int? = null,
    val hopCount: Int? = null,
    val isMoving: Boolean = false,
    val critSos: Boolean = false,
    val deliveredAckEpochMillis: Long? = null,
    val lastAnchorHash: Long? = null,
    val lastDeltaLat: Int? = null,
    val lastDeltaLon: Int? = null,
    /**
     * False when this row was auto-created from a regular status frame that verified against
     * our shared K_rodzina but never went through an explicit QR/PAIR_HELLO handshake (spec
     * 4.3's "known key, unknown device" case). The dashboard shows a warning badge for these.
     */
    val pairedExplicitly: Boolean = true,
    /**
     * This contact's X25519 public key (spec extension, hex-encoded), captured from their QR
     * code at pairing time. Needed to derive a private per-pair message key (see
     * DirectMessageKeyMaterial) for "wyślij prywatnie" — null for contacts paired before this
     * field existed, or auto-added from a bare status frame instead of an explicit QR scan; such
     * contacts can still receive/see broadcast family messages, just not direct ones, until
     * re-paired with a fresh QR code.
     */
    val peerDmPublicKeyHex: String? = null,
)

/** Append-only log of decoded frames: used for the Alerts/Points screen and history. */
@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val signer1: Int,
    val msgSeq: Int,
    val packetMode: Int,
    val statusCode: Int,
    val receivedAtEpochMillis: Long,
    val hopCount: Int,
    val verified: Boolean,
    val isOfficial: Boolean,
    val textContent: String? = null,
    val fromUnknownDevice: Boolean = false,
    /** True for a "wyślij prywatnie" direct message (per-pair X25519 key), false for an ordinary
     * family-wide broadcast text — the Alerts screen's "Wiadomości" list only shows the latter. */
    val isDirect: Boolean = false,
)

/** A reported resource/hazard point (water, power, medical, shelter, road block, danger zone). */
@Entity(tableName = "points_of_interest")
data class PointOfInterestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val statusCode: Int,
    val anchorHash: Long?,
    // Spec 3.2/6.2: a point/hazard report carries the same Location field as a human status,
    // so it can be a real (opt-in) GPS fix instead of just an Anchor_Hash.
    val deltaLat: Int? = null,
    val deltaLon: Int? = null,
    val label: String,
    val reportedAtEpochMillis: Long,
    val reporterSigner1: Int,
    // Same meaning as a family status tile's Hop_Count: how many mesh skips this report has
    // travelled through since it was first reported (0 = reported directly by this device or a
    // device within direct BLE range).
    val hopCount: Int = 0,
    // Spec 3.2's TTL ("pozostaly czas zycia pakietu w minutach"): once past this wall-clock
    // deadline, MeshController's expiry loop flips `active` to false automatically.
    val ttlMinutes: Int = 180,
    val expiresAtEpochMillis: Long = reportedAtEpochMillis + ttlMinutes * 60_000L,
    val active: Boolean = true,
    // The original report's Msg_Seq (not a fresh counter value) — a later "retract" frame from
    // the same reporter reuses this exact Msg_Seq (field-reuse, same pattern as ACK's
    // Target_Msg_Seq) so every other phone can match it back to *this* row and deactivate it,
    // instead of only ever disappearing once its TTL naturally expires.
    val reporterMsgSeq: Int = 0,
)

/** Known Anchor_Hash -> human-readable place name mapping (shelters, hospitals, relay masts). */
@Entity(tableName = "anchors")
data class AnchorEntity(
    @PrimaryKey val hash: Long,
    val displayName: String,
)

/**
 * A short text message *we* sent via the Fragment Carousel (spec 2.2), kept locally so the
 * sender has something to look at besides "did it work?" — delivery is filled in once a
 * Reverse-ACK (spec 5.2) for this exact Msg_Seq comes back from whoever reassembled it.
 */
@Entity(tableName = "sent_text_messages")
data class SentTextMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val msgSeq: Int,
    val textContent: String,
    val sentAtEpochMillis: Long,
    val deliveredAckEpochMillis: Long? = null,
    val ackedBySigner1: Int? = null,
    /** Null = broadcast to the whole family; otherwise the Signer_1 of a "wyślij prywatnie" recipient. */
    val recipientSigner1: Int? = null,
)
