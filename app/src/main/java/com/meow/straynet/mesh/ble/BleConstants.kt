package com.meow.straynet.mesh.ble

/**
 * The spec's Magic 0x534E (ASCII "SN") is reused directly as the BLE "manufacturer ID" so that
 * the radio's own hardware filter can match foreign devices without waking the main CPU
 * (spec section 2.1). This is not a real Bluetooth SIG-registered company ID — acceptable for a
 * closed demo mesh, but would need a registered ID (or Service Data framing instead) for
 * production / regulatory compliance.
 */
const val STRAYNET_MANUFACTURER_ID = 0x534E
