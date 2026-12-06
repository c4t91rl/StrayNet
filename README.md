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

## Fixed: Gradle sync failure on machines without a local JDK 17

If you open this project somewhere other than the environment it was built in, Gradle sync
could fail with:

```
Cannot find a Java installation on your machine matching this tasks requirements:
{languageVersion=17, vendor=any, implementation=vendor-specific} for LINUX on x86_64.
No locally installed toolchains match and toolchain download repositories have not been
configured.
```

`protocol-core`/`app` both target JDK 17 (`jvmToolchain(17)` /
`sourceCompatibility/targetCompatibility = VERSION_17`), but the project had no toolchain
*resolver* configured, so on a machine without a JDK 17 already installed, Gradle had no way to
fetch one automatically. Fixed by adding the official
`org.gradle.toolchains.foojay-resolver-convention` plugin to `settings.gradle.kts` — Gradle now
auto-downloads a matching JDK 17 the first time it's needed, so the project builds out of the
box on any machine with internet access, no manual `JAVA_HOME`/toolchain setup required. (If a
compatible JDK 17 is already installed locally, Gradle keeps using that instead of downloading
one.)

## Fixed: BLE advertising never stopped (communication died after the first packet)

`BleAdvertiser.broadcastOnce()` used to call `startAdvertising(...)` and never call
`stopAdvertising(...)` for single-frame sends (status updates, ACKs, mesh relay rebroadcasts —
only the Fragment Carousel correctly stopped between frames). Legacy BLE advertising repeats the
same payload forever until explicitly stopped, and a BLE chipset only has one (or a handful of)
native advertising slot(s). So the very first `sendStatus()`/ACK/relay call occupied that slot
permanently, and every later send — the next status press, the automatic Reverse-ACK, any mesh
relay rebroadcast — silently failed (`ADVERTISE_FAILED_TOO_MANY_ADVERTISERS`/`ALREADY_STARTED`).
On real hardware this looks exactly like "communication doesn't work at all": the first message
might get through, nothing ever does again. Fixed by making `broadcastOnce()` always `stop()` the
advertiser first, start it, hold it open for ~1.2s (long enough for a nearby scanner's duty
cycle), then `stop()` again — all serialized behind a `Mutex` so concurrent sends (e.g. a status
press racing an incoming ACK) can't step on each other's native advertising state.

## Fixed: any 4-digit PIN showed "Wysłano: JESTEM BEZPIECZNY"

`DashboardViewModel.sendSafeStatus()` set the green success message unconditionally, before
`MeshController` had even evaluated whether the PIN was the real one, its duress reversal, or
neither. `DuressPin.evaluate()` itself was already correct — the bug was purely in the UI showing
identical "success" for every PIN, including a flat-out wrong one that `sendSafeStatusWithPin`
correctly refused to transmit. Fixed by making `sendSafeStatusWithPin()` return the real
`DuressPin.Outcome`; the dashboard now shows the success message only for Genuine/Duress (which
must still look identical to each other, per spec 4.4) and a distinct red "Błędny PIN — nic nie
wysłano" only for a truly wrong PIN.

## Fixed: points/hazards had no GPS location, no age, and no way to remove them

Three related gaps in the Alerts/Points screen:
- **Location**: incoming point/hazard reports (`Status_Code` 0x8-0xD) only ever decoded
  `Anchor_Hash` from the Location field, even though the exact same wire frame can carry a real
  (opt-in) GPS fix like a human status can. `PointOfInterestEntity` had no columns for it either.
  Fixed by adding `deltaLat`/`deltaLon` to the entity, decoding GPS for points the same way as for
  family statuses, and reusing `MeshController`'s GPS-opt-in-or-anchor rule (now exposed as
  `currentLocationSnapshot()`) when a point is reported locally — the Alerts screen now shows
  "Lokalizacja: ..." per point, same as the Dashboard's family tiles.
- **Expiry ("broadcast do jakiegoś czasu")**: points never expired — `TTL` was sent over the air
  but nothing locally tracked it. Fixed by storing `ttlMinutes`/`expiresAtEpochMillis` per point
  and running a periodic purge (`MeshController` every 60s) that auto-deactivates anything past
  its TTL, same spirit as spec 3.2's "pozostały czas życia pakietu".
- **Deletion**: `PointsRepository.resolve(id)` already existed but no UI ever called it. Added a
  "Usuń" button per point card, wired to it directly.

Family status tiles on the Dashboard now also show "Wiek: N min temu" (spec 8.1's `Age_Min`),
computed from `lastUpdatedEpochMillis` — previously tracked internally but never displayed.

`AppDatabase` bumped to schema version 2 with `fallbackToDestructiveMigration()` for the new
columns (safe here: pre-release demo project, no installs to preserve).

## Fixed: demo panel buttons and text messages looked completely dead

None of this was actually broken at the protocol-core level (crypto/relay unit tests already
covered it) — the real problem was zero on-screen feedback and, for one button, a reliance on
something the Settings screen can't guarantee:

- **No feedback on any of the 4 "Panel Symulacji" buttons.** Pressing "Symuluj minięcie węzła",
  "Wstrzyknij sfałszowany pakiet", "Symuluj zweryfikowany alert sztabu", or "Wymuś baterię 18%"
  changed nothing visible on the Settings screen itself — their real effects only show up on a
  *different* tab (Dashboard's counters, the Alerts list) or not until a later send. Added a
  `SettingsViewModel.demoFeedback` line shown right under the panel confirming exactly what just
  happened and which tab to check.
- **"Wstrzyknij sfałszowany pakiet" had a ~50% chance of looking like it did nothing.** The bogus
  22 bytes had a fully random `Packet_Mode`; if it randomly decoded as `OFFICIAL_CRYPTO` or a text
  fragment, it just sat there silently waiting for a non-existent matching half, never touching
  the "Zablokowane fake" counter. Fixed by forcing `Packet_Mode = 00` so it deterministically hits
  HMAC verification and fails it every time.
- **"Symuluj zweryfikowany alert sztabu" needed a second phone to ever show anything.** It only
  broadcast the signed frame over real BLE, relying on the phone's own scanner to pick up its own
  advertisement to verify it — self-reception isn't guaranteed on every chipset, so testing solo
  (e.g. in Android Studio with one device) could show literally nothing on the Alerts screen even
  though the signature itself was perfectly valid. Fixed by also looping the header + full
  signature carousel straight back into the device's own receive pipeline immediately, in addition
  to the real broadcast — the spec's section 8.6 explicitly describes this panel as a single-phone,
  on-stage demo, so it shouldn't need a second device to prove anything.
- **Sending a short text message gave no confirmation, and received ones had no place to look.**
  The Dashboard's "Wyślij" button just cleared the input field with no feedback (a Fragment
  Carousel send has no ack of its own — spec 2.2), and a completed incoming text message was only
  ever surfaced as a transient system notification, with no in-app list to check afterwards. Added
  a brief "📡 Nadawanie w karuzeli fragmentów…" confirmation on send, and a "Wiadomości" section on
  the Alerts/Points screen listing every decoded text message (sender, age, hop count).

## Fixed: broken ACK delivery tracking, no way to remove family members, confusing points, missing notification-mode setting

- **"✅✅ Odebrane" almost never lit up, even when an ACK genuinely came back.**
  `FamilyRepository.markDelivered(signer1, targetMsgSeq, ...)` compared the ACK's
  `Target_Msg_Seq` against the *family member's own* `lastMsgSeq` — a completely unrelated
  counter that tracks messages received *from* them, not our own outgoing sequence. Since
  `MeshController` uses one global `Msg_Seq` counter for every frame this device sends (statuses,
  texts, ACKs, official alerts), that comparison almost never matched. Fixed by tracking
  `lastSentHumanStatusMsgSeq` on the device itself and comparing the ACK against that instead; a
  fresh status broadcast now also resets every family tile back to "Wysłano w sieć" via
  `resetDeliveryPending()` so a stale ACK from a previous message can't look like confirmation of
  a new one.
- **Sent text messages had no delivery feedback at all.** The spec only describes Reverse-ACK for
  human statuses (0x0–0x6), but `Msg_Seq` is unique per device regardless of frame type, so the
  same mechanism now applies to text: a receiver that successfully reassembles a Fragment Carousel
  message sends back an ACK, tracked per-message in a new `sent_text_messages` table and shown in
  a "Wysłane wiadomości" list on the Dashboard ("✅ Odebrane przez %04x" vs "oczekuje na
  potwierdzenie").
- **No way to remove a family member once paired.** `FamilyRepository.remove()` already existed
  but nothing in the UI called it. Added a delete icon on each family tile with a confirmation
  dialog before removing.
- **Reported points/hazards were confusing: unclear what they are, no expiry visibility, and only
  3 of the 6 spec'd report types were on screen.** Added an explanatory line above the report
  chips (a point is a mesh-broadcast, auto-expiring report, not a permanent pin), added the
  missing "Prąd/Ładowanie", "Medyczny", and "Strefa niebezpieczna" chips (spec `Status_Code`
  0x9/0xA/0xD), added a confirmation message after tapping a chip, and added a visible
  "Wygasa automatycznie za N min" countdown on each point card using the TTL already stored.
- **Settings had no control for notification mode at all.** `SettingsViewModel` already exposed
  `notificationMode`/`setNotificationMode()` (and `ShieldForegroundService` already filtered by
  it), but the Settings screen never rendered any UI for it — spec 7.1's 3-way toggle (`Wszystkie`
  / `Tylko Rodzina i Służby` / `Wyciszone`) was simply unreachable. Added a segmented-button row.
  Also added a short explanation of the current PIN and its digit-reversed Duress PIN directly in
  Settings, since "why does any PIN seem to work" kept coming up — it doesn't: only the exact
  configured PIN or its exact reversal do anything, everything else is now explicitly rejected
  (see the PIN-outcome fix in the "any 4-digit PIN" section above).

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

## Fixed: points deletable by anyone, no hop count on points, silent family-key overwrite, broken walkie-talkie bridge, no way to set your own name, no real private messaging, crash on long messages

- **Any point/hazard could be deleted by anyone, not just the person who reported it.**
  `PointsRepository.resolve(id)` had no ownership check at all, and the Alerts screen showed a
  "Usuń" button on every single point card. Fixed end to end: a new
  `PointOfInterestDao.deactivateIfOwnedBy(id, requesterSigner1)` query only deactivates a row if
  `reporterSigner1` matches the caller, `AlertsViewModel.resolvePoint()` now always passes this
  device's own Signer_1, and the "Usuń" button itself only renders on points this device reported
  (others just expire on their own via TTL, exactly like an un-acked status would). Points
  reported by other people were always meant to keep showing up via the mesh relay exactly like
  before — only deletion is restricted.
- **Points/hazards had no `Hop_Count` at all**, even though the entity/dashboard pattern for
  family statuses already had one. Added `hopCount` to `PointOfInterestEntity`, wired
  `frame.hopCount` through both report paths in `MeshController` (a normal status-coded report and
  an `OFFICIAL_CRYPTO` one), and added a "· N skoków" readout next to each point's reporter.
- **Scanning a second/different family's QR code silently replaced your entire family key with
  zero warning** — `DeviceIdentityRepository.adoptFamilyKey()` just overwrote `K_rodzina`
  unconditionally, instantly and silently cutting off everyone previously paired. This is almost
  certainly the "chyba jest ten sam klucz dla wszystkich" / "nie działa komunikacja wcale" symptom
  — two people who'd paired fine suddenly couldn't talk anymore after either one scanned an
  unrelated code. Added `wouldReplaceExistingFamilyKey()`/`wouldReplaceFamilyKey()` checks that
  now surface a confirmation dialog ("Zmienić klucz rodzinny?") before a scan actually switches
  keys, plus a human-comparable "Odcisk klucza rodziny" (3-byte hex fingerprint of `K_rodzina`) on
  the QR tab so two phones can confirm out loud they're really on the same key.
- **The acoustic Walkie-Talkie Bridge didn't work at all.** Two independent bugs in
  `FskModem.kt`: (1) `play()` called `AudioTrack.play()` and returned immediately — the function
  (and the `AudioTrack` object backing it) could be released/garbage-collected before the ~1.5s
  tone actually finished playing, truncating or silencing the burst. Now blocks for the computed
  playback duration and explicitly `stop()`/`release()`s the track afterwards. (2)
  `listenForFrame()` assumed every `AudioRecord.read()` call fills the full per-bit sample window
  in one shot — in practice `read()` routinely returns partial buffers (especially right after
  `startRecording()`), which permanently shifted every later bit boundary by the shortfall, so
  demodulation failed from literally the first bit onward on real devices. Now accumulates reads
  in a loop until a full bit-window is collected before running Goertzel detection on it.
- **Every device showed up as "Ja" ("Me") to everyone else.** `DeviceIdentityRepository` defaulted
  `displayName` to the literal string `"Ja"`, and nothing in the UI ever called
  `setDisplayName()` — so every QR code anyone generated silently encoded "Ja" as their own name,
  and every contact list showed "Ja" instead of a real identity. Added a "Twoje imię" field on the
  "Mój kod QR" pairing tab, changed the fallback to an empty string with a visible "⚠ Nie ustawiono
  jeszcze imienia" warning instead of a fake-looking default.
- **No real private, person-to-person messaging — only the shared family-wide broadcast.** Every
  status/text was authenticated and encrypted with the one shared `K_rodzina`, so *any* family
  member could decrypt *any* other member's "private" message; there was no way to message one
  specific person securely. Added a genuine "wyślij prywatnie" feature using X25519 Diffie-Hellman
  (`X25519Util`, `DirectMessageKeyMaterial`): each device generates its own keypair, QR codes now
  carry the public half (`&dm=` field, backward compatible — old codes just can't receive DMs until
  re-paired), and a received text carousel is tried against the shared family key first, then
  against every known contact's derived pairwise key, so only the two devices in a pair — not the
  rest of the family — can read a DM. New `sendDirectText()` on `MeshController`, a recipient
  chip row on the Dashboard compose box (🔒 marks DM-capable contacts), and a "Wiadomości
  prywatne" received list. Proven with a dedicated test
  (`TwoDeviceSimulationTest.a private direct message is readable by its recipient but not by another family member`)
  showing a third real family member — who holds the identical `K_rodzina` — still cannot decrypt
  a DM meant for someone else.
- **Sending a text message over ~92 UTF-8 bytes crashed the entire app.**
  `TextFragmentEncoder.fragmentCountFor()` throws `IllegalArgumentException` past the 8-fragment
  carousel's capacity, and that exception propagated uncaught out of `MeshController.sendText()`'s
  `scope.launch { }` (`applicationScope` has no `CoroutineExceptionHandler`), killing the process.
  Fixed with a client-side length check *before* encoding (shows a red error instead of sending),
  a defensive try/catch around the encode call as a second line of defense, and a live "67/92 B"
  byte counter under the compose box that turns red and disables "Wyślij" past the limit.

## Fixed: self-echo bug (phantom contacts, duplicated points, fake self-ACKs), no resend-until-acked, QR scanner in landscape, sending with zero paired contacts, silent walkie-talkie result

- **The single biggest bug this round: a device's own broadcast could loop back to itself and get
  processed exactly like a stranger's frame.** This happens either via a normal mesh relay bounce
  (another phone relays your frame back around a loop) or some BLE chipsets picking up their own
  advertisement during a scan window. `MeshController.processAccepted()` had zero check for this.
  The visible symptoms matched user reports almost exactly: a phantom **"Nowy kontakt"** family
  tile showing *your own* status (you're never in your own family table, so `findBySigner1` on
  your own `Signer_1` always looks like a brand-new contact), **duplicated point/hazard reports**
  (reporting a point broadcasts it *and* inserts it locally — the broadcast looping back inserted
  it a second time), and **your own device auto-acking its own status** ("przychodzą wiadomości od
  osoby, która wysłała, bo jest odbijana jakby" was this exact bug). Fixed by rejecting any
  incoming frame whose `Signer_1` matches this device's own identity *before* processing it as a
  status or text fragment. `OFFICIAL_CRYPTO` alerts are deliberately exempt from this check,
  because the Live Demo panel intentionally self-loops its own signed alert so the jury demo can
  show "ZWERYFIKOWANO: SZTAB KRYZYSOWY" standing alone on a single phone.
- **Sending a status or text message was fire-and-forget — nobody could tell if it actually
  reached anyone.** Spec 5.2's Reverse-ACK existed on the *receiving* side (an ACK frame really
  did get sent back), but nothing on the *sending* side ever consumed it beyond flipping one
  boolean. "BEZPIECZNY"/"SOS UWIĘZIONY" and text messages now automatically re-broadcast the
  **exact same already-signed/encrypted bytes** (content never changes between retries — only the
  transmission does, so a resend can never race with or overwrite a newer message) every 15
  seconds, up to 5 attempts, until every currently-paired family member has ACKed a status, or at
  least one ACK comes back for a text/DM. A new `statusSendFeedback`/`textSendErrors` line on the
  dashboard shows live progress ("📡 Brak pełnego potwierdzenia (1/2) — ponawiam (próba 2/5)…") and
  a final "✅ Potwierdzono" or "⚠ Brak potwierdzenia po 5 próbach". Sending a *new* status/text
  cancels any still-running retry campaign for the old one. No wire-format change was needed or
  possible for this — the 22-byte frame has no spare bits for a timestamp, so the "Wysłano X min
  temu" age shown next to each sent message is a purely local Room timestamp, never transmitted.
- **The QR pairing scanner opened sideways.** `zxing-android-embedded`'s own `CaptureActivity`
  defaults to `android:screenOrientation="fullSensor"` in its bundled manifest, and the app's
  manifest never overrode it. Added an explicit `<activity>` override with
  `android:screenOrientation="portrait"` and `tools:replace="android:screenOrientation"`.
- **You could broadcast a status or text message with zero paired family members.** Not a security
  issue (nothing is exposed — the frame just radiates into a `K_rodzina` literally nobody else
  holds), but pointless and confusing. Both `sendStatus()` and `sendText()` now check for an empty
  family list first and show "⚠ Brak sparowanych osób — Sparuj się najpierw w zakładce „Parowanie”"
  instead of silently pretending to send. The dashboard also disables the quick-action buttons and
  the "Wyślij" button outright (with the same explanation shown above them) until at least one
  person is paired.
- **The Walkie-Talkie Bridge's "odebrano i wstrzyknięto do mesh" message never said what actually
  happened.** `injectExternalFrame()` was a fire-and-forget `fun` that always showed the exact same
  toast regardless of outcome — including for a frame that failed CRC, or (after the self-echo fix
  above) a self-echoed frame that now gets silently dropped. It's now a `suspend fun` that decodes
  the frame first and returns one of: "❌ ...błędny CRC/nagłówek" (malformed audio), "ℹ️ To Twoja
  własna wcześniej wysłana ramka — zignorowano (self-echo)", or "✅ Odebrano ramkę od %04x,
  przekazano do sieci mesh" — so the walkie-talkie screen always tells you which of the three
  actually occurred.
- **Official alert list had no visible age and no size limit.** A device spamming
  points/alerts could make `observeVerifiedOfficial()`'s unbounded query grow forever; added
  `LIMIT 100`, and each official alert card now shows "N min temu · N skoków" so a stale spammed
  alert is visually distinguishable from a fresh one.
- Confirmed as already working correctly (no change needed) per this round's questions: **points
  reported by other people do keep showing up for everyone** via the normal mesh relay — only
  *your own* reports show a "Usuń" button (see the previous `## Fixed:` entry above), everyone
  else's just expire on their own TTL; and **hop count is already displayed** on both family tiles
  and point cards.

## Fixed: every ACK ever sent silently failed verification (no delivery confirmation at all), points invisible between unpaired phones, GPS permission never requested, SILENT mode blocking SOS, inconsistent stats after a crash, inflated nearby-node count, point removal never propagated, QR scanner still flipping sideways

- **The single most important bug fixed this round, and the root cause of "nie ma potwierdzania
  wiadomości żadnego" (no message confirmation at all): every Reverse-ACK this app ever sent was
  rejected by the receiver.** A Reverse-ACK (`Status_Code 0x7`) is authenticated with
  `AuthTag.computeAck`/`verifyAck` — a completely different HMAC construction ("ACK" prefix +
  window + `Target_Msg_Seq`, no `Status_Code`/`Location` bytes at all) than every other status
  frame (`computeStatus`/`verifyStatus`). `MeshController.processStatusFrame()` was checking
  *every* incoming frame, ACKs included, with `verifyStatus` — two genuinely different byte
  layouts fed into the same HMAC, which could never match. Every legitimate ACK got miscounted as
  a "Zablokowany fake pakiet" and thrown away before it could mark anything delivered. This alone
  explains why no sent status or text ever showed "✅✅ Odebrane", no matter how many times
  Session 3's resend-until-acked logic retried it. Fixed by routing `ACK_ODEBRANO` frames through
  `verifyAck` instead.
- **Points/hazards reported by one phone were invisible on any phone it hadn't paired with.**
  Every status frame — including shelter/water/hazard reports — was authenticated with the
  private, per-pairing `K_rodzina`, generated randomly on first install and only ever shared via
  QR pairing. Two phones that never paired (spec 3.1 explicitly calls this the "obywatelski"/
  citizen half of Packet_Mode 00/01, meant to be public) had different keys, so a report from one
  always failed HMAC on the other and got silently dropped as fake. Point/hazard status codes
  (`0x8`-`0xD`) now use a new well-known `PublicCitizenKey`, shared by every install — exactly the
  same trust model as the `OFFICIAL_CRYPTO` channel's own public verification key, just without a
  signature (there's no equivalent of "the crisis command center" for an ordinary citizen's
  shelter tip). Personal family check-ins, ACKs, and PAIR_HELLO keep using the real private key.
- **The optional GPS switch never actually worked, on any Android version.**
  `MainActivity.requiredPermissions()` never requested `ACCESS_FINE_LOCATION` at runtime — only
  `ACCESS_COARSE_LOCATION`, and only pre-Android-12. `GpsLocationProvider.currentFix()` always
  returned `null` without it. Now requested unconditionally alongside the other mesh permissions.
- **"Wyciszone" (SILENT) notification mode blocked a family member's SOS and verified official
  alerts too.** Spec 7.1 says "CRIT_SOS przebija wyciszenie" (a critical SOS breaks through
  muting) — `ShieldForegroundService` ignored that entirely and blocked everything under SILENT.
  Fixed: SILENT now still lets `FAMILY_CRITICAL` and `OFFICIAL` alerts through.
- **A crash/restart reset "Węzły w pobliżu" and "Przekazane" to 0 but left "Zablokowane fake"
  unchanged**, looking like a bug on its own. The first two were always in-memory
  (`MeshController._stats`); the third was reading an all-time, disk-persisted Room count. All
  three now read from the same in-memory `MeshStats`, so they reset together, consistently.
- **"Węzły w pobliżu" could count a phone's own BLE chipset picking up its own advertisement as an
  extra nearby node.** `collectScanFrames()` now peeks the scanned frame's `Signer_1` and skips
  counting/RSSI-tracking it if it matches this device's own identity.
- **Removing a point/hazard you reported only removed it from your own phone — everyone else's
  copy just sat there until its TTL eventually expired.** Point reporting is now centralized in
  `MeshController.reportPoint()`, which uses one freshly-generated `Msg_Seq` for both the local
  Room row and the broadcast frame (previously these were two independently-generated values with
  no way to correlate them). A new `MeshController.retractPoint()` broadcasts a tiny "retract"
  frame that repurposes `Crit_SOS` (meaningless and HMAC-excluded for point-range status codes) as
  a dedicated retract flag, with `Msg_Seq` field-reused to name the exact report being withdrawn —
  the same field-reuse trick `ACK_ODEBRANO` already uses for `Target_Msg_Seq`. Every phone that
  had seen the original report now removes it immediately instead of waiting out its TTL.
- **The QR pairing scanner could still open sideways despite last round's manifest fix.**
  `zxing-android-embedded`'s `ORIENTATION_LOCKED` scan option defaults to `true`, which makes
  `CaptureActivity` call `setRequestedOrientation()` itself at launch — locking to whatever
  physical orientation the phone was *already* in, silently overriding the manifest's
  `android:screenOrientation="portrait"` underneath it. Added `.setOrientationLocked(false)` to
  the scan options so the manifest override actually takes effect.
- **"Moja lokalizacja" was tracked internally but never shown anywhere** — the Live Demo panel's
  "Symuluj minięcie węzła „Schron Politechnika”" button updated a private field with no UI
  binding, so it looked like it did nothing. The dashboard's status bar now shows "Moja
  lokalizacja: <nazwa węzła>" reactively.
- **Official alerts carried no actual message content**, just a bare status code — the 22-byte
  header genuinely has no spare bytes for free text. Added an optional companion Fragment
  Carousel, authenticated/encrypted with a second public well-known key (`OfficialTextKey`),
  linked to the signed header by the same `(Signer_1, Msg_Seq)` tuple; the demo panel now has a
  text field for it, and it shows up attached to the alert card on the Alerts screen. The
  authenticity guarantee is still entirely the Ed25519 signature over the header — the text key
  is public, like `PublicCitizenKey`, so it only guards against transmission corruption, not
  forgery, and that limitation is intentional and documented in code.
- **Added a continuous listen-and-relay mode to the Walkie-Talkie Bridge screen** ("Uruchom tryb
  ciągłego przekaźnika") for a stationary phone acting as a long-range PMR446-to-mesh repeater for
  an entire session, instead of a manual single-press listen each time.
- **Added in-app Zero-Sight gesture instructions** to Settings, shown when the toggle is on:
  the exact volume-button timings and what they send, plus a note that incoming alerts are
  read aloud automatically.

## Fixed: a relay node silently corrupting every status/point frame it forwarded, no way to turn the Shield off, battery/GPS never shown correctly, Survival Mode blocking even an explicit SOS, unreliable one-shot sends

- **The single biggest root cause found this round, and very likely the real explanation behind
  most of "komunikacja nie działa" once 3+ phones were involved**: `MeshRelay.maybeBuildRebroadcast`
  used to overwrite bytes 9-12 (the `Location` field) of any `STATUS_ANCHOR` frame it relayed with
  the *relaying* device's own nearby Anchor_Hash, before forwarding it on. But `Auth_Tag` (bytes
  13-20) is an HMAC computed by the *original* sender over that exact `Location` field, using a key
  the relaying device usually does not hold (a private `K_rodzina` it isn't part of). A relay node
  has no way to recompute that HMAC after mutating the location — so every relayed personal status,
  point/hazard report, point retraction, and Reverse-ACK silently became cryptographically invalid
  the moment it passed through one extra hop, and got rejected by the next phone as a "zablokowany
  fake pakiet" instead of being delivered. This explains reports disappearing between phones
  inconsistently, "potwierdzenia" vanishing after working once, and retractions never propagating.
  Removed entirely — a relay now only ever increments `Hop_Count` (the one field `Auth_Tag`
  deliberately excludes so it *can* change in transit) and forwards every other byte untouched.
- **"Nie da się wyłączyć działania aplikacji w tle"**: there was genuinely no way to turn the
  always-on Shield off. `ShieldForegroundService` had no `stop()` path, and worse, `MeshController`
  runs on the *application*-wide `CoroutineScope` rather than the service's own — so even killing
  the service would never have actually stopped BLE scanning/advertising. Added a real
  `MeshController.stop()` that cancels every background loop `start()` launched, a
  `ShieldForegroundService.stop()` companion, a persisted `shieldEnabled` setting, and a "Tarcza
  StrayNet (usługa w tle)" switch at the top of Settings that actually starts/stops it — and
  `MainActivity` no longer force-restarts it on every resume if the user explicitly turned it off.
- **"Nie zczytuje baterii dokładnie"**: `BatteryManager.BATTERY_PROPERTY_CAPACITY` returns `-1`
  (not null) on a real number of devices/ROMs that don't support this particular property — the
  old `?: 100` fallback only ever covered the `BatteryManager` service itself being unavailable, so
  those devices silently reported "-1%" forever. Now falls back to the classic sticky
  `ACTION_BATTERY_CHANGED` broadcast's level/scale, which works everywhere.
- **"Jak jest GPS, nie pokazuje coordów na main ekranie"**: a GPS fix was only ever fetched at the
  exact moment of sending a status, with nothing kept around to display. Added a `myGpsFix`
  `StateFlow`, polled every 15s only while the GPS opt-in switch is on (never otherwise, keeping
  the Zero-GPS-by-default pledge), and shown on the Dashboard's status bar in place of the
  Anchor_Hash fallback whenever a real fix is available.
- **Survival Mode made it impossible to call for help**: `<20% Survival Listener` disabled BLE TX
  entirely, including an explicit "SOS UWIĘZIONY"/duress press — exactly the moment someone most
  needs it to go out. A `critSos=true` send now gets through once even in Survival Mode (no retry
  campaign follows it, so it costs one broadcast, not a battery drain loop); routine/periodic
  sending and relaying stay fully disabled.
- **Unreliable one-shot sends**: point/hazard reports, point retractions, Reverse-ACKs,
  `PAIR_HELLO`, and the official alert header were each a single ~1.2s `broadcastOnce()` with no
  retry of their own (unlike human statuses and texts, which already had a resend-until-acked
  loop) — a narrow window for another phone's passive scanner to actually catch. Added
  `BleAdvertiser.broadcastBurst()` (3 repeats with a short gap) and switched all of these over to
  it, including the pairing handshake itself.
- **"Przydałoby się agregować jakoś te zgłoszenia"**: the Alerts screen's points list now groups
  reports that share the same type and resolved location into one card with a "×N" count and a
  combined reporter/hop/age summary, instead of one near-identical card per report. "Usuń moje"
  only ever removes your own report out of the group, exactly like before.

## Runnable tests that prove the protocol/crypto actually work (no device needed)

There's no Android emulator in this environment, so beyond `:protocol-core:test`'s existing
per-unit coverage, `protocol-core/src/test/kotlin/com/meow/straynet/sim/TwoDeviceSimulationTest.kt`
simulates two (and three) independent devices talking only through the wire-format encode/decode
and crypto functions — no mocking, no BLE — to prove the actual send → verify → ACK → read flow
works end to end:

```bash
./gradlew :protocol-core:test --tests "com.meow.straynet.sim.*"
```

Covers: Device A's status verifies on Device B and B's ACK verifies back on A; a stranger with an
unrelated family key cannot forge an accepted status; and a private "wyślij prywatnie" message
between two devices cannot be read by a third genuine family member who holds the same shared
family key but not the DM keypair.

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

## Fixed: silent BLE-advertising-unsupported hardware (asymmetric 3-phone comms), frozen SAR Radar readings, aggregation grouping too tight, no presence heartbeat, no per-contact Messages tab

- **One phone can scan/receive fine but never transmits anything, with zero error anywhere**
  ("jeden z trzech telefonów nie jest w stanie się komunikować wcale"): a real, non-trivial
  number of (mostly budget) Android chipsets either don't expose a `BluetoothLeAdvertiser` at all
  (`adapter.bluetoothLeAdvertiser == null` — the radio can receive but never transmit BLE
  advertisements) or silently deny `BLUETOOTH_ADVERTISE` at runtime. Every such failure used to be
  swallowed into a logcat-only `Log.w` with zero UI trace — from the user's side this looked
  exactly like an unexplained app bug, identical on the surface to a real communication bug.
  `BleAdvertiser` now tracks `isAdvertisingSupported` and a live `lastAdvertiseError` (mapped from
  every real `AdvertiseCallback.onStartFailure` code to a plain Polish sentence), surfaced on the
  Dashboard as a warning banner so this one specific hardware limitation is immediately
  diagnosable instead of looking like random communication breakage.
- **SAR Radar kept showing a frozen, stale RSSI/distance forever** once a contact actually walked
  out of range, with no way to tell "still nearby but quiet" apart from "long gone" ("jak nie
  będzie przez dłuższy czas sygnału od członka rodziny, radar powinien się wyłączać"):
  `MeshController` now tracks a per-contact last-seen timestamp; `SarRadarViewModel` re-evaluates
  it every 5s (not just when a new frame arrives) and the screen shows "📵 Sygnał utracony" instead
  of a stale reading once 2 minutes pass with nothing received.
- **New automatic presence heartbeat**: without a fresh frame, RSSI/distance for the SAR Radar had
  no way to refresh between manual button presses. `MeshController` now re-broadcasts the last
  sent human status, unchanged, every 90s (skipped entirely during Survival Mode) purely so a
  searcher's Geiger counter stays usable without anyone needing to press a button.
- **Point/hazard aggregation radius was far too tight** — walking a few steps between two reports
  of the same real-world shelter/hazard created a second, separate card instead of grouping with
  the first ("jak 3 kroki zrobisz, to nowy punkt tworzy"). Grouping now uses a dedicated, much
  coarser (~110m grid) bucket key, decoupled from the precisely-displayed GPS label — normal GPS
  jitter no longer splits one real point into several cards.
- **New "Wiadomości" bottom-nav tab**: a dedicated per-contact chat view (filter chips: "Grupa" +
  one per paired contact) merging sent and received texts into one chronological thread, with each
  of your own messages showing its real delivery state (📡 wysłano vs ✅ odebrane) — separate from
  the Dashboard's quick broadcast box and the Alerts screen's read-only group history, which both
  remain unchanged.
- Added plain-language explanations directly in Settings: GPS opt-in's real on-the-ground
  behaviour (falls back to Anchor_Hash with no outdoor fix), and that the internet bridge toggle
  only enables *readiness* — StrayNet intentionally ships no real relay server behind it (the
  competition spec never defined that server's protocol), so nothing being sent after enabling it
  is by design, not a bug.

## Fixed: 2 of 3 phones showing zero nearby nodes and never sending/receiving anything, with no explanation anywhere

- **Root cause identified**: `BleScanner.observeFrames()` and `BleAdvertiser.startRaw()` both
  already caught `SecurityException` when `BLUETOOTH_SCAN`/`BLUETOOTH_ADVERTISE` are missing — but
  only logged it (`Log.w`), with nothing anywhere telling the user why. The single most common way
  for this to happen on a real device is simply tapping "Nie zezwalaj" on the permission dialog at
  first launch (easy to do by accident), or just having Bluetooth switched off — both looked
  identical to a real transport bug from the user's side ("węzły w pobliżu: 0" forever, nothing
  ever arrives, nothing ever sends).
- Added `BleReadiness` (`mesh/ble/BleReadiness.kt`): checks both "is Bluetooth actually on" and
  "are all the Bluetooth/location runtime permissions actually granted", re-evaluated by the
  Dashboard on every `ON_RESUME` (so coming back from system Settings after fixing it updates the
  banner immediately, no restart needed).
- Dashboard now shows a concrete, actionable banner instead of silence: "Bluetooth jest wyłączony"
  with a one-tap "Włącz Bluetooth" button, or "Brak uprawnień: <lista>" with a one-tap "Otwórz
  ustawienia uprawnień" button (Android will not re-show its own permission dialog once denied, so
  the system App Info screen is the only remaining path to grant it).
