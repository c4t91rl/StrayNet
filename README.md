# 🛡️ StrayNet

**Best Hacking League 2026 — kategoria Software, „Cyfrowa Tarcza: Systemy Odporne na Kryzys”**
**Zespół: M.E.O.W.**

> Offline-first aplikacja Android do komunikacji kryzysowej, która działa **bez internetu, bez
> karty SIM i bez GPS-u** — za pomocą samego Bluetooth LE, telefonów rozniesionych po okolicy i
> odrobiny kryptografii.

---

## Problem

Gdy pada infrastruktura telekomunikacyjna — powódź, trzęsienie ziemi, awaria sieci, blackout —
telefony stają się bezużytecznymi cegłami: brak zasięgu, brak internetu, brak możliwości
poinformowania rodziny, że żyjesz, albo znalezienia najbliższego punktu z wodą czy otwartego
schronu. Istniejące rozwiązania (satelitarne komunikatory, radio) są drogie, rzadko dostępne
„pod ręką" i wymagają dodatkowego sprzętu.

## Rozwiązanie

**StrayNet** zamienia zwykłe telefony z Androidem w samoorganizującą się sieć kryzysową typu
*mesh*, działającą wyłącznie na rozgłaszaniu Bluetooth Low Energy (bez parowania, bez GATT) —
każdy telefon w zasięgu słyszy i przekazuje dalej zaszyfrowane, 22-bajtowe „ramki" ze statusem,
wiadomością albo zgłoszeniem punktu pomocy, aż dotrą do adresata, nawet wiele skoków dalej.

Kluczowe założenia:
- **Zero-Internet, Zero-GPS by default** — wszystko działa offline; GPS i most internetowy to
  świadomie opcjonalne przełączniki, nigdy wymóg.
- **Prywatność i bezpieczeństwo** — każda rodzina/grupa ma własny klucz (wymieniany kodem QR),
  statusy i wiadomości są podpisywane i szyfrowane (HMAC, AES-CTR, Ed25519, X25519), a
  sfałszowane pakiety są odrzucane kryptograficznie, nie „na zaufanie".
- **Odporność na awarię** — tryb survival przy niskiej baterii, tryb bezwzrokowy (TTS + gesty
  głośności) dla osób niewidomych, a nawet akustyczny most do krótkofalówki PMR446, gdy BLE nie
  wystarcza.

### Najważniejsze funkcje

| Funkcja | Opis |
|---|---|
| 📡 **Mesh BLE bez parowania** | Statusy i wiadomości rozchodzą się przez rozgłaszanie BLE Advertising + pasywny skan, przekazywane dalej przez każdy telefon w zasięgu (do 15 skoków). |
| 👨‍👩‍👧 **Status rodziny** | Jednym przyciskiem: „Bezpieczny”, „SOS”, „Potrzebuję wody/leków”, z potwierdzeniem odbioru (ACK) i licznikiem prób. |
| 💬 **Wiadomości tekstowe** | Krótkie wiadomości grupowe i prywatne (szyfrowane osobnym kluczem per para osób), dzielone na „karuzelę” 22-bajtowych fragmentów. |
| 🗺️ **Mapa punktów i alertów** | Zgłaszanie i wygasające po czasie punkty: woda, prąd, schron, zablokowana droga, strefa niebezpieczna — widoczne dla wszystkich w zasięgu, nawet bez parowania. |
| 🚨 **Zweryfikowane alerty służb** | Komunikaty podpisane kluczem sztabu kryzysowego (Ed25519) z odznaką weryfikacji. |
| 📶 **Radar SAR** | Namierzanie konkretnej osoby po sile sygnału BLE (RSSI) — animowany radar + „licznik Geigera”. |
| 🔊 **Most akustyczny (FSK)** | Zamiana ramki na dźwięk (1200/2200 Hz) do nadania przez głośnik prosto do mikrofonu krótkofalówki, gdy BLE nie dociera. |
| 🔋 **Tryb survival** | Poniżej 20% baterii wyłącza zbędne nadawanie, zostawiając tylko SOS i rzadki nasłuch. |
| 🦯 **Tryb bezwzrokowy** | Gesty przyciskiem głośności + zapowiedzi głosowe (TTS) dla osób, które nie widzą ekranu. |

## Stack technologiczny

- **Kotlin** + **Jetpack Compose** (Material 3) — cała warstwa UI
- **Android BLE API** (`BluetoothLeAdvertiser` / `BluetoothLeScanner`) — transport mesh, celowo
  bez `BluetoothGatt`
- **Room** — lokalna baza (rodzina, wiadomości, punkty, kotwice)
- **DataStore** — ustawienia i tożsamość urządzenia
- **CameraX + ZXing / ML Kit** — skanowanie i generowanie kodów QR do parowania
- **AudioTrack / AudioRecord + własny dekoder Goertzela** — akustyczny modem FSK
- **Kryptografia**: HMAC-SHA256, HKDF-SHA256, AES-128-CTR, Ed25519 (`net.i2p.crypto.eddsa`),
  X25519 — w osobnym, czystym module Kotlin/JVM (`protocol-core`), niezależnym od Androida
- **Gradle** (moduły: `protocol-core` — testowalny na gołym JVM, `app` — aplikacja Android)
- minSdk 26 (Android 8.0) / targetSdk 35 (Android 15)

## Instrukcja uruchomienia

### Opcja A — gotowy plik APK (najszybsza)

1. Pobierz [`releases/StrayNet-debug.apk`](releases/StrayNet-debug.apk) z tego repozytorium.
2. Prześlij go na telefon z Androidem 8.0+ i zainstaluj (trzeba zezwolić na „instalację z
   nieznanych źródeł” dla tego pliku — standardowe dla APK poza Google Play).
3. Przy pierwszym uruchomieniu zaakceptuj wszystkie proszone uprawnienia (Bluetooth, lokalizacja,
   mikrofon, kamera) — są potrzebne do działania sieci mesh, nasłuchu akustycznego i skanera QR.
4. Na **Androidzie starszym niż 12** dodatkowo włącz systemową **Lokalizację** w Ustawieniach —
   to wymóg samego systemu do odbierania wyników skanu Bluetooth LE, aplikacja nie zaczyna przez
   to śledzić GPS-a.
5. Zainstaluj to samo APK na drugim telefonie i sparuj urządzenia przez zakładkę „Parowanie”
   (zeskanuj kod QR drugiej osoby) — od tego momentu statusy i wiadomości będą się wymieniać przez
   Bluetooth, bez internetu.

### Opcja B — budowanie ze źródeł

Wymagania: JDK 17, Android SDK (platforma 35, build-tools 35), Android Studio (Giraffe+/AGP 8.5+)
lub sam Gradle Wrapper z linii poleceń.

```bash
git clone <adres-repozytorium>
cd StrayNet

# zbuduj i zainstaluj debug APK na podłączonym telefonie/emulatorze
./gradlew installDebug

# albo tylko zbuduj plik APK (bez instalacji)
./gradlew :app:assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk

# uruchom testy jednostkowe rdzenia protokołu/kryptografii (nie wymaga Androida/SDK)
./gradlew :protocol-core:test
```

Projekt automatycznie pobiera odpowiedni JDK 17 przez wtyczkę Foojay Toolchain Resolver, jeśli
nie jest już zainstalowany lokalnie.

## Struktura repozytorium

```
StrayNet/
├── protocol-core/   Czysty moduł Kotlin/JVM: format ramki, kryptografia, logika mesh
│                    (testowalny bez Androida — ./gradlew :protocol-core:test)
├── app/             Aplikacja Android (Compose, Room, BLE, audio, kamera)
├── docs/
│   ├── SPECIFICATION.md   Pełna specyfikacja techniczna (format ramki, krypto, UI, ograniczenia)
│   └── DEVLOG.md          Dziennik budowy: historia napraw i decyzji inżynierskich
└── releases/
    └── StrayNet-debug.apk Gotowy do instalacji plik APK
```

## Znane ograniczenia

- Brak serwera mostu internetowego — interfejs i wykrywanie łączności gotowe, sam transport to
  świadomy punkt do podłączenia w przyszłości (brak zdefiniowanego protokołu serwera na czas
  konkursu).
- Detekcja fizycznych „kotwic" (np. wejście do konkretnego schronu) jest symulowana w panelu demo
  — pełne wdrożenie wymagałoby sprzętowych beaconów (np. ESP32).
- Most akustyczny FSK działa najlepiej w cichym otoczeniu, z telefonem blisko mikrofonu
  krótkofalówki.

Pełny, szczegółowy opis architektury (format ramki co do bitu, wszystkie mechanizmy
kryptograficzne, logikę mesh relay, tryby awaryjne) znajduje się w
[`docs/SPECIFICATION.md`](docs/SPECIFICATION.md).

## Zespół

**M.E.O.W.** — Best Hacking League 2026
