package com.meow.straynet.crypto

/**
 * Well-known key used only to carry an OFFICIAL_CRYPTO alert's optional free-text body (spec
 * 4.5's status header + its detached Ed25519 signature have zero spare bytes for human-readable
 * text — only a 4-bit Status_Code and a 4-byte anchor/incident ID). The *authenticity* of an
 * official alert is still entirely the Ed25519 signature over the status header
 * (see TrustedOfficialKeys) — this key only makes the accompanying free-text carousel readable
 * by every install, exactly like [PublicCitizenKey] does for point/hazard reports. It is not a
 * secret and is not itself a security boundary: an attacker who can forge the Ed25519 signature
 * could trivially also forge matching text, so this key only needs to stop the text from being
 * garbled noise to someone who never agreed on a shared secret — not stop forgery (that's the
 * signature's job).
 */
object OfficialTextKey {
    val MATERIAL: FamilyKeyMaterial = FamilyKeyMaterial.fromFamilyKey(
        hex("99d17ce0e1e0deb6622441dd7f788911")
    )

    private fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { i -> ((Character.digit(s[i * 2], 16) shl 4) + Character.digit(s[i * 2 + 1], 16)).toByte() }
}
