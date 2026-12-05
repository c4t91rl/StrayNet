package com.meow.straynet.protocol

/** StrayNet frames are always exactly 22 bytes (176 bits). */
const val FRAME_SIZE_BYTES = 22

/** Fixed 2-byte magic header: ASCII 'S','N'. */
const val MAGIC: Int = 0x534E

/** [Packet_Mode] is the 2 most-significant bits of byte 2 ([Flags]). */
enum class PacketMode(val bits: Int) {
    STATUS_ANCHOR(0b00),
    STATUS_GPS(0b01),
    OFFICIAL_CRYPTO(0b10),
    TEXT_FRAGMENT(0b11);

    companion object {
        fun fromBits(bits: Int): PacketMode =
            values().firstOrNull { it.bits == (bits and 0b11) }
                ?: throw IllegalArgumentException("Unknown Packet_Mode bits=$bits")
    }
}

/** The 16 values of the 4-bit [Status_Code] nibble, per spec section 3.4. */
enum class StatusCode(val nibble: Int) {
    BEZPIECZNY(0x0),
    SOS_UWIEZIONY(0x1),
    SOS_RANNY(0x2),
    POTRZEBNA_WODA_JEDZENIE(0x3),
    POTRZEBNE_LEKI(0x4),
    EWAKUACJA_W_TOKU(0x5),
    ZAGINIONY_SZUKAM(0x6),
    ACK_ODEBRANO(0x7),
    PUNKT_WODA(0x8),
    PUNKT_PRAD_LADOWANIE(0x9),
    PUNKT_MEDYCZNY(0xA),
    SCHRON_OTWARTY(0xB),
    DROGA_ZABLOKOWANA(0xC),
    STREFA_NIEBEZPIECZNA(0xD),
    OFFICIAL_ALERT(0xE),
    PAIR_HELLO(0xF);

    /** Statuses raised by a human and relevant to the family dashboard tiles. */
    val isHumanStatus: Boolean get() = nibble in 0x0..0x6
    val isCritical: Boolean get() = this == SOS_UWIEZIONY || this == SOS_RANNY

    companion object {
        fun fromNibble(nibble: Int): StatusCode =
            values().firstOrNull { it.nibble == (nibble and 0xF) }
                ?: throw IllegalArgumentException("Unknown Status_Code nibble=$nibble")
    }
}

/** Quantizes/dequantizes battery percentage into the 4-bit [Battery_Nibble]. */
object BatteryNibble {
    fun fromPercent(percent: Int): Int {
        val clamped = percent.coerceIn(0, 100)
        return ((clamped * 15) + 50) / 100 // round to nearest nibble step of ~6.7%
    }

    fun toPercent(nibble: Int): Int = (nibble.coerceIn(0, 15) * 100) / 15
}

/** Raw [Location] payload interpretation, dependent on [PacketMode]. */
sealed interface LocationField {
    fun toBytes(): ByteArray

    /** Mode 00: hash of the last known offline anchor (shelter beacon / Cell_ID / BSSID). */
    data class AnchorHash(val hash: Long) : LocationField {
        override fun toBytes(): ByteArray =
            ByteArray(4).also { ByteUtils.writeUInt32(it, 0, hash and 0xFFFFFFFFL) }
    }

    /** Mode 01: encrypted delta-coordinates relative to the regional reference point. */
    data class EncryptedCoords(val cipherBytes: ByteArray) : LocationField {
        init { require(cipherBytes.size == 4) }
        override fun toBytes(): ByteArray = cipherBytes
    }

    /** Mode 10: official anchor / incident identifier published by crisis command. */
    data class OfficialAnchorOrIncidentId(val id: Long) : LocationField {
        override fun toBytes(): ByteArray =
            ByteArray(4).also { ByteUtils.writeUInt32(it, 0, id and 0xFFFFFFFFL) }
    }

    companion object {
        fun anchor(bytes: ByteArray) = AnchorHash(ByteUtils.readUInt32(bytes, 0))
        fun encrypted(bytes: ByteArray) = EncryptedCoords(bytes.copyOf(4))
        fun official(bytes: ByteArray) = OfficialAnchorOrIncidentId(ByteUtils.readUInt32(bytes, 0))
    }
}

/**
 * Decoded representation of a status / beacon / ACK frame
 * (Packet_Mode 00, 01 or 10 — spec section 3.2).
 */
data class StatusFrame(
    val packetMode: PacketMode,
    val critSos: Boolean,
    val isMoving: Boolean,
    val hopCount: Int,
    val statusCode: StatusCode,
    val batteryNibble: Int,
    val signer1: Int,
    val msgSeq: Int,
    val ttlMinutes: Int,
    val locationRaw: ByteArray,
    val authTag: ByteArray,
) {
    init {
        require(packetMode != PacketMode.TEXT_FRAGMENT)
        require(hopCount in 0..15)
        require(batteryNibble in 0..15)
        require(signer1 in 0..0xFFFF)
        require(msgSeq in 0..0xFFFF)
        require(ttlMinutes in 0..255)
        require(locationRaw.size == 4)
        require(authTag.size == 8)
    }

    val location: LocationField
        get() = when (packetMode) {
            PacketMode.STATUS_ANCHOR -> LocationField.anchor(locationRaw)
            PacketMode.STATUS_GPS -> LocationField.encrypted(locationRaw)
            PacketMode.OFFICIAL_CRYPTO -> LocationField.official(locationRaw)
            PacketMode.TEXT_FRAGMENT -> error("unreachable")
        }

    // ByteArray properties break data-class value equality (default is reference equality),
    // so equals/hashCode are overridden to compare contents instead.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StatusFrame) return false
        return packetMode == other.packetMode &&
            critSos == other.critSos &&
            isMoving == other.isMoving &&
            hopCount == other.hopCount &&
            statusCode == other.statusCode &&
            batteryNibble == other.batteryNibble &&
            signer1 == other.signer1 &&
            msgSeq == other.msgSeq &&
            ttlMinutes == other.ttlMinutes &&
            locationRaw.contentEquals(other.locationRaw) &&
            authTag.contentEquals(other.authTag)
    }

    override fun hashCode(): Int {
        var result = packetMode.hashCode()
        result = 31 * result + critSos.hashCode()
        result = 31 * result + isMoving.hashCode()
        result = 31 * result + hopCount
        result = 31 * result + statusCode.hashCode()
        result = 31 * result + batteryNibble
        result = 31 * result + signer1
        result = 31 * result + msgSeq
        result = 31 * result + ttlMinutes
        result = 31 * result + locationRaw.contentHashCode()
        result = 31 * result + authTag.contentHashCode()
        return result
    }
}

/**
 * Decoded representation of one chunk of the 22B Fragment Carousel
 * (Packet_Mode 11 — spec section 3.3).
 */
data class FragmentFrame(
    val critSos: Boolean,
    val hopCount: Int,
    val fragIndex: Int,
    val totalFrags: Int,
    val signer1: Int,
    val msgSeq: Int,
    val ttlMinutes: Int,
    val payload: ByteArray,
    /**
     * Extension beyond the literal spec table: bit 4 of Flags is documented as "reserved (=0)"
     * for ordinary text fragments. We repurpose it (staying 0 for all normal text carousels) to
     * flag "this fragment carries a raw OFFICIAL_CRYPTO Ed25519 signature chunk" instead of
     * AES-encrypted text, since the 64-byte signature cannot fit in the 8-byte Auth_Tag field
     * of a single OFFICIAL_CRYPTO status frame (spec section 4.5) and must ride the same
     * connectionless Fragment Carousel transport used for text.
     */
    val isOfficialSignature: Boolean = false,
) {
    init {
        require(hopCount in 0..15)
        require(fragIndex in 0..7)
        require(totalFrags in 1..8)
        require(signer1 in 0..0xFFFF)
        require(msgSeq in 0..0xFFFF)
        require(ttlMinutes in 0..255)
        require(payload.size == 12)
    }

    val isLastFragment: Boolean get() = fragIndex == totalFrags - 1

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FragmentFrame) return false
        return critSos == other.critSos &&
            hopCount == other.hopCount &&
            fragIndex == other.fragIndex &&
            totalFrags == other.totalFrags &&
            signer1 == other.signer1 &&
            msgSeq == other.msgSeq &&
            ttlMinutes == other.ttlMinutes &&
            isOfficialSignature == other.isOfficialSignature &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = critSos.hashCode()
        result = 31 * result + hopCount
        result = 31 * result + fragIndex
        result = 31 * result + totalFrags
        result = 31 * result + signer1
        result = 31 * result + msgSeq
        result = 31 * result + ttlMinutes
        result = 31 * result + isOfficialSignature.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/** Outcome of [FrameCodec.decode]. */
sealed interface DecodeResult {
    data class StatusOk(val frame: StatusFrame) : DecodeResult
    data class FragmentOk(val frame: FragmentFrame) : DecodeResult
    data object InvalidSize : DecodeResult
    data object InvalidMagic : DecodeResult
    data object InvalidCrc : DecodeResult
}
