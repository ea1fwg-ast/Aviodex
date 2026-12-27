# AvioDex — ADS-B Receiver (1090 MHz) for Heltec WiFi LoRa 32 V3 + Android App

AvioDex adapts the passive **1090 MHz ADS-B** receiver built on the **Semtech SX1262** transceiver to the **Heltec WiFi LoRa 32 V3** (`adsb_heltec_v3/`), paired with a dedicated Android companion app (**AvioDex**, `aviodex_android/`). The app combines an offline vector map, a high-contrast blue polar radar scope, multi-source aircraft photography, Flightradar-style origin → destination route resolution, a hybrid **Live / Offline** network gate, an aircraft Pokédex with spotter progression and rankings, collectible card export, and instant **English / Spanish** switching.

> The upstream LilyGO T-Echo / T3-S3 firmware (`firmware/`, `techo/`, `main/`, `models/`) and host verification tools (`host/`) remain intact from the original repository.

---

## Field-Tested Hardware (Heltec WiFi LoRa 32 V3 + Google Pixel 10)

The complete stack—SX1262 1090 MHz RF capture, encrypted BLE telemetry link, and the AvioDex Android app—has been field-tested on a **Heltec WiFi LoRa 32 V3** paired with a **Google Pixel 10**.

| Heltec WiFi LoRa 32 V3 (Portable Enclosure) | Live OLED Decoding (`LIVE · Battery % · Callsign / ICAO`) |
| :---: | :---: |
| <img src="docs/hardware/heltec_v3_enclosure.jpg" width="260" alt="Heltec WiFi LoRa 32 V3 portable ADS-B receiver" /> | <img src="docs/hardware/heltec_v3_oled_live.jpg" width="260" alt="Heltec V3 OLED displaying live ADS-B callsign and ICAO" /> |

---

## 1. Heltec WiFi LoRa 32 V3 Firmware (`adsb_heltec_v3/`)

Uses the **SX1262** spectral-scan mode to sample **1090 MHz** RSSI at ~1.333 MSPS (`0.75 µs` per sample) and decode Mode-S / ADS-B frames (`DF17` and `DF11`) with no hardware modifications.

### Pinout (Heltec V3)

| Peripheral | Function | ESP32-S3 GPIO | Notes |
| :--- | :--- | :---: | :--- |
| **SX1262** | SPI CS / NSS | `8` | SPI2 bus @ 8 MHz |
| **SX1262** | SPI SCK / MOSI / MISO | `9` / `10` / `11` | |
| **SX1262** | RESET / BUSY / DIO1 | `12` / `13` / `14` | DIO3 TCXO supply at **1.8 V** |
| **OLED SSD1306** | I2C SDA / SCL / RESET | `17` / `18` / `21` | `Vext` on `GPIO 36` (active LOW) |
| **User Button** | `PRG` | `0` | Menu navigation, history, and Deep Sleep |
| **Battery** | `VBAT_ADC` / `ADC_CTRL` | `1` / `37` | 390 kΩ / 100 kΩ voltage divider |
| **Status LED** | Capture indicator | `35` | 1 blink known, 2 new, 6 emergency |
| **USB Console** | CP2102 UART0 | `43` (TX) / `44` (RX) | `115200` baud |

### Firmware Features

- **Battery indicator (%)** in the OLED status bar.
- **Display auto-sleep (30 s):** turns off the OLED and `Vext` while keeping the SX1262 listening continuously; wakes immediately on any decoded ADS-B frame or `PRG` press.
- **True Deep Sleep:** triggered from the on-device menu (`Enter sleep`, long-press `PRG`) or serial console (`sleep`), shutting down radio, BLE, and OLED; wakes via `PRG` or `RST`.
- **On-flash AvioDex log (`/log/dex.csv`):** persistent record of unique aircraft by 24-bit ICAO address.
- **Encrypted BLE (`AvioDex-V3`):** LE Secure Connections with Bonding and MITM protection using a hardware-generated random **6-digit PIN** displayed on the OLED while waiting for pairing (clears automatically once connected).
- **Extended DF17 telemetry:** streams CPR position, altitude, ground speed, heading, **vertical rate (`TC19`, fpm)**, and **emergency Squawk `7700`/`7600`/`7500` (`TC28`)** alerts with a highlighted `EMRG <squawk> <ICAO>` banner on the OLED.

### Building in Arduino IDE

1. Open [`adsb_heltec_v3/adsb_heltec_v3.ino`](adsb_heltec_v3/adsb_heltec_v3.ino) in **Arduino IDE**.
2. Install the **esp32 by Espressif Systems** board package. No external third-party libraries are required.
3. Select **Heltec WiFi LoRa 32(V3)**, connect the board over USB, and click **Upload**.

---

## 2. AvioDex Android Companion App (`aviodex_android/`)

- **Tactical Radar (Offline Vector Map + Polar Scope):**
  - Bundled offline vector map (`map_vector.bin`) and high-contrast blue polar radar centered on your station (`25–200 km` range rings).
  - **Altitude-colored flight trails** (up to 48 track points), **360° real antenna coverage rose** (36 sectors), configurable label density (`Std`, `Full`, `Min`) with climb/descent arrows (`▲`/`▼`), and a high-priority red alert banner for emergency squawks (`7700`/`7600`/`7500`).
- **Live Feed:**
  - Real-time list of active aircraft with vertical rate, distance, and automatic expiration after a configurable inactivity timeout (`60s / 90s / 180s / 300s`). Expired targets clear from both **Live** and **Radar** while remaining logged in your **Pokédex**.
- **Aircraft Pokédex & Watchlist (`★`):**
  - Offline database of **208,881 ICAO registrations** (`aircraft_db.bin`) and a curated catalog of **114 aircraft models** with rarity tiers (`Common` to `Legendary`), vector silhouettes, and real aircraft photography.
  - Mark target aircraft types with `★ Watchlist` for dedicated filtering, golden radar rings, and priority notifications.
- **Multi-Source Aircraft Photos & Origin → Destination Routes:**
  - Automatic HTTPS waterfall lookup per individual airframe (`Planespotters hex` → `Planespotters registration` → `ADSBdb / image.airport-data.com` → `airport-data.com`), with cache refresh support, clear `Generic · <model>` attribution when only a reference model photo is available, and an on-demand **Refresh photo & route** button on every aircraft card.
  - Automatic **origin → destination** route resolution (`api.adsbdb.com` with `hexdb.io` fallback), shown in a Flightradar-style route card inside the detail sheet, on the Radar (`Full` labels), in Live/Pokédex rows, and on exported Collector Cards.
- **Spotter Progression (25 Levels), 56 Badges & Rankings:**
  - Earn XP across **25 spotter ranks** (up to `200,000 XP`) and unlock **56 badges** filterable by category (`Fleet`, `Models`, `Radar`, `Routes & World`, `Special`) and status, alongside a **Hall of Fame** and **Top 5** leaderboards (Distance, Altitude, Speed, Routes, Airports, Countries, Airlines).
- **Shareable Collector Cards:**
  - Export `1080×1440` PNG collector cards via a non-exported `FileProvider` showing aircraft photo, specs, rarity, and origin–destination route without exposing GPS or station coordinates.
- **Instant Bilingual UI (`ES` / `EN`):**
  - Switch seamlessly between **English** and **Spanish** at any time from the top-bar `EN / ES` pill or **Records → Profile & Badges** without restarting the app or interrupting the BLE stream. Language preference persists locally in `station.json`.
- **Privacy & Security (OWASP MASVS Hardened):**
  - `BLUETOOTH_SCAN` declared with `neverForLocation`, `allowBackup="false"`, `usesCleartextTraffic="false"`, **zero cleartext `http://` URLs**, **zero GPS or station coordinates transmitted over the network**, strict HTTPS redirect host allowlist (`api.planespotters.net`, `*.plnspttrs.net`, `hexdb.io`, `api.adsbdb.com`, `*airport-data.com`), and a persistent **Live / Offline** network toggle in the top bar.
  - Built-in GitHub Releases updater with automatic integrity verification, plus **Obtainium** compatibility.

---

## 3. Getting Started

1. **Power on the Heltec V3 and note the BLE PIN:** when booted with an antenna attached, the OLED displays a 6-digit `BLE PIN` while waiting to pair (automatically cleared once connected).
2. **Pair and set your station location:** open **AvioDex** on Android, grant nearby Bluetooth and notification permissions, and enter the 6-digit PIN when prompted for `AvioDex-V3`. On first launch, choose **Use device GPS** (one-time local fix, no continuous background tracking) or enter coordinates manually to center the radar and compute real distances.
3. **One-shot sync (`Offline` mode):** on startup, `NetworkGate` performs a single HTTPS pass to fetch pending photos, routes, and release metadata, then locks network access for the rest of the session (you can trigger a manual one-shot sync anytime from the top-right refresh button).
4. **Explore the four tabs:** **Radar** (Map/Polar, Routes, Coverage, Labels), **Live** (active traffic), **Pokédex** (114 models, Watchlist, full aircraft archive, Collector Card export), and **Records** (Profile, 56 Badges, `ES / EN` selector, Station coordinates, Hall of Fame, Top 5).

---

## 4. Real-World Captures (Heltec V3 + Google Pixel 10)

The captures below were recorded live on a **Google Pixel 10** connected over encrypted BLE to the **Heltec WiFi LoRa 32 V3** (shown with the Spanish UI; the app switches live between English and Spanish).

| Polar Radar & 360° Antenna Coverage | Live Traffic Feed (Routes & Photos) | Model Pokédex (`26 / 114`) |
| :---: | :---: | :---: |
| <img src="docs/screenshots/real/pixel10_01_polar_coverage.png" width="230" alt="Google Pixel 10 live Polar Radar and 360-degree coverage" /> | <img src="docs/screenshots/real/pixel10_02_live_feed.png" width="230" alt="Google Pixel 10 Live ADS-B aircraft feed" /> | <img src="docs/screenshots/real/pixel10_03_pokedex_models.png" width="230" alt="Google Pixel 10 Aircraft Model Pokédex" /> |
| **Captured Aircraft Archive (301 Aircraft)** | **Spotter Profile & Badges (`35 / 56`)** | **Hall of Fame & Top 5 Rankings** |
| <img src="docs/screenshots/real/pixel10_04_pokedex_aircraft.png" width="230" alt="Google Pixel 10 Captured Aircraft List" /> | <img src="docs/screenshots/real/pixel10_05_profile_badges.png" width="230" alt="Google Pixel 10 Spotter Profile and Badges" /> | <img src="docs/screenshots/real/pixel10_06_hall_of_fame.png" width="230" alt="Google Pixel 10 Hall of Fame and Top 5 Rankings" /> |

---

## 5. App Simulation Gallery (Android 15 — English UI)

Simulated Android 15 test runs demonstrating the English interface with synthetic ADS-B traffic, emergency squawk alert, and bilingual profile controls.

| Radar Map (Offline Vector Map + 7700 Alert) | Model Pokédex (English UI) | Spotter Profile, `ES / EN` Switcher & Badges |
| :---: | :---: | :---: |
| <img src="docs/screenshots/sim/sim_01_radar_map.png" width="230" alt="Android 15 simulation Radar Map in English" /> | <img src="docs/screenshots/sim/sim_02_pokedex_models.png" width="230" alt="Android 15 simulation Model Pokédex in English" /> | <img src="docs/screenshots/sim/sim_03_profile_badges.png" width="230" alt="Android 15 simulation Profile and Badges in English" /> |

---

## 6. Architecture, Building & Forking

### Heltec V3 Firmware (`adsb_heltec_v3/`)

- `adsb_heltec_v3.ino` & `app.c` — main loop, `PRG` button menu, 30 s display auto-sleep, and Deep Sleep lifecycle.
- `board_heltec_v3.h` — Heltec WiFi LoRa 32 V3 GPIO mapping and battery ADC divider configuration.
- `radio_esp.c` & `sampler.c` — SX1262 1090 MHz RSSI spectral-scan capture.
- `demod/`, `decoder.c` & `cpr.c` — Mode-S preamble detection, bit demodulation, DF17/DF11 decoding, and CPR position resolution.
- `ble_aviodex.cpp` — encrypted BLE GATT server (`AvioDex-V3`) streaming telemetry frames to the Android app.
- `display.c`, `aviodex.c` & `storage.c` — SSD1306 OLED UI and persistent flash logging (`/log/dex.csv`).

### Android App (`aviodex_android/app/src/main/java/com/aviodex/adsb/`)

- `ble/AvioDexBleService.kt` — foreground BLE service receiving and parsing telemetry from the Heltec V3.
- `data/AvioDexRepository.kt` & `OfflineAircraftDb.kt` — local state, station persistence (`station.json`), and offline 208,881-entry ICAO database lookup.
- `data/NetworkGate.kt` & `AircraftEnricher.kt` — controlled Live/Offline HTTPS photo and route enrichment.
- `ui/` (`RadarScreen.kt`, `ModelPokedexScreen.kt`, `RankingsScreen.kt`, `AppStrings.kt`) — Jetpack Compose screens, offline vector/polar radar rendering, and live `ES / EN` localization.

### Installation, Local Build & Forking

- **Install:** download the latest APK directly from **GitHub Releases** (the app checks for updates automatically, or track via **Obtainium** at `https://github.com/ea1fwg-ast/Aviodex`).
- **Build locally:** open `aviodex_android/` in Android Studio or run `gradle assembleDebug` / `gradle assembleRelease`.
- **Creating your own fork:** adapt `adsb_heltec_v3/board_heltec_v3.h` for custom ESP32-S3/SX1262 pinouts, update the GitHub repository target in `aviodex_android/app/src/main/java/com/aviodex/adsb/data/UpdateChecker.kt` if publishing releases under your own fork, and add or customize UI translations in `ui/AppStrings.kt`.

---

## 7. Credits & AI-Assisted Development

- **Upstream project:** [`antirez/sx1262-adsb`](https://github.com/antirez/sx1262-adsb), created by **Salvatore Sanfilippo (`antirez`)**.
- **Heltec V3 port, BLE integration, and field hardware testing:** [`ea1fwg-ast`](https://github.com/ea1fwg-ast).
- **AI-assisted development:** firmware porting, secure BLE architecture, **AvioDex** Android application, and end-to-end verification were built with **Antigravity** (agentic AI assistant by **Google DeepMind**, powered by the **Gemini** model family).

---

## License

Like the upstream [`antirez/sx1262-adsb`](https://github.com/antirez/sx1262-adsb) project, this repository is distributed under the **MIT License** (see [`LICENSE`](LICENSE)). Third-party firmware components retain their original notices in [`firmware/NOTICES.txt`](firmware/NOTICES.txt).
