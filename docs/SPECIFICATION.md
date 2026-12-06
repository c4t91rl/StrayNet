# MASTER CONTEXT & ARCHITECTURAL SPECIFICATION: StrayNet (BHL 2026)

> **STATUS DOKUMENTU:** Wersja zaktualizowana po implementacji — opisuje dokładnie to, co jest
> zbudowane i przetestowane w repozytorium (`protocol-core` + `app`), a nie tylko pierwotny
> zamysł konkursowy. Tam, gdzie pierwotna koncepcja okazała się niewykonalna bez sprzętu (np.
> realna detekcja węzłów ESP32) albo została świadomie uproszczona na czas hackathonu (np. brak
> serwera mostu internetowego), jest to jawnie opisane w sekcji odpowiadającej danej funkcji.
> Dokument zachowuje strukturę oryginalnej specyfikacji konkursowej.

---

## 1. Metadane projektu i wymagania środowiskowe

* **Nazwa aplikacji:** StrayNet
* **Zespół:** M.E.O.W.
* **Konkurs:** Best Hacking League (BHL) 2026 – Kategoria Software: *„Cyfrowa Tarcza: Systemy Odporne na Kryzys”*
* **Platforma docelowa:** Android (Kotlin, Jetpack Compose, Material 3)
* **Moduły Gradle:** `protocol-core` (czysty Kotlin/JVM — ramki, kryptografia, mesh, reasembler;
  pokryty testami jednostkowymi uruchamianymi przez `./gradlew :protocol-core:test`) oraz `app`
  (moduł Android — UI, BLE, GPS, audio, Room, DataStore).
* **Wersje SDK:** `minSdk = 26` (Android 8.0), `targetSdk = 35` (Android 15)
* **Główny paradygmat:** **Zero-Internet, Zero-GPS by default** (architektura Offline-First /
  Delay-Tolerant Networking *Store-Carry-Forward*), z **opcjonalnym przełącznikiem GPS** w
  ustawieniach oraz **opcjonalnym mostem internetowym Zero-Knowledge**, który łączy się tylko
  wtedy, gdy urządzenie ma zwalidowany dostęp do internetu *i* użytkownik świadomie włączył
  przełącznik.

### Czego NIE implementujemy w aplikacji Android (świadome decyzje architektoniczne):
1. **Brak BLE GATT (`BluetoothGatt`):** Połączenia 1-do-1 są stanowe, podatne na błędy
   `status=133` i nie skalują się w sieci wieloskokowej (mesh). Cała komunikacja — statusy,
   alerty, zgłoszenia punktów i tekst — idzie wyłącznie bezpołączeniowo przez **BLE Advertising +
   pasywny Scan**, z dłuższym tekstem dzielonym na **Karuzelę Fragmentów** (patrz sekcja 3.3).
2. **Brak nadawania Wi-Fi SSID (`LocalOnlyHotspot`):** Od Androida 8.0+ system ogranicza/losuje
   SSID generowane programistycznie, więc telefon-hotspot nie jest wiarygodnym nośnikiem mesh.
   Wi-Fi SSID pozostaje wyłącznie koncepcją przyszłych **sprzętowych węzłów solarnych ESP32**
   (opisaną w ekranie „O aplikacji / Perspektywy rozwoju”, sekcja 8.6) — nie ma jej w kodzie
   telefonu.
3. **Brak własnego serwera mostu internetowego:** Interfejs `InternetBridge` i wykrywanie
   łączności działają w pełni, ale konkretny protokół serwera przekaźnikowego (REST/MQTT,
   uwierzytelnianie) nie został zdefiniowany na czas hackathonu — patrz sekcja 2.4.

---

## 2. Warstwy komunikacyjne (Transport Layers)

StrayNet ma cztery niezależne warstwy transportowe, każda włączana/wyłączana osobno; żadna nie
wymaga połączonego party ani internetu poza warstwą 2.4.

### 2.1 BLE Advertising + pasywny Scan (główna warstwa mesh)
* Każda ramka StrayNet (22 bajty, sekcja 3) jest nadawana jako `AdvertiseData` w polu danych
  producenta (`Manufacturer Specific Data`) z identyfikatorem producenta **`0x534E`** ("SN").
* Odbiór wyłącznie przez pasywny `BluetoothLeScanner` z twardym `ScanFilter` na ten sam
  identyfikator producenta — telefon nigdy nie łączy się z żadnym innym urządzeniem BLE.
* Rotacja losowego adresu BLE (RPA) po stronie systemu nie przeszkadza w działaniu, bo
  identyfikacja nadawcy (`Signer_1`) jest częścią samej ramki, nie adresu radiowego.
* Każda odebrana, poprawna kryptograficznie i jeszcze niewidziana ramka (sekcja 5.1) jest — jeśli
  przekaźnik mesh jest włączony — retransmitowana dalej z inkrementowanym licznikiem skoków, co
  realizuje właściwy *store-carry-forward* mesh bez jakiegokolwiek parowania.

### 2.2 Karuzela Fragmentów 22B (BLE Advertising Chunking)
Dłuższe wiadomości tekstowe (status quo: do 92 znaków/bajtów plaintext) są dzielone na 1–8 ramek
`TEXT_FRAGMENT`, z których każda mieści się w tych samych 22 bajtach co ramka statusu, i nadawane
w pętli (karuzeli) aż do potwierdzenia lub wyczerpania prób — patrz sekcja 3.3 i 5.2.

### 2.3 Most Krótkofalówkowy (FSK/akustyczny)
* Implementacja: `FskModem.kt` + `GoertzelDetector.kt` (moduł `app`).
* Koduje dokładnie jedną 22-bajtową ramkę jako ton **AFSK**: **1200 Hz = bit 0**, **2200 Hz =
  bit 1**, 7 ms na bit, poprzedzony 24-bitowym preambułem synchronizującym (naprzemienne 0/1,
  ok. 168 ms). Całkowity czas nadawania to ok. **1,5 s** (preambuł + 176 bitów ramki).
* Nadawanie: `AudioTrack` w trybie `MODE_STATIC`, odtwarzane przez głośnik telefonu wprost do
  mikrofonu krótkofalówki PMR446 (lub drugiego telefonu).
* Odbiór: `AudioRecord` + dwa detektory Goertzela (na częstotliwość 0 i 1), blokowanie się na
  preambule, dekodowanie 176 bitów danych, weryfikacja `CRC-8`. Przy błędnym CRC nasłuch wraca do
  szukania preambułu i próbuje ponownie, zamiast się zawieszać.
* To jest **jedyna warstwa jednokierunkowa z natury** — most nie rozmawia z mesh BLE w locie,
  tylko koduje/dekoduje pojedynczą ramkę na żądanie użytkownika (przyciski „Nadaj” / „Nasłuchuj”
  w `WalkieTalkieBridgeScreen`).

### 2.4 Most Internetowy Zero-Knowledge
* Interfejs `InternetBridge` (`pushFrames`/`pullFrames`/`isReachable`) jest zaprojektowany pod
  przesyłanie **wyłącznie już zaszyfrowanych 22-bajtowych bloków** — serwer przekaźnikowy nigdy
  nie widziałby klucza rodzinnego ani treści plaintext, tylko nieprzezroczyste ciągi bajtów.
* `isReachable()` sprawdza realny `ConnectivityManager` (capability `INTERNET` +
  `VALIDATED`), więc wykrywanie sieci **działa naprawdę**.
* `pushFrames`/`pullFrames` mają na razie implementację **no-op** (`ConnectivityAwareNoopInternetBridge`
  zawsze zwraca `false`/pustą listę) — **świadomie, bo nie zdefiniowano protokołu serwera na czas
  konkursu**. Przełącznik w Ustawieniach realnie włącza/wyłącza sprawdzanie łączności i jest
  gotowym punktem zaczepienia (`TODO(straynet-server)` w kodzie) pod podłączenie prawdziwego
  klienta REST/MQTT, bez zmiany reszty architektury. Do czasu podłączenia realnego serwera most
  internetowy nie przenosi żadnych danych — to jest oczekiwane zachowanie, nie błąd.

---

## 3. Format ramki (Wire Format) — dokładnie 22 bajty

Wszystkie liczby wielobajtowe są big-endian. Źródło: `protocol-core/.../protocol/Protocol.kt`,
`FrameCodec.kt`.

| Bajt(y) | Pole | Opis |
|---|---|---|
| 0–1 | `Magic` | Stałe `0x53 0x4E` ("S","N") |
| 2 | `Flags` | bity 7–6: `Packet_Mode`; bit 5: `Crit_SOS`; bit 4: `Is_Moving` (ramki statusu) / `Is_Official_Signature` (ramki fragmentów); bity 3–0: `Hop_Count` (0–15) |
| 3 | zależne od trybu | ramki statusu: bity 7–4 `Status_Code`, bity 3–0 `Battery_Nibble`. Ramki fragmentów: bity 7–4 `Frag_Index`, bity 3–0 `Total_Frags` |
| 4–5 | `Signer_1` | uint16 — skrócony identyfikator nadawcy |
| 6–7 | `Msg_Seq` | uint16 — numer sekwencyjny wiadomości (w ACK: reużywany jako `Target_Msg_Seq`) |
| 8 | `TTL` | uint8 — pozostały czas życia w minutach |
| 9–12 (statusy) / 9–20 (fragmenty) | `Location` / `Payload` | patrz niżej |
| 13–20 (tylko statusy) | `Auth_Tag` | 8 bajtów HMAC-SHA256 (obcięty) |
| 21 | `CRC8` | CRC-8/MAXIM-DOW (wielomian `0x31` odwrócony, init `0x00`) po bajtach 0–20 |

### 3.1 `Packet_Mode` (2 bity, bajt 2)
| Wartość | Tryb |
|---|---|
| `00` | `STATUS_ANCHOR` — lokalizacja jako hash znanego węzła offline |
| `01` | `STATUS_GPS` — lokalizacja jako zaszyfrowana delta współrzędnych |
| `10` | `OFFICIAL_CRYPTO` — komunikat podpisany kluczem sztabu kryzysowego |
| `11` | `TEXT_FRAGMENT` — jeden z 1–8 fragmentów Karuzeli |

### 3.2 `Status_Code` — 16 wartości (4-bitowy nibble)
| Nibble | Nazwa | Kategoria |
|---|---|---|
| `0x0` | `BEZPIECZNY` | status ludzki |
| `0x1` | `SOS_UWIEZIONY` | status ludzki, **krytyczny** |
| `0x2` | `SOS_RANNY` | status ludzki, **krytyczny** |
| `0x3` | `POTRZEBNA_WODA_JEDZENIE` | status ludzki |
| `0x4` | `POTRZEBNE_LEKI` | status ludzki |
| `0x5` | `EWAKUACJA_W_TOKU` | status ludzki |
| `0x6` | `ZAGINIONY_SZUKAM` | status ludzki |
| `0x7` | `ACK_ODEBRANO` | potwierdzenie zwrotne (Reverse-ACK) |
| `0x8` | `PUNKT_WODA` | zgłoszenie punktu |
| `0x9` | `PUNKT_PRAD_LADOWANIE` | zgłoszenie punktu |
| `0xA` | `PUNKT_MEDYCZNY` | zgłoszenie punktu |
| `0xB` | `SCHRON_OTWARTY` | zgłoszenie punktu |
| `0xC` | `DROGA_ZABLOKOWANA` | zgłoszenie zagrożenia |
| `0xD` | `STREFA_NIEBEZPIECZNA` | zgłoszenie zagrożenia |
| `0xE` | `OFFICIAL_ALERT` | komunikat sztabu kryzysowego |
| `0xF` | `PAIR_HELLO` | ramka wymiany danych parowania |

`Status_Code` `0x0`–`0x6` to „status ludzki" widoczny na kafelkach rodziny; `0x8`–`0xD` to
zgłoszenia punktów/zagrożeń widoczne na mapie alertów; `SOS_UWIEZIONY`/`SOS_RANNY` są oznaczone
jako krytyczne (czerwony alarm, omijają Survival Mode — patrz 7.2).

### 3.3 Karuzela Fragmentów (`TEXT_FRAGMENT`)
* Maksymalnie 92 bajty plaintext na wiadomość (8 fragmentów: 7×12 bajtów + 1×8 bajtów).
* Każdy fragment niesie do 12 bajtów szyfrogramu (ostatni fragment: 8 bajtów szyfrogramu + 4-bajtowy
  skrót HMAC całej wiadomości, liczony przez `AuthTag.computeFragmentDigest`).
* `Frag_Index`/`Total_Frags` (po 4 bity) pozwalają odbiorcy (`FragmentReassembler`) złożyć
  wiadomość niezależnie od kolejności odbioru poszczególnych fragmentów w eterze.
* **Limit długości wiadomości jest twardo wymuszony w UI** (licznik znaków + blokada pola
  tekstowego powyżej 92 bajtów w UTF-8) — próba wysłania dłuższej wiadomości jest odrzucana przed
  wejściem do kodeka, więc nie powoduje już crasha aplikacji.
* Podpis `OFFICIAL_CRYPTO` (64 bajty Ed25519, zbyt duży na 8-bajtowy `Auth_Tag`) jest przenoszony
  jako 6 dodatkowych ramek Karuzeli oflagowanych `Is_Official_Signature=1` (`OfficialSignatureCodec`);
  sam nagłówek `OFFICIAL_CRYPTO` niesie w `Auth_Tag` 8-bajtowy skrót łączący („linking digest")
  payload+podpis, żeby odbiorca mógł sparować nagłówek z właściwymi ramkami podpisu.

---

## 4. Kryptografia

### 4.1 Tożsamość urządzenia
* Losowy 128-bitowy `Device_UUID` generowany przy pierwszym uruchomieniu i trzymany lokalnie.
* `Signer_1` (pole ramki) to pierwsze 2 bajty `SHA-256(Device_UUID)` — wystarczające do
  rozróżnienia nadawców w obrębie jednej rodziny/sieci, bez ujawniania pełnej tożsamości.

### 4.2 Klucz rodzinny (`K_rodzina`) i wyprowadzanie kluczy
* `K_rodzina` to losowy 128-bitowy klucz (lub wyprowadzony z hasła przez PBKDF2), generowany
  raz i współdzielony **tylko** przez wymianę kodem QR przy parowaniu (sekcja 4.6) — **nigdy**
  automatycznie, nigdy wbudowany w aplikację jako wspólny klucz domyślny.
* `HkdfSha256` (RFC 5869) wyprowadza z `K_rodzina`: `K_auth` (32 B, `info="straynet-auth"`) i
  `K_enc` (16 B, `info="straynet-enc"`).
* **Każda para urządzeń, które się sparowały, ma swój własny `K_rodzina`.** Dwa telefony, które
  nigdy nie wymieniły kodu QR, nie potrafią zweryfikować ani odszyfrować swoich statusów ludzkich
  ani prywatnych wiadomości tekstowych — mogą jedynie przekazywać je dalej w mesh (relay nie
  wymaga znajomości klucza, bo modyfikuje tylko `Hop_Count`, patrz 5.1) oraz widzieć wzajemnie
  zgłoszenia punktów/zagrożeń (sekcja 4.4, osobny klucz publiczny).

### 4.3 Okno czasowe i `Auth_Tag`
* `RollingTimeWindow`: `T = floor(epochSeconds / 900)` (okna 15-minutowe); przy weryfikacji
  sprawdzane są kandydaci `T-1, T, T+1`, żeby zniwelować rozjazd zegarów między telefonami bez
  internetu.
* `Auth_Tag` dla ramek statusu: `HMAC-SHA256(K_auth, T ‖ Status_Code ‖ Msg_Seq ‖ Location)`,
  obcięty do 8 bajtów. **Celowo pomija** zmienne w trakcie przekazywania pola (`Flags`,
  `Hop_Count`, `Battery_Nibble`, `TTL`) — dzięki temu relay (sekcja 5.1) może je modyfikować bez
  unieważniania podpisu oryginalnego nadawcy.
* `Auth_Tag` dla `ACK_ODEBRANO` ma **inną** konstrukcję: `HMAC(K_auth, T ‖ "ACK" ‖
  Target_Msg_Seq)` — rozróżnienie to jest kluczowe (patrz sekcja 5.2, historia błędu).
* Skrót fragmentu tekstu: `HMAC(K_auth, T ‖ Msg_Seq ‖ pełny_szyfrogram)`, obcięty do 4 bajtów.

### 4.4 Szyfrowanie treści
* `AesCtrCipher`: AES-128 w trybie CTR, `IV = Signer_1 (2B) ‖ Msg_Seq (2B) ‖ Frag_Index (1B) ‖
  11×0x00`. Używany do szyfrowania delty GPS oraz payloadu fragmentów tekstu.
* **`PublicCitizenKey`** — zaszyty w aplikacji, celowo *jawny* materiał klucza (nie jest
  sekretem). Uwierzytelnia i szyfruje zgłoszenia punktów/zagrożeń (`Status_Code 0x8–0xD`), więc
  **dowolne dwie instalacje StrayNet widzą nawzajem swoje zgłoszone punkty pomocy i zagrożenia,
  nawet bez wcześniejszego sparowania** — to jest zamierzone zachowanie (patrz sekcja 6.4).
* **`OfficialTextKey`** — podobnie jawny klucz, niosący opcjonalny tekst towarzyszący
  `OFFICIAL_CRYPTO` (format ramki nie ma miejsca na dowolny tekst alertu). Autentyczność alertu
  nie zależy od tego klucza — zapewnia ją wyłącznie prawdziwy podpis Ed25519 (sekcja 4.5); ten
  klucz tylko zapobiega odbiorowi nieczytelnego szumu przez obcą instalację.

### 4.5 Alerty oficjalne (Ed25519) i parowanie (X25519)
* `TrustedOfficialKeys`: para kluczy Ed25519; klucz publiczny jest jedynym realnym korzeniem
  zaufania dla `OFFICIAL_ALERT`/`OFFICIAL_CRYPTO`. Do demonstracji jurorom dołączony jest
  **wyłącznie demonstracyjny** seed klucza prywatnego używany przez panel „Symuluj alert
  oficjalny" w Ustawieniach — w realnym wdrożeniu ten klucz należałby do sztabu kryzysowego i
  nigdy nie trafiłby do APK.
* `Ed25519Util` — czysta implementacja Java (`net.i2p.crypto.eddsa`), bo platformowe Ed25519
  wymaga API 33+, a `minSdk = 26`.
* `X25519Util` — Diffie-Hellman (czysty Java/BouncyCastle, platformowe API 31+ też za wysokie)
  do funkcji „wyślij prywatnie": każda para sparowanych urządzeń ma dodatkowy, niezależny od
  `K_rodzina` klucz DM, więc **nawet inny członek tej samej rodziny, znający `K_rodzina`, nie
  odczyta prywatnej wiadomości między dwiema konkretnymi osobami**. `DirectMessageKeyMaterial`
  wyprowadza `dm-auth`/`dm-enc` z HKDF nad wspólnym sekretem X25519.

### 4.6 Parowanie i QR
* `QrPairingUri`: `straynet://pair?k=<32 hex K_rodzina>&id=<4 hex Signer1>&name=<urlencoded>&dm=<64 hex klucz publiczny X25519, opcjonalnie>`.
* Zeskanowanie kodu QR drugiej osoby natychmiast: (a) zapisuje ją w lokalnej bazie `FamilyMemberEntity`
  z jej `Signer_1`, nazwą i (jeśli obecny) kluczem DM, (b) wysyła ramkę `PAIR_HELLO`
  potwierdzającą parowanie w eter.
* **Tylko sparowani ze sobą ludzie** (czyli mający wspólny `K_rodzina` z parowania) mogą wysyłać
  i odbierać statusy ludzkie oraz wiadomości grupowe/prywatne między sobą. Zgłaszanie punktów
  pomocy działa niezależnie od parowania (sekcja 4.4/6.4). Próba wysłania statusu/wiadomości przy
  zerowej liczbie sparowanych kontaktów jest blokowana w UI z czytelnym komunikatem („Brak
  sparowanych osób — zeskanuj kod QR kogoś z rodziny") zamiast cichego nadawania donikąd.

### 4.7 PIN i Duress PIN
* Ustawiany w Ustawieniach PIN (do odblokowania „bezpiecznego" trybu) oraz osobny **Duress PIN**
  (PIN pod przymusem).
* `DuressPin`: wpisanie PIN-u **odwróconego** (cyfry w odwrotnej kolejności) wygląda dla
  obserwatora identycznie jak normalne odblokowanie, ale po cichu wysyła `SOS_UWIEZIONY` w tle.
  Wpisanie dowolnego innego, błędnego ciągu (ani prawdziwego PIN-u, ani jego odwrotności) jest
  po prostu odrzucane — nic się nie wysyła i nic się nie odblokowuje. Oba PIN-y są trzymane
  lokalnie (DataStore, poza zakresem tego dokumentu jest ich dodatkowe hashowanie — TODO
  wzmocnienia bezpieczeństwa na później).

---

## 5. Mesh Relay i niezawodność dostarczania

### 5.1 Przekazywanie dalej (relay)
* `SeenCache`: pamięć LRU na 1024 wpisy, klucz = `(Signer_1, Msg_Seq, Packet_Mode, Status_Code)`
  dla statusów lub `(Signer_1, Msg_Seq, Frag_Index)` dla fragmentów — **celowo niezależny** od
  zmiennych pól `Hop_Count`/`TTL`, więc ta sama logiczna wiadomość nie jest przekazywana w kółko.
* `MeshRelay.process()`: dekoduje ramkę → sprawdza magic/CRC → odrzuca już widziane (`SeenCache`)
  → jeśli przekaźnik jest włączony w Ustawieniach i `TTL > 1` i `Hop_Count < 15` →
  **inkrementuje wyłącznie `Hop_Count`** (reszta bajtów 0–20 nietknięta, przeliczany jest tylko
  bajt CRC) → retransmituje z losowym jitterem 50–250 ms, żeby uniknąć kolizji radiowych przy
  wielu urządzeniach odbijających tę samą ramkę naraz.
* Przekaźnik **nigdy nie modyfikuje pola `Location`** — relay nie podstawia swojego własnego
  `Anchor_Hash`/pozycji do cudzej ramki, bo unieważniłoby to `Auth_Tag` oryginalnego nadawcy na
  każdym kolejnym skoku. Liczba skoków (`Hop_Count`, widoczna w UI jako „maks. N skoków" przy
  zagregowanych punktach) pokazuje więc, przez ile urządzeń realnie przeszła dana wiadomość —
  to jest też odpowiedź na pytanie „co znaczą węzły w pobliżu": to inne telefony StrayNet
  widoczne bezpośrednio w zasięgu BLE (0 skoków), odróżnione od wiadomości, które dotarły przez
  pośredników (`Hop_Count ≥ 1`).

### 5.2 Potwierdzanie odbioru (Reverse-ACK) i ponawianie wysyłki
* Każdy status ludzki i każda wiadomość tekstowa wysyłana do sparowanej rodziny uruchamia
  **kampanię ponawiania**: ramka jest nadawana ponownie co 15 s (`STATUS_RETRY_INTERVAL_MS` /
  `TEXT_RETRY_INTERVAL_MS`), maksymalnie 5 razy (`MAX_SEND_ATTEMPTS`), **dopóki nie nadejdzie
  `ACK_ODEBRANO` od adresata** (dla statusu: od każdego aktualnie sparowanego członka rodziny —
  dla wiadomości bez konkretnego adresata: od pierwszej osoby, która potwierdzi). Pasek postępu
  w UI pokazuje „X/Y odebrało" w trakcie kampanii i ostrzeżenie, jeśli po 5 próbach ktoś dalej
  nie potwierdził.
* `ACK_ODEBRANO` reużywa pole `Msg_Seq` jako `Target_Msg_Seq` (numer potwierdzanej wiadomości) i
  jest liczony/weryfikowany **inną** funkcją HMAC niż zwykłe statusy (sekcja 4.3) — każda ramka
  otrzymana z `Status_Code = ACK_ODEBRANO` jest więc jawnie widoczna w UI jako potwierdzenie, a
  nie kolejna wiadomość statusu.
* Każdy odbiorca automatycznie generuje i wysyła `ACK_ODEBRANO` dla każdej poprawnie
  zweryfikowanej, nowej (niewidzianej wcześniej) ramki statusu/tekstu — także gdy sam jest tylko
  pośrednikiem w mesh, a nie finalnym adresatem, dzięki czemu nadawca widzi potwierdzenie nawet
  bez bezpośredniego zasięgu radiowego do adresata.
* Zgłoszenia punktów/zagrożeń (`0x8`–`0xD`) **nie** uruchamiają kampanii ponawiania — są
  nadawane raz i polegają na naturalnym powielaniu przez wielu świadków oraz relay; ich
  „żywotność" reguluje `TTL` i okresowe czyszczenie wygasłych wpisów (`POINT_EXPIRY_CHECK_INTERVAL_MS`,
  co 60 s).

### 5.3 Sygnał obecności (heartbeat) dla Radaru SAR
* Niezależnie od kampanii ponawiania, każde urządzenie retransmituje swój ostatni status jako
  czysty sygnał obecności co `PRESENCE_HEARTBEAT_INTERVAL_MS` = **90 s**, żeby Radar SAR i licznik
  Geigera na ekranie drugiej osoby miały świeże `RSSI` do pomiaru nawet wtedy, gdy nic się
  realnie nie zmieniło w statusie danej osoby.
* Jeśli od danego sparowanego kontaktu nie przyjdzie żaden sygnał (heartbeat ani ACK) przez
  dłuższy czas, Radar SAR dla tej osoby oznacza ją jako „poza zasięgiem" i wygasza animację siły
  sygnału zamiast pokazywać ostatnią, nieaktualną wartość `RSSI` jako wciąż żywą.

---

## 6. Lokalizacja i Punkty Zainteresowania

### 6.1 Tryb Anchor (domyślny, zero-GPS)
* `Status_Code`-niezależne pole `Location` w trybie `STATUS_ANCHOR` to `uint32` hash znanego
  węzła offline (np. szpital, schron) — `AnchorRepository`/`AnchorEntity` (Room) trzyma mapowanie
  hash → czytelna nazwa.
* **Ograniczenie architektoniczne, jawnie przyznane:** realna, automatyczna detekcja „minięcia"
  fizycznego węzła wymagałaby sprzętowych beaconów (np. ESP32 nadających stały identyfikator) —
  poza zakresem aplikacji samego telefonu. Dlatego panel demo ma przycisk „Symuluj minięcie węzła
  „Schron Politechnika"", który ręcznie stempluje `Anchor_Hash` tak, jakby telefon faktycznie
  przeszedł obok prawdziwego beacona — to jest zamierzona symulacja na potrzeby pokazu, nie
  ukryty błąd.

### 6.2 Tryb GPS (opcjonalny)
* Włączany wyłącznie ręcznie w Ustawieniach (`GPS opt-in`); dopóki wyłączony, `GpsLocationProvider`
  **nigdy nie jest odpytywany** — zgodnie z obietnicą Zero-GPS-by-default.
* Po włączeniu: `GpsLocationCodec` koduje różnicę współrzędnych względem stałego punktu
  referencyjnego (domyślnie Warszawa, 52.2297°N 21.0122°E) jako dwie liczby `int16`
  (rozdzielczość ok. 1,5 m/jednostkę, zasięg ok. 100 km), które są dodatkowo szyfrowane AES-CTR
  (sekcja 4.4) do 4-bajtowego pola `Location`.
* **Wymagane uprawnienie `ACCESS_FINE_LOCATION`**; jego brak lub odmowa systemowa powoduje
  cichy powrót `null` z `GpsLocationProvider` — ekran Ustawień pokazuje w takim wypadku jawny
  komunikat „Brak uprawnienia do lokalizacji" zamiast po prostu nie wyświetlać współrzędnych bez
  wyjaśnienia.
* Odebrana i rozszyfrowana pozycja GPS jest pokazywana na ekranie głównym przy kafelku danej
  osoby oraz na liście punktów (sekcja 6.4) w postaci `szer., dł. (GPS)`.

### 6.3 Radar SAR i szacowanie odległości
* `RSSI` ze skanu BLE jest wygładzany filtrem Kalmana 1D (`KalmanFilter1D`) zamiast surowego,
  skaczącego odczytu, i przeliczany na przybliżony dystans w metrach standardowym modelem
  propagacji ścieżki.
* Animowany okrąg siły sygnału + generator dźwięku/wibracji licznika Geigera przyspiesza wraz ze
  wzrostem `RSSI`; ekran jest podwieszony pod konkretnego, wybranego z Dashboardu członka rodziny
  (`SarRadarRoute.routeFor(signer1)`), więc radar zawsze dotyczy jednej, jawnie wybranej osoby, a
  nie anonimowego „najbliższego sygnału".
* Gdy heartbeat danej osoby (sekcja 5.3) nie dociera przez dłuższy czas, radar tej osoby gaśnie —
  patrz 5.3.

### 6.4 Zgłoszenia punktów i zagrożeń — widoczność i agregacja
* Zgłoszenie punktu (`PUNKT_WODA`, `PUNKT_PRAD_LADOWANIE`, `PUNKT_MEDYCZNY`, `SCHRON_OTWARTY`,
  `DROGA_ZABLOKOWANA`, `STREFA_NIEBEZPIECZNA`) jest szyfrowane/uwierzytelniane jawnym kluczem
  `PublicCitizenKey` (sekcja 4.4), więc **widzi je i może na nie reagować każda instalacja
  StrayNet w zasięgu mesh, niezależnie od tego, czy jej właściciel jest sparowany z
  zgłaszającym.** Innymi słowy: jeśli jedna osoba oznaczy schron, a druga strefę niebezpieczną w
  tym samym obszarze bez wcześniejszego parowania, **obie powinny zobaczyć zgłoszenie tej
  drugiej** — to jest zamierzone zachowanie tej warstwy.
* **Usuwanie własnego zgłoszenia:** przycisk „Usuń moje" jest widoczny tylko przy zgłoszeniach
  danego urządzenia (`reporterSigner1 == mój Signer_1`) i wysyła ramkę unieważniającą dla tego
  konkretnego wpisu, która propaguje się tym samym mechanizmem mesh co samo zgłoszenie — więc po
  pewnym czasie (czas dotarcia przez mesh) znika też z list innych urządzeń, nie tylko lokalnie.
  **Nie da się** usunąć cudzego zgłoszenia — tylko autor danego wpisu widzi przy nim przycisk
  usuwania; cudze wpisy znikają wyłącznie przez naturalne wygaśnięcie `TTL`.
* **Agregacja:** wiele zgłoszeń tego samego miejsca (np. ten sam schron zgłoszony przez kilka
  osób, albo to samo miejsce zgłoszone kilka razy przez jedną osobę idącą po okolicy) jest grupowane
  w jedną kartę zamiast tworzyć duplikaty. Dla trybu Anchor grupowanie jest dokładne (ten sam
  hash = ten sam punkt). Dla trybu GPS zgłoszenia są grupowane do siatki **ok. 110 m** (`0.001°`)
  — na tyle szeroko, żeby zwykły szum GPS i przejście kilku kroków między dwoma zgłoszeniami tego
  samego miejsca nie tworzyło sztucznie drugiej karty. Karta pokazuje liczbę zgłaszających, czy
  jest wśród nich „Ty", wiek najświeższego zgłoszenia, maksymalną liczbę skoków, przez które
  dotarło (patrz 5.1), i czas do automatycznego wygaśnięcia.

### 6.5 Alerty oficjalne (`OFFICIAL_ALERT`)
* Treść tekstowa alertu (np. instrukcje sztabu kryzysowego) jest przenoszona osobno przez
  Karuzelę Fragmentów zaszyfrowaną `OfficialTextKey` (sekcja 3.3/4.4) — sam alert bez treści
  (goły nagłówek `OFFICIAL_CRYPTO`) nie jest sam w sobie użyteczny i UI czeka na dotarcie
  towarzyszących fragmentów tekstu, zanim pokaże pełną kartę z zieloną odznaką
  „ZWERYFIKOWANO: SZTAB KRYZYSOWY".
* Weryfikacja odbywa się przez prawdziwy podpis Ed25519 (sekcja 4.5) nad payloadem — odznaka
  weryfikacji pojawia się tylko wtedy, gdy podpis faktycznie się zgadza z kluczem publicznym
  `TrustedOfficialKeys`, nie na podstawie samego faktu odebrania ramki tego typu.
* Alert oficjalny propaguje się przez mesh relay dokładnie tak samo jak każda inna ramka (sekcja
  5.1) — wystarczy, że dociera do jednego urządzenia w zasięgu, a stamtąd rozchodzi się dalej do
  wszystkich pozostałych, łącznie z telefonami niesparowanymi (bo klucz weryfikujący jest
  publiczny z definicji, tak jak prawdziwy klucz publiczny sztabu kryzysowego).

---

## 7. Tryby awaryjne, dostępność i powiadomienia

### 7.1 Tryb `<20% Survival Listener`
* Aktywowany automatycznie, gdy realny odczyt baterii (`BatteryManager`) spadnie poniżej 20%,
  albo ręcznie przełącznikiem demo „Wymuś baterię 18%" w panelu symulacji.
* W tym trybie **rutynowe** nadawanie BLE (ponawianie kampanii, przekazywanie dalej w mesh) jest
  całkowicie wyłączone, żeby oszczędzać baterię na dłuższy czas nasłuchu — **ale** dokładnie
  jedno zdarzenie wciąż przebija blokadę: wysłanie statusu z flagą `Crit_SOS` (czyli
  `SOS_UWIEZIONY`/`SOS_RANNY`). To kosztuje jedno, pojedyncze nadanie, nie uruchamia pętli
  ponawiania ani przekazywania — więc tryb survival nie odcina całkowicie możliwości wezwania
  pomocy, tylko eliminuje energochłonne powtórzenia nieistotne w sytuacji krytycznie niskiej
  baterii.
* Odbiór (RX) w tym trybie przechodzi na cykl pracy **2 s nasłuchu / 60 s uśpienia** zamiast
  ciągłego skanowania — kosztem opóźnienia w odbiorze (do ok. minuty), ale z dużą oszczędnością
  energii.

### 7.2 Tryb Zero-Sight (dostępność)
* Polskie TTS ogłasza każdą przychodzącą, zweryfikowaną wiadomość/status na głos.
* Potrójne szybkie naciśnięcie przycisku zmniejszania głośności (w ciągu 2 s) wysyła status
  `BEZPIECZNY` bez patrzenia na ekran.
* Przytrzymanie przycisku zmniejszania głośności przez 3 s wysyła `SOS_UWIEZIONY`, dodatkowo
  potwierdzane wzorem wibracji alfabetu Morse'a (`MorseVibration`), żeby osoba niewidoma miała
  fizyczne potwierdzenie wysłania bez dźwięku.
* **Instrukcja obsługi trybu bezwzrokowego jest wyświetlana wprost w ekranie Ustawień**, w sekcji
  przełącznika Zero-Sight, opisując oba gesty głośności i ich skutki, zanim użytkownik włączy
  tryb.

### 7.3 Tryby powiadomień
`NotificationMode`: `ALL` (wszystko), `FAMILY_AND_OFFICIAL` (domyślny — tylko sparowana rodzina i
zweryfikowane alerty oficjalne), `SILENT` (brak powiadomień push, dane i tak trafiają do bazy i są
widoczne po wejściu do aplikacji). Wybór trybu filtruje wyłącznie **powiadomienia systemowe**
(push), nie samo przyjmowanie/przechowywanie ramek w mesh — telefon nadal przekazuje dalej i
zapisuje wszystko zgodnie z ustawieniami przekaźnika niezależnie od trybu powiadomień.

### 7.4 Tarcza w tle (Foreground Service)
`ShieldForegroundService` utrzymuje skan/advertising BLE aktywny, gdy aplikacja jest w tle, z
trwałym powiadomieniem („Tarcza aktywna"). Przełącznik „Tarcza" w Ustawieniach realnie
uruchamia/zatrzymuje tę usługę (`setShieldEnabled`) — wyłączenie przełącznika faktycznie zatrzymuje
nasłuch/nadawanie w tle, a nie tylko ukrywa je z UI.

---

## 8. Architektura aplikacji i ekrany

Wzorzec: **MVVM + Repository + Room** (trwałość lokalna), `DataStore` (ustawienia/flagi), moduł
`protocol-core` całkowicie oddzielony od Androida (ramki/kryptografia/mesh testowalne w czystym
JVM).

1. **Ekran Rodziny (`DashboardScreen`, zakładka „Rodzina")** — pasek statusu Tarczy, kafelki
   statusu każdego sparowanego członka rodziny (z ostatnią znaną lokalizacją, jeśli dostępna, i
   przyciskiem wejścia w jego Radar SAR), szybkie przyciski statusu (`BEZPIECZNY`, `SOS` itd.) z
   paskiem postępu kampanii ACK, oraz szybka skrzynka nadawcza krótkiej wiadomości tekstowej
   (Karuzela Fragmentów 22B).
2. **Ekran Parowania (`PairingScreen`, zakładka „Parowanie")** — zakładka „Mój kod QR" (generuje
   QR z `straynet://pair?...` przez ZXing) oraz „Skanuj kod bliskiego" (CameraX + ML Kit/ZXing;
   skanowanie orientowane **pionowo**, dopasowane do trzymania telefonu jak normalnie w ręku).
   Zeskanowanie natychmiast dodaje osobę do bazy i wysyła `PAIR_HELLO`.
3. **Ekran Wiadomości (`MessagesScreen`, zakładka „Wiadomości")** — dedykowana, przewijalna lista
   konwersacji z możliwością przełączania wątku: `null` = wspólny czat grupowy (klucz rodzinny),
   albo wątek prywatny z konkretną sparowaną osobą (widoczny tylko dla kontaktów, z którymi
   wymieniono klucz DM przy parowaniu — sekcja 4.5/4.6). Każda wiadomość pokazuje nadawcę i status
   dostarczenia (oczekuje / potwierdzona przez ACK).
4. **Ekran Komunikatów i Okolicy (`AlertsAndPointsScreen`, zakładka „Alerty")** — zweryfikowane
   komunikaty służb (zielona odznaka „ZWERYFIKOWANO: SZTAB KRYZYSOWY", pełna treść widoczna po
   dotarciu towarzyszących fragmentów tekstu) oraz zagregowane zgłoszenia punktów/zagrożeń (sekcja
   6.4) z przyciskiem zgłoszenia nowego punktu jednym kliknięciem i przyciskiem „Usuń moje" przy
   własnych zgłoszeniach.
5. **Ekran Radaru SAR (`SarRadarScreen`)** — pełnoekranowy radar zbliżeniowy dla jednej, wybranej
   z Dashboardu osoby: animowany okrąg siły sygnału `RSSI`, wygładzony odczyt w `dBm`, szacowany
   dystans w metrach, generator dźwięku i wibracji licznika Geigera; wygasza się automatycznie,
   gdy sygnał danej osoby (heartbeat) nie dociera przez dłuższy czas (sekcja 5.3/6.3).
6. **Ekran Mostu Krótkofalówkowego (`WalkieTalkieBridgeScreen`, zakładka „Krótkofalówka")** —
   przycisk „Nadaj ostatni pakiet dźwiękiem (FSK)" (odtwarza ~1,5-sekundowy sygnał przez głośnik,
   blokując UI do zakończenia odtwarzania, żeby komunikat o powodzeniu był prawdziwy) oraz
   „Nasłuchuj z krótkofalówki" (dekoduje dźwięk z mikrofonu i wrzuca sklejoną ramkę do mesh, z
   obsługą częściowych odczytów mikrofonu i błędnego CRC bez zawieszenia nasłuchu).
7. **Ustawienia i Panel Demo (`SettingsAndDemoScreen`, zakładka „Ustawienia")**:
   * Przełącznik Tarczy w tle (realnie start/stop `ShieldForegroundService`), przełącznik
     przekaźnika mesh, przełącznik opcjonalnego GPS, przełącznik mostu internetowego
     Zero-Knowledge, wybór trybu powiadomień (`ALL`/`FAMILY_AND_OFFICIAL`/`SILENT`).
   * Ustawienia PIN / Duress PIN, tryb bezwzrokowy (TTS + przyciski głośności) z wbudowaną
     instrukcją obsługi.
   * Sekcja *O aplikacji / Perspektywy rozwoju (Węzły solarne ESP32 Wi-Fi SSID)* z ukrytym
     wyzwalaczem `M.E.O.W. Protocol`.
   * **Panel Symulacji na Demo (Live Jury Demo Controls):**
     * *Symuluj minięcie węzła „Schron Politechnika"* — stempluje `Anchor_Hash`, tak jakby
       telefon faktycznie minął prawdziwy beacon offline (sekcja 6.1).
     * *Wstrzyknij sfałszowany pakiet* — testuje odrzucenie błędnego HMAC/podpisu; licznik
       „Zablokowane fake pakiety" w UI rośnie dokładnie wtedy, gdy ramka zostaje odrzucona na
       etapie weryfikacji kryptograficznej, więc pokazuje realną pracę warstwy bezpieczeństwa, a
       nie samo kliknięcie przycisku.
     * *Wymuś baterię 18%* — aktywacja trybu `<20% Survival Listener` (sekcja 7.1) niezależnie od
       rzeczywistego stanu baterii, do pokazu na scenie.

---

## 9. Znane ograniczenia (jawnie, dla jury i przyszłego rozwoju)

* **Brak serwera mostu internetowego** — interfejs i wykrywanie łączności gotowe, implementacja
  transportu to świadomy `TODO` (sekcja 2.4).
* **Detekcja węzłów Anchor jest symulowana w aplikacji** — realna detekcja wymaga sprzętowych
  beaconów ESP32, poza zakresem samej aplikacji telefonu (sekcja 6.1).
* **FSK/akustyczny modem to „działa w dobrych warunkach" pierwsze podejście** — stały zegar
  bitowy i proste blokowanie się na preambule, bez AGC i zaawansowanej regeneracji zegara;
  wrażliwy na hałas otoczenia i jakość głośnika/mikrofonu użytych urządzeń.
* **PIN-y trzymane w DataStore bez dodatkowego hashowania** — wystarczające na potrzeby demo,
  wymagałoby wzmocnienia przed realnym wdrożeniem.
