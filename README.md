<div align="center">

<img src="assets/sem-energy-logo.png" alt="SEM Energy Meter Logo" width="140" />

# SEM Energy Meter

**Smart IoT Electricity Monitoring & Control System for 3 Independent Zones**

[![English](https://img.shields.io/badge/Language-English-0969DA?style=flat-square)](README.md)
[![Français](https://img.shields.io/badge/Langue-Fran%C3%A7ais-6E7781?style=flat-square)](README.fr.md)

![ESP32](https://img.shields.io/badge/Hardware-ESP32-E7352C?style=for-the-badge&logo=espressif&logoColor=white)
![Arduino](https://img.shields.io/badge/Firmware-C%2B%2B%20%2F%20Arduino-00979D?style=for-the-badge&logo=arduino&logoColor=white)
![Android](https://img.shields.io/badge/App-Kotlin%20%2F%20Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Firebase](https://img.shields.io/badge/Backend-Firebase%20Firestore-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)
![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)

</div>

---

## Overview

**SEM Energy Meter** is a complete IoT energy management solution built with an **ESP32** microcontroller, **Firebase Firestore**, and a native **Android** application (**Kotlin + Jetpack Compose**).

It measures real-time **voltage**, **current**, **active power**, and **cumulative energy (kWh)** across **3 independent zones**, displays live readings on a local **SSD1306 OLED** screen and an **embedded local web dashboard**, and lets you control zone relays remotely from your phone.

---

## System Architecture

```mermaid
flowchart LR
    subgraph Hardware["Electrical Setup (3 Zones)"]
        Z1["ACS712 30A (Zone 1)"]
        Z2["ACS712 30A (Zone 2)"]
        Z3["ACS712 30A (Zone 3)"]
        V["ZMPT101B (AC Voltage)"]
        R["3-Channel Relay Module (NC)"]
    end

    subgraph MCU["ESP32"]
        FW["SEM Energy Firmware"]
        OLED["SSD1306 OLED 128x64"]
        WEB["Local Web Server (HTTP)"]
    end

    subgraph Cloud["Firebase"]
        AUTH["Firebase Auth"]
        FS["Cloud Firestore"]
    end

    subgraph Mobile["Android App"]
        APP["SEM Energy Meter (Compose)"]
    end

    Z1 & Z2 & Z3 & V -->|"10k / 20k voltage divider"| FW
    FW --> R
    FW --> OLED
    FW --> WEB
    FW <-->|"REST API + TLS"| FS
    FW --> AUTH
    APP <-->|"Real-time Snapshot"| FS
    APP --> AUTH
```

---

## Key Features

- **Real-time multi-zone metering**: AC voltage (`V`), current (`A`), power (`W`), and cumulative energy (`kWh`) across 3 circuits.
- **Local OLED display (SSD1306 I2C)**: automatic page rotation (live metrics, zones, total energy).
- **Standalone local web dashboard**: accessible on the same Wi-Fi network (`http://<ESP32-IP>/`), even without Internet access.
- **Modern Android app (Kotlin + Jetpack Compose)**:
  - Secure login with Firebase Authentication.
  - Real-time monitoring and history of the last 24 readings.
  - Instant **ON / OFF** relay control with optimistic UI updates.
  - Custom zone naming synced directly to the OLED screen.
  - **Remote calibration**: zero/tare, current noise cutoff (`cutoff_a`), and voltage factor (`voltage_calib`).
  - **Remote Wi-Fi configuration** (SSID / password persisted in NVS flash).
  - **Remote energy reset** (`kWh` counter reset).
  - Light / dark theme and *About Project* section.

---

## Hardware & ESP32 Pinout

| Component | Purpose | ESP32 Pin | Notes |
|---|---|---|---|
| **ACS712 30A #1** | Zone 1 Current | `GPIO 34` | ADC1 |
| **ACS712 30A #2** | Zone 2 Current | `GPIO 32` | ADC1 |
| **ACS712 30A #3** | Zone 3 Current | `GPIO 36` | ADC1 (VP) |
| **ZMPT101B** | AC Mains Voltage | `GPIO 35` | ADC1 |
| **SSD1306 OLED** | `128×64` I2C Display | `GPIO 21` (SDA) / `GPIO 22` (SCL) | Address `0x3C` |
| **Relay Zone 1** | Zone 1 Control | `GPIO 25` | NC mode (`RELAY_ACTIVE_LOW = false`) |
| **Relay Zone 2** | Zone 2 Control | `GPIO 26` | NC mode (`RELAY_ACTIVE_LOW = false`) |
| **Relay Zone 3** | Zone 3 Control | `GPIO 27` | NC mode (`RELAY_ACTIVE_LOW = false`) |

> [!CAUTION]
> **Electrical Safety**: 220–230 V AC mains voltage is dangerous and potentially fatal.
> - Never wire mains voltage on a breadboard.
> - Every **5 V** analog sensor output must pass through a **voltage divider** before reaching an ESP32 GPIO (`3.3 V` max):
>   `Sensor OUT → 10 kΩ → ESP32 GPIO → 20 kΩ → GND`
> - All low-voltage grounds (`GND`) must be shared.

---

## Repository Structure

```text
SEM-Energy-Meter/
├── android_app/                  # Native Android app (Kotlin + Compose)
│   ├── app/
│   │   ├── google-services.example.json
│   │   └── src/main/             # Source code, UI, Firebase repository, icons
│   └── README.md
├── esp32_sem_firebase/           # ESP32 firmware (Arduino C++)
│   ├── esp32_sem_firebase.ino
│   ├── secrets.example.h         # Credentials template (no real secrets)
│   └── README.md
├── docs/
│   ├── RESUME_PROJET_SEM.md      # Technical summary (French)
│   └── SEM-Energy-Meter-Guide.pdf
├── assets/
│   └── sem-energy-logo.png
├── firestore.rules               # Sample Firestore security rules
├── .gitignore
├── LICENSE
├── README.md                     # English documentation
└── README.fr.md                  # French documentation
```

---

## Quick Start

### 1. Firebase Setup
1. Create a project in the [Firebase Console](https://console.firebase.google.com/).
2. Enable **Authentication** (*Email / Password*) and create accounts for the ESP32 and the mobile user.
3. Create a **Cloud Firestore** database.
4. Deploy rules based on `firestore.rules`.

#### Firestore Schema (`meters/home_meter`)
- **Measurements (written by ESP32 every 5 s)**: `voltage`, `current1..3`, `power1..3`, `energy1_kwh..energy3_kwh`, `total_power`, `total_kwh`, `online`, `timestamp`.
- **Commands & settings (read every 2 s)**: `room1_name..room3_name`, `relay1..3`, `cutoff_a`, `voltage_calib`, `calibrate_zero`, `wifi_ssid`, `wifi_password`, `reset_energy`.
- **History (`meters/home_meter/readings`)**: snapshot logged every 60 s.

### 2. ESP32 Firmware
1. Copy `esp32_sem_firebase/secrets.example.h` to `esp32_sem_firebase/secrets.h`.
2. Fill in your Wi-Fi and Firebase credentials inside `secrets.h`.
3. In Arduino IDE, install **Adafruit SSD1306** and **Adafruit GFX Library**.
4. Select board **ESP32 Dev Module** and upload `esp32_sem_firebase.ino`.
5. Open the Serial Monitor at `115200 baud` to find the local web dashboard IP address.

### 3. Android Application
1. Copy `android_app/app/google-services.example.json` to `android_app/app/google-services.json` (or download it from the Firebase Console).
2. Open the `android_app/` folder in **Android Studio**.
3. Wait for Gradle sync, then run **Build > Build APK(s)**.

---

## Privacy & Security

No personal credentials, Wi-Fi passwords, Firebase API keys, `google-services.json`, `local.properties`, or compiled binaries (`.apk`, `.zip`) are included in this repository thanks to `.gitignore`.

---

## Author

**Bilal Lamzaouak**  
Designed and developed by **Bilal Lamzaouak**.

## License

This project is licensed under the **MIT License**. See [LICENSE](LICENSE) for details.
