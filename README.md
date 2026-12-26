# AvioDex — Receptor ADS-B (1090 MHz) para Heltec WiFi LoRa 32 V3 + App Android

Fork de [`antirez/sx1262-adsb`](https://github.com/antirez/sx1262-adsb) que adapta el receptor pasivo **ADS-B 1090 MHz** sobre **Semtech SX1262** a la placa **Heltec WiFi LoRa 32 V3** (`adsb_heltec_v3/`) e incorpora la aplicación Android **AvioDex v2.3.0** (`aviodex_android/`) con mapa vectorial offline, radar polar, Pokédex de aviones 2026, medallas, rankings y exportación de cartas coleccionables.

> El firmware original para LilyGO T-Echo / T3-S3 (`firmware/`, `techo/`, `main/`, `models/`) y las herramientas de prueba (`host/`) se mantienen intactos del repositorio original.

---

## 1. Firmware Heltec WiFi LoRa 32 V3 (`adsb_heltec_v3/`)

Utiliza el modo de escaneo espectral del **SX1262** para muestrear RSSI en **1090 MHz** a ~1,333 MSPS (`0,75 µs` por muestra) y decodificar tramas Mode-S / ADS-B (`DF17` y `DF11`) sin modificaciones de hardware.

### Mapa de pines (Heltec V3)

| Periférico | Función | GPIO ESP32-S3 | Notas |
| :--- | :--- | :---: | :--- |
| **SX1262** | SPI CS / NSS | `8` | Bus SPI2 @ 8 MHz |
| **SX1262** | SPI SCK / MOSI / MISO | `9` / `10` / `11` | |
| **SX1262** | RESET / BUSY / DIO1 | `12` / `13` / `14` | TCXO DIO3 a **1,8 V** |
| **OLED SSD1306** | I2C SDA / SCL / RESET | `17` / `18` / `21` | `Vext` en `GPIO 36` (activo LOW) |
| **Botón usuario** | `PRG` | `0` | Menú, historial y *Deep Sleep* |
| **Batería** | `VBAT_ADC` / `ADC_CTRL` | `1` / `37` | Divisor 390 kΩ / 100 kΩ |
| **LED** | Indicador de captura | `35` | 1 destello conocido, 2 nuevo, 6 emergencia |
| **Consola USB** | CP2102 UART0 | `43` (TX) / `44` (RX) | `115200` baud |

### Funciones implementadas en el firmware

- **Indicador de batería (%)** en la barra superior de la OLED.
- **Auto-reposo de pantalla (30 s):** apaga la OLED y `Vext` manteniendo el SX1262 escuchando; despierta al instante al recibir una trama ADS-B o pulsar `PRG`.
- **Deep Sleep real:** desde el menú (`Enter sleep`, pulsación larga en `PRG`) o por serie (`sleep`), apagando radio, BLE y OLED; despierta con `PRG` o `RST`.
- **AvioDex en flash (`/log/dex.csv`):** registro persistente de aeronaves únicas por ICAO 24-bit.
- **BLE cifrado (`AvioDex-V3`):** LE Secure Connections + Bonding + MITM con **PIN aleatorio de 6 dígitos** generado por hardware y visible en la OLED al esperar conexión (desaparece al conectar).
- **Telemetría DF17 avanzada:** envío por BLE de posición CPR, altitud, velocidad, rumbo, **tasa vertical (`TC19`, fpm)** y **emergencias Squawk `7700`/`7600`/`7500` (`TC28`)** con aviso destacado `EMRG <squawk> <ICAO>` en la OLED.

### Compilación en Arduino IDE

1. Abre [`adsb_heltec_v3/adsb_heltec_v3.ino`](adsb_heltec_v3/adsb_heltec_v3.ino) en **Arduino IDE**.
2. Instala el paquete de placas **esp32 by Espressif Systems** (probado con `3.3.12`). No requiere librerías externas.
3. Selecciona **Heltec WiFi LoRa 32(V3)**, conecta tu placa por USB y pulsa **Subir**.

---

## 2. App Android AvioDex v2.3.0 (`aviodex_android/`)

- **Radar táctico (Mapa offline + Polar):**
  - Mapa vectorial offline (`map_vector.bin`) y vista Polar centrada en tu estación.
  - **Estelas de trayectoria coloreadas por altitud** (hasta 48 puntos), **rosa de cobertura real de antena en 360°** (36 sectores), etiquetas configurables (`Std`, `Full`, `Min`) con flechas `▲`/`▼` de ascenso/descenso y banner rojo prioritario para emergencias `7700`/`7600`/`7500`.
- **Pokédex 2026 y Watchlist (`★`):**
  - Base offline de **208.881 registros ICAO** (`aircraft_db.bin`) y catálogo de **114 modelos** con rarezas (`Común` a `Legendario`), siluetas vectoriales y fotos reales.
  - Botón `★ Watchlist` en cada modelo con filtro dedicado, anillo dorado en radar y notificación prioritaria.
- **Rango de Spotter, 20 Medallas y Rankings:**
  - 8 niveles de rango por XP, 20 medallas desbloqueables calculadas retroactivamente, cuadro de honor y Top 5 (distancia, altitud, velocidad, países y aerolíneas).
- **Cartas coleccionables PNG:**
  - Exportación de tarjetas `1080×1440` vía `FileProvider` (`exported="false"`) sin exponer coordenadas GPS ni de estación.
- **Privacidad y seguridad (OWASP MASVS):**
  - `BLUETOOTH_SCAN` con `neverForLocation`, `allowBackup="false"`, `usesCleartextTraffic="false"`, lista blanca HTTPS (`api.planespotters.net`, `hexdb.io`) y **puerta de red de un solo uso al arrancar** (`NetworkGate` descarga metadatos/fotos pendientes al abrir la app y cierra el acceso a red en `LOCKED_OFFLINE`).

### Compilación de la APK

- **Android Studio / Gradle:** abre `aviodex_android/` y ejecuta `gradle assembleDebug` o `gradle assembleRelease` (la firma Release lee opcionalmente un archivo local `keystore.properties` excluido de Git en `.gitignore`).
- **GitHub Actions:** el workflow [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml) compila automáticamente los APKs al hacer push en `aviodex_android/**`.

---

## Licencia

Al igual que el proyecto original [`antirez/sx1262-adsb`](https://github.com/antirez/sx1262-adsb), este proyecto se distribuye bajo la **Licencia MIT** (ver [`LICENSE`](LICENSE)). Los componentes de terceros incluidos en el firmware conservan sus propios avisos en [`firmware/NOTICES.txt`](firmware/NOTICES.txt).
