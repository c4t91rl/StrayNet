package com.meow.straynet.crypto

/**
 * Well-known, intentionally public "obywatelski" (citizen) broadcast key (spec section 3.1
 * groups Packet_Mode 00/01 as "Status rodzinny/obywatelski" — family check-ins *and* citizen
 * hazard reports share the same wire format). Point/hazard reports (Status_Code 0x8..0xD —
 * water/power/medical points, open shelters, blocked roads, danger zones) are authenticated and
 * (optionally) GPS-encrypted with this single hardcoded key instead of the private, per-pairing
 * K_rodzina, so ANY two StrayNet installs can see each other's reported shelters/hazards on
 * sight — exactly like a crowd-sourced public hazard map — without first scanning each other's
 * pairing QR code. Personal family status (0x0..0x7, "BEZPIECZNY"/"SOS"/...) keeps using the
 * real, pairing-derived K_rodzina so those check-ins stay family-only, as intended.
 *
 * This key is deliberately NOT a secret — it ships identically in every install, the same way a
 * paper map's symbols are public. It only prevents a point report from being garbled noise to a
 * stranger's receiver; it does not (and is not meant to) prevent anyone from *sending* a fake
 * point report, exactly like anyone can scrawl a fake sign on a real noticeboard.
 */
object PublicCitizenKey {
    val MATERIAL: FamilyKeyMaterial = FamilyKeyMaterial.fromFamilyKey(
        hex("b4dbafb69b7c946570f404e7c9a5eb40")
    )

    private fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { i -> ((Character.digit(s[i * 2], 16) shl 4) + Character.digit(s[i * 2 + 1], 16)).toByte() }
}
