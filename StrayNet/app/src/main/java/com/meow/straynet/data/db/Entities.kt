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
)

/** A reported resource/hazard point (water, power, medical, shelter, road block, danger zone). */
@Entity(tableName = "points_of_interest")
data class PointOfInterestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val statusCode: Int,
    val anchorHash: Long?,
    val label: String,
    val reportedAtEpochMillis: Long,
    val reporterSigner1: Int,
    val active: Boolean = true,
)

/** Known Anchor_Hash -> human-readable place name mapping (shelters, hospitals, relay masts). */
@Entity(tableName = "anchors")
data class AnchorEntity(
    @PrimaryKey val hash: Long,
    val displayName: String,
)
