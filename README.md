# AvioDex — Receptor ADS-B (1090 MHz) para Heltec WiFi LoRa 32 V3 + App Android

Adapta el receptor pasivo **ADS-B 1090 MHz** sobre **Semtech SX1262** a la placa **Heltec WiFi LoRa 32 V3** (`adsb_heltec_v3/`) e incorpora la aplicación Android **AvioDex v2.7.2** (`aviodex_android/`) con mapa vectorial offline, radar polar azul de alto contraste, estelas siempre activas, **fotos exactas por matrícula/ICAO multi-fuente**, **rutas origen → destino estilo Flightradar** (resueltas incluso por ICAO antes de recibir callsign RF, también en etiquetas de Mapa/Polar y en la Carta PNG), modo híbrido **`En vivo / Offline`**, Pokédex de aviones 2026, **25 niveles y 56 medallas**, rankings ampliados, exportación de cartas coleccionables y **actualizaciones OTA automáticas en 1 toque dentro de la app**.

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

## 2. App Android AvioDex v2.8.0 (`aviodex_android/`)

- **Modo bilingüe instantáneo (`ES / EN` sin reinicio):**
  - Selector rápido **`ES` / `EN`** en la barra superior y selector **`Idioma / Language`** en **Récords → Perfil y Medallas** con cambio instantáneo en vivo (sin reiniciar la app ni cortar BLE) y persistencia en `station.json` (por defecto según idioma del sistema).
  - Traducción completa de todas las pantallas, diálogos, **25 niveles de spotter**, **56 medallas**, etiquetas de rareza, notificaciones, avisos y **Cartas Coleccionables PNG**.

- **Radar táctico (Mapa offline + Polar):**
  - Mapa vectorial offline (`map_vector.bin`) y vista Polar centrada en tu estación.
  - **Estelas de trayectoria coloreadas por altitud** (hasta 48 puntos), **rosa de cobertura real de antena en 360°** (36 sectores), etiquetas configurables (`Std`, `Full`, `Min`) con flechas `▲`/`▼` de ascenso/descenso y banner rojo prioritario para emergencias `7700`/`7600`/`7500`.
- **Pokédex 2026 y Watchlist (`★`):**
  - Base offline de **208.881 registros ICAO** (`aircraft_db.bin`) y catálogo de **114 modelos** con rarezas (`Común` a `Legendario`), siluetas vectoriales y fotos reales.
  - Botón `★ Watchlist` en cada modelo con filtro dedicado, anillo dorado en radar y notificación prioritaria.
- **Fotos exactas multi-fuente y rutas origen → destino:**
  - Cascada HTTPS automática por aeronave concreta (`Planespotters hex` → `Planespotters matrícula` → `ADSBdb / image.airport-data.com` → `airport-data.com`), con recarga real en caché, etiqueta clara `Genérica · <modelo>` si solo hay foto de referencia y botón **Actualizar foto y ruta** siempre disponible en la ficha.
  - Resolución automática de **origen → destino** por `callsign` (`api.adsbdb.com/v0/callsign/{CALLSIGN}` + respaldo `hexdb.io/api/v1/route/iata/{CALLSIGN}`), visible en tarjeta estilo Flightradar dentro de la ficha, en Radar, en Vivo/Pokédex, en etiquetas `Full` y en la Carta PNG.
- **Rango de Spotter (25 Niveles), 56 Medallas y Rankings:**
  - Conserva los **8 niveles y 20 medallas originales intactos** y amplía a **25 niveles** (hasta `200.000 XP`) y **56 medallas** filtrables por categoría (`Flota`, `Modelos`, `Radar`, `Rutas y Mundo`, `Especiales`) y estado, además de **Top 5 Rutas** y **Top 5 Aeropuertos**.
  - Notificación discreta agrupada al subir de nivel o desbloquear nuevas medallas.
- **Cartas coleccionables PNG:**
  - Exportación de tarjetas `1080×1440` vía `FileProvider` (`exported="false"`) con ruta origen-destino y sin exponer coordenadas GPS ni de estación.
- **Privacidad y seguridad (OWASP MASVS):**
  - `BLUETOOTH_SCAN` con `neverForLocation`, `allowBackup="false"`, `usesCleartextTraffic="false"`, **0 URLs `http://`**, **0 envío de coordenadas GPS/estación en red**, lista blanca HTTPS validada en **cada redirección** (`api.planespotters.net`, `*.plnspttrs.net`, `hexdb.io`, `api.adsbdb.com`, `*airport-data.com`) y selector persistente en la barra superior **`En vivo / Offline`**.

### Compilación de la APK y actualizaciones seguras (GitHub Releases + Obtainium)

- **Android Studio / Gradle:** abre `aviodex_android/` y ejecuta `gradle assembleDebug` o `gradle assembleRelease` (la firma Release lee opcionalmente un archivo local `keystore.properties` excluido de Git en `.gitignore`).
- **GitHub Actions (CI y Releases automáticas):**
  - El workflow [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml) compila Debug y Release en cada push en `aviodex_android/**`.
  - El workflow [`.github/workflows/release-apk.yml`](.github/workflows/release-apk.yml) publica una GitHub Release con `AvioDex-vX.Y.Z-release.apk` y `SHA256SUMS.txt` al subir un tag `v*.*.*`. Si configuras los 4 secretos opcionales del repositorio (`AVIODEX_KEYSTORE_BASE64`, `AVIODEX_STORE_PASSWORD`, `AVIODEX_KEY_ALIAS`, `AVIODEX_KEY_PASSWORD`), firma el APK automáticamente con la misma clave para actualizar encima sin perder datos.
- **Actualización OTA automática en 1 toque dentro de la app (endurecida):**
  - Al arrancar la app, `NetworkGate` comprueba una sola vez por HTTPS la última versión en `api.github.com/repos/ea1fwg-ast/Aviodex/releases/latest` antes de bloquear la red en `🔒 Offline`.
  - Cuando existe una versión superior, el banner superior muestra el botón **Actualizar**: al pulsarlo, la app descarga el APK firmado desde GitHub Releases (solo HTTPS y hosts autorizados en cada redirección, límite de 25 MB), verifica **obligatoriamente** el **SHA-256** (`digest` / `SHA256SUMS.txt`), el nombre de paquete, la protección anti-rollback (`versionCode`) y que la **firma digital coincida** con la app instalada antes de abrir el instalador nativo de Android (también compatible con **Obtainium** en `https://github.com/ea1fwg-ast/Aviodex`).

---

## 3. Cómo usar la app

1. **Enciende la Heltec V3 y lee el PIN BLE:** al arrancar con la antena conectada, la pantalla OLED muestra el código de emparejamiento `BLE PIN XXXXXX` (desaparece automáticamente en cuanto se conecta el móvil).
2. **Empareja desde AvioDex y fija tu estación:** abre la app en tu móvil Android, concede permisos de Bluetooth cercano y notificaciones y introduce el PIN de 6 dígitos al solicitarse el enlace seguro `AvioDex-V3`. En el primer arranque podrás elegir **Usar GPS del dispositivo** (fijado puntual offline, sin seguimiento continuo) o introducir tus coordenadas manualmente para centrar el radar y calcular distancias reales.
3. **Sincronización inicial única (`🔒 Offline`):** al abrir la app, `NetworkGate` se conecta una única vez por HTTPS (`api.planespotters.net` y `hexdb.io`) para descargar fotos y metadatos pendientes, y bloquea automáticamente el acceso a red durante el resto de la sesión (puedes lanzar una resincronización puntual desde el icono superior).
4. **Explora las 4 pestañas:**
   - **Radar:** alterna entre **Mapa** offline y **Polar** (25–200 km), activa **Estelas** por altitud, **Cobertura** 360° de tu antena o cambia el detalle de etiquetas (`Std`, `Full`, `Min`). Los avisos rojos superiores destacan emergencias `7700`/`7600`/`7500`.
   - **Vivo:** lista en tiempo real de las aeronaves recibidas con tasa de ascenso/descenso (`▲`/`▼`), distancia y expiración automática tras `90 s` sin tramas (ajustable entre `60s / 90s / 180s / 300s`), desapareciendo también del **Radar** pero conservándose en la **Pokédex**.
   - **Pokédex:** consulta los **114 modelos** (marca objetivos con `★ Watchlist`) o busca aviones concretos; desde cualquier ficha pulsa **Compartir carta AvioDex** para exportar una tarjeta PNG sin coordenadas privadas.
   - **Récords:** revisa tu **Rango de Spotter** (25 niveles) y **56 Medallas**, cambia el **Idioma (`ES · Español` / `EN · English`)**, ajusta las coordenadas de tu estación para medir distancias reales, reinicia la rosa de cobertura o consulta el **Hall de la Fama** y los **Top 5**.

---

## 4. Capturas de pantalla de la app (entorno simulado Android 15)

| Radar (Mapa offline + Estelas + 7700) | Radar Polar (Cobertura 360°) | Pokédex de Modelos (`★ Watchlist`) |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01_radar_mapa.png" width="240" alt="Radar Mapa AvioDex" /> | <img src="docs/screenshots/02_radar_polar.png" width="240" alt="Radar Polar AvioDex" /> | <img src="docs/screenshots/03_pokedex_modelos.png" width="240" alt="Pokédex Modelos AvioDex" /> |
| **Perfil y 20 Medallas** | **Hall de la Fama y Top 5** | **Carta Coleccionable PNG** |
| <img src="docs/screenshots/04_perfil_medallas.png" width="240" alt="Perfil y Medallas" /> | <img src="docs/screenshots/05_hall_of_fame.png" width="240" alt="Hall de la Fama" /> | <img src="docs/screenshots/06_collector_card.png" width="240" alt="Carta Coleccionable PNG" /> |

---

## 5. Créditos y desarrollo asistido por IA

- **Proyecto base:** [`antirez/sx1262-adsb`](https://github.com/antirez/sx1262-adsb), creado por **Salvatore Sanfilippo (`antirez`)**.
- **Adaptación Heltec V3, BLE y pruebas en hardware:** [`ea1fwg-ast`](https://github.com/ea1fwg-ast).
- **Desarrollo asistido por IA:** portado del firmware, arquitectura BLE segura, aplicación Android **AvioDex** y batería de pruebas realizados con **Antigravity** (asistente agéntico de IA de **Google DeepMind** impulsado por la familia de modelos **Gemini**).

---

## Licencia

Al igual que el proyecto original [`antirez/sx1262-adsb`](https://github.com/antirez/sx1262-adsb), este proyecto se distribuye bajo la **Licencia MIT** (ver [`LICENSE`](LICENSE)). Los componentes de terceros incluidos en el firmware conservan sus propios avisos en [`firmware/NOTICES.txt`](firmware/NOTICES.txt).
