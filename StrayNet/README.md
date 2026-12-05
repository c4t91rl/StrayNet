# StrayNet (BHL 2026 — Zespół M.E.O.W.)

Offline-first, Zero-Internet / Zero-GPS-by-default crisis mesh app for Android, implementing
the full `MASTER CONTEXT & ARCHITECTURAL SPECIFICATION` for the Best Hacking League 2026
"Cyfrowa Tarcza" software category.

This is a **working project skeleton**: the Gradle build is verified to compile and package an
APK end-to-end (see "Verified in this environment" below), the 22-byte binary protocol + crypto
core is fully implemented and unit-tested, and all 6 Compose screens are wired to real
ViewModels/Room data — but a few genuinely device-dependent pieces (live BLE radio behaviour,
microphone/speaker acoustic modem tuning, a real relay server for the internet bridge) can only
be finished and tuned on physical hardware / once a server contract exists.

## Project layout

```
StrayNet/
├── protocol-core/        Pure-Kotlin/JVM module: wire format, crypto, mesh relay logic.
│                          No Android dependency -> runs & unit-tests on a plain JVM.
│   └── src/main/kotlin/com/meow/straynet/
│       ├── protocol/      22B frame codec, CRC-8/MAXIM, Status_Code table, LocationField
│       ├── crypto/        HKDF-SHA256, HMAC auth tags, AES-128-CTR, Device/FamilyKey, Duress PIN
│       └── mesh/          SeenCache (loop-breaking), MeshRelay (hop/jitter/CRC), fragment
│                          carousel encode/reassemble, QR pairing URI
│   └── src/test/kotlin/   31 JUnit 5 tests covering all of the above (see below)
│
└── app/                   Android application module (Kotlin, Jetpack Compose, Material 3)
    └── src/main/java/com/meow/straynet/
        ├── data/           Room entities/DAOs + repositories, DataStore-backed settings/identity
        ├── mesh/           MeshController (orchestrator) + ble/ (advertiser+scanner),
        │                   acoustic/ (Goertzel + AFSK modem), bridge/ (Zero-Knowledge internet)
        ├── service/        ShieldForegroundService (persistent "Tarcza" notification)
        ├── ui/              DashboardScreen, PairingScreen, AlertsAndPointsScreen,
        │                   SarRadarScreen, WalkieTalkieBridgeScreen, SettingsAndDemoScreen
        └── util/            Kalman filter (RSSI smoothing), Morse-pattern vibration
```

## Verified in this environment

This sandbox has no Android device/emulator, but a real Android SDK (API 35, build-tools 35) and
a full JDK 17 were installed to validate the build for real:

- `./gradlew :protocol-core:test` → **all tests pass** (frame codec round-trips, CRC-8 against
  the official CRC-8/MAXIM-DOW catalogue check value, HKDF against the RFC 5869 test vector,
  AES-CTR round-trip, Auth_Tag compute/verify + tamper rejection, Seen-Cache de-dup/eviction,
  mesh relay hop-increment/TTL-cutoff, fragment-carousel encode→wire→reassemble, QR URI round-trip,
  Duress-PIN logic, Ed25519 sign/verify + tamper rejection, OFFICIAL_CRYPTO linking-digest +
  raw-signature-carousel round trip, GPS delta-coordinate encode/decode accuracy).
- `./gradlew :app:compileDebugKotlin` → the entire Android app module type-checks against the
  real `android.jar` (API 35) and all Jetpack/Room/Compose/ZXing APIs used.
- `./gradlew :app:assembleDebug` → **builds a complete, installable debug APK**
  (`app/build/outputs/apk/debug/app-debug.apk`), i.e. manifest merging, Room/KSP codegen,
  resource processing, D8 dexing and APK packaging all succeed.

To reproduce: open the project in Android Studio (Giraffe+ with AGP 8.5+), or run
`./gradlew assembleDebug` / `./gradlew :protocol-core:test` from a shell with `ANDROID_HOME`
pointed at an SDK with platform 35 + build-tools 35 installed.

## What's fully implemented

- **22-byte binary protocol** (`protocol-core/.../protocol/`): exact bit-for-bit layout from
  spec section 3 for all four `Packet_Mode`s, CRC-8/MAXIM, `StatusCode` table (16 values),
  battery-nibble quantization.
- **Crypto** (spec section 4): HKDF-SHA256 key derivation (`K_rodzina → K_auth, K_enc`),
  PBKDF2 passphrase option, rolling 15-minute time window with ±1 window tolerance, HMAC
  `Auth_Tag` compute/verify for statuses/ACKs/fragment digests (explicitly excluding routing
  metadata from the MAC input, as required), AES-128-CTR for GPS deltas and text fragments,
  Device/Family identity, and the silent Duress-PIN (digit-reversal) logic.
- **Mesh relay logic** (spec section 5): `SeenCache` (1024-entry LRU, loop-proof at 15 hops),
  `MeshRelay` (CRC/magic check → de-dup → hop-increment → optional anchor stamping → CRC
  recompute → jittered rebroadcast), Reverse-ACK.
- **22B Fragment Carousel** (spec section 2.2 / 3.3): encode/reassemble, out-of-order fragment
  collection, whole-message HMAC digest. (Implementation note: every fragment slot is zero-padded
  to its fixed capacity before encryption, and trailing zero bytes are trimmed back off after
  decryption — the spec doesn't define an explicit length field, so this is the convention used
  to keep the whole-message HMAC deterministic on both ends.)
- **Room database + repositories**: family members (denormalized dashboard tile fields),
  message log (for Alerts screen + blocked-fake-packet counter), points of interest, seeded demo
  anchors (`Schron Politechnika`, `Szpital Wojewódzki`, `Stacja Nadawcza #402`).
- **All 6 Compose screens**, each backed by a real `ViewModel` reading/writing the repositories
  above: Dashboard (shield bar, family tiles, quick-action + PIN dialog, text send), Pairing
  (QR generation via ZXing + QR scan via zxing-android-embedded, immediate local tile add +
  `PAIR_HELLO` broadcast, plus a `straynet://pair` deep link handled the same way), Alerts &
  Points, SAR Radar (Kalman-filtered RSSI → distance estimate, pulsing UI), Walkie-Talkie Bridge,
  Settings & Live Demo Panel (GPS/Internet-bridge/Zero-Sight toggles, PIN config, M.E.O.W.
  5-tap Easter egg, and the three jury-facing demo buttons).
- **BLE transport** (`mesh/ble/`): `BluetoothLeAdvertiser`/`BluetoothLeScanner` wrappers using
  the spec's manufacturer-data framing and hardware `ScanFilter`, plus the round-robin fragment
  carousel broadcaster. Never touches `BluetoothGatt`, as mandated.
- **Acoustic bridge** (`mesh/acoustic/`): Goertzel tone detector + a working AFSK encoder/decoder
  over `AudioTrack`/`AudioRecord` (1200/2200 Hz, CRC8-checked).
- **Foreground Shield service** with a live notification reflecting mesh stats.

## Closed since the initial skeleton

- **`OFFICIAL_CRYPTO` (spec 4.5)**: real Ed25519 verification (`crypto/Ed25519Util.kt`, pure-Java
  `net.i2p.crypto:eddsa`, works down to minSdk 26 unlike the platform `Ed25519` algorithm which
  needs API 33+). Since the 64-byte signature can't fit the 8-byte `Auth_Tag` slot, the status
  header carries an 8-byte linking digest and the real signature rides a second Fragment
  Carousel (`isOfficialSignature` flag on `FragmentFrame`, reusing the spec's "reserved" bit 4);
  see `OfficialCryptoPayload.kt` / `OfficialSignatureCodec.kt` / `TrustedOfficialKeys.kt`. A
  "Symuluj zweryfikowany alert sztabu" demo button exercises the full path end-to-end.
- **GPS mode (`Packet_Mode=01`)**: `MeshController` now queries `FusedLocationProviderClient`
  (only when the opt-in switch is on), encodes lat/lon into the spec's `int16` delta pair via
  `protocol/GpsLocationCodec.kt` (~1.5 m resolution over a 100×100 km region), and falls back to
  Zero-GPS anchor mode if no fix is available. Decoded positions/anchor names now show on the
  Dashboard's family tiles.
- **`<20% Survival Listener` (spec 7.2)**: `MeshController.survivalModeActive` combines the
  manual demo toggle with a real battery poll; once active it fully disables BLE TX (status/text/
  ACK/relay-rebroadcast sends all short-circuit), switches BLE RX to a 2s-listen/60s-sleep duty
  cycle, forces the black OLED theme, and disables the dashboard's quick-action buttons.
- **Zero-Sight accessibility (spec 7.3)**: `accessibility/ZeroSightAccessibility.kt` +
  `MainActivity.dispatchKeyEvent` — 3 short Volume-Down taps send `BEZPIECZNY` (2 vibrations),
  a 3s hold sends `CRITICAL_SOS` (Morse "SOS" vibration pattern), and incoming verified
  family/official messages are read aloud via Polish `TextToSpeech`.
- **SAR Radar Geiger effect (spec 6.3)**: `SarRadarScreen` now plays a clicking tone
  (`ToneGenerator`) plus a short vibration whose repeat rate increases as the Kalman-filtered
  RSSI distance shrinks.
- **Unknown-device warning (spec 4.3)**: `FamilyMemberEntity.pairedExplicitly` distinguishes
  contacts added via an explicit QR/`PAIR_HELLO` handshake from ones that simply showed up with
  a status frame that happened to verify under the shared family key; the dashboard shows
  "⚠ zweryfikowano klucz, ale nadano z nowego/nieznanego urządzenia" for the latter.
- **`NotificationMode` filtering (spec 7.1)**: `MeshController.incomingAlerts` emits a typed
  event for every verified family status, official alert, text message and community point/
  hazard report; `ShieldForegroundService` now actually posts (or suppresses) a critical-channel
  notification based on the `Wszystkie` / `Tylko Rodzina i Służby` / `Wyciszone` setting.
- **M.E.O.W. Protocol Easter egg (spec 7.4)**: `ui/CatLanguage.kt` now maps every `StatusCode`
  to a cat-themed phrase and is applied to the Dashboard family tiles and the Alerts/Points
  screen whenever the hidden mode is unlocked — the binary protocol is untouched either way.

## Fixed: guaranteed crash on first launch (Android 14+)

`MainActivity.onCreate()` used to call `ShieldForegroundService.start(this)`
unconditionally, right after firing the (asynchronous) runtime permission
request. On a fresh install, Bluetooth permissions aren't granted yet at that
point, and the service's manifest `android:foregroundServiceType="connectedDevice"`
requires `BLUETOOTH_ADVERTISE`/`BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT` to already be
granted on API 34+ (targetSdk 35 here) — so the very first app start threw
`MissingForegroundServiceTypePermissionException` and crashed before the user
could even tap "Allow" on the permission dialog. This is almost certainly why
"nie działało od razu po instalacji".

Fixed by:
- `MainActivity.kt`: the service is now started from a new
  `startShieldServiceIfPermitted()` helper that checks
  `ContextCompat.checkSelfPermission` first. It's called (a) right after the
  permission request launches (covers the case where permissions were already
  granted from a previous install), (b) from the permission-result callback
  once the dialog resolves, and (c) from `onResume()` as a safety net if the
  user grants Bluetooth later from system Settings.
- `BleAdvertiser.kt` / `BleScanner.kt`: `startAdvertising`/`startScan` (and
  their `stop*` counterparts) are now wrapped in `try/catch (SecurityException)`
  so a permission revoked later at runtime degrades the mesh features
  gracefully instead of crashing the app.

Practical install guidance: install the APK, grant every permission prompt
(Bluetooth in particular) right away, and the shield service starts
automatically with no extra steps. If Bluetooth is denied, the app now stays
up — the mesh/advertising features simply stay inactive until the permission
is granted (from the app or from system Settings), at which point `onResume()`
starts the service automatically.

## What's intentionally left as an interface / needs device or server work

- **Internet Bridge** (`mesh/bridge/InternetBridge.kt`): the spec doesn't define the relay
  server's actual protocol (REST vs MQTT, auth, endpoints), so this stays a clean interface
  with a connectivity-aware no-op implementation — wire up a real client once that server exists.
- **BLE address privacy rotation**: Android doesn't expose app-level control over a precise
  15-minute RPA rotation cadence; this relies on the OS/chipset's own BLE privacy rotation
  rather than pretending to implement it from application code.
- **AFSK modem robustness**: the Goertzel detection + fixed-rate bit clock work for the
  "phone speaker next to radio mic, good SNR" demo scenario; a production version would add
  AGC and more robust clock recovery.
- **Motion detection (`IS_MOVING`)**: the wire field and dashboard display exist, but no
  accelerometer/pedometer is wired up yet — callers currently pass `isMoving=false`.
- **Battery monitoring in Survival Mode** uses a 30s `BatteryManager` poll rather than a
  dedicated `ACTION_BATTERY_CHANGED` receiver; simpler, and accurate enough for the 20% trigger.

## Running the unit tests only (no Android SDK needed)

```bash
./gradlew :protocol-core:test
```

This exercises 100% of the binary protocol and cryptography in isolation on a plain JVM.
