<div align="center">

<img src="assets/sem-energy-logo.png" alt="SEM Energy Meter Logo" width="140" />

# SEM Energy Meter

**Système IoT intelligent de mesure, suivi et contrôle de consommation électrique sur 3 zones**

[![English](https://img.shields.io/badge/Language-English-6E7781?style=flat-square)](README.md)
[![Français](https://img.shields.io/badge/Langue-Fran%C3%A7ais-0969DA?style=flat-square)](README.fr.md)

![ESP32](https://img.shields.io/badge/Hardware-ESP32-E7352C?style=for-the-badge&logo=espressif&logoColor=white)
![Arduino](https://img.shields.io/badge/Firmware-C%2B%2B%20%2F%20Arduino-00979D?style=for-the-badge&logo=arduino&logoColor=white)
![Android](https://img.shields.io/badge/App-Kotlin%20%2F%20Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Firebase](https://img.shields.io/badge/Backend-Firebase%20Firestore-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)
![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)

</div>

---

## Présentation

**SEM Energy Meter** est une solution complète de domotique et de gestion énergétique basée sur un microcontrôleur **ESP32**, **Firebase Firestore** et une application Android native (**Kotlin + Jetpack Compose**).

Elle permet de mesurer en temps réel la **tension**, le **courant**, la **puissance active** et l'**énergie cumulée (kWh)** de **3 zones indépendantes**, d'afficher les données sur un écran **OLED SSD1306** ainsi que sur une **page web locale autonome**, et de piloter les relais à distance depuis le smartphone.

---

## Architecture du système

```mermaid
flowchart LR
    subgraph Hardware["Installation électrique (3 zones)"]
        Z1["ACS712 30A (Zone 1)"]
        Z2["ACS712 30A (Zone 2)"]
        Z3["ACS712 30A (Zone 3)"]
        V["ZMPT101B (Tension AC)"]
        R["Module 3 Relais (NC)"]
    end

    subgraph MCU["ESP32"]
        FW["Firmware SEM Energy"]
        OLED["OLED SSD1306 128x64"]
        WEB["Serveur Web Local (HTTP)"]
    end

    subgraph Cloud["Firebase"]
        AUTH["Firebase Auth"]
        FS["Cloud Firestore"]
    end

    subgraph Mobile["Application Android"]
        APP["SEM Energy Meter (Compose)"]
    end

    Z1 & Z2 & Z3 & V -->|"Pont diviseur 10k / 20k"| FW
    FW --> R
    FW --> OLED
    FW --> WEB
    FW <-->|"REST API + TLS"| FS
    FW --> AUTH
    APP <-->|"Temps réel (Snapshot)"| FS
    APP --> AUTH
```

---

## Fonctionnalités principales

- **Mesure multi-zones en temps réel** : tension AC (`V`), courant (`A`), puissance (`W`) et énergie (`kWh`) sur 3 circuits distincts.
- **Écran OLED local (SSD1306 I2C)** : rotation automatique des pages (live, zones, énergie totale).
- **Serveur web local autonome** : tableau de bord accessible sur le même réseau Wi-Fi (`http://<IP-ESP32>/`), même sans accès Internet.
- **Application Android moderne (Kotlin + Jetpack Compose)** :
  - Authentification sécurisée (Firebase Authentication).
  - Suivi en temps réel et historique des 24 dernières mesures.
  - Commande **ON / OFF** instantanée des 3 relais avec mise à jour optimiste.
  - Personnalisation des noms des zones synchronisée avec l'OLED.
  - **Calibration à distance** : Tare (zéro), seuil anti-bruit courant (`cutoff_a`) et facteur tension (`voltage_calib`).
  - **Configuration Wi-Fi à distance** (SSID / mot de passe persistés en mémoire NVS).
  - **Réinitialisation à distance** du compteur d'énergie (`kWh`).
  - Mode sombre / clair et section *À propos du projet*.

---

## Matériel & brochage ESP32

| Composant | Rôle | Broche ESP32 | Remarque |
|---|---|---|---|
| **ACS712 30A n°1** | Courant Zone 1 | `GPIO 34` | ADC1 |
| **ACS712 30A n°2** | Courant Zone 2 | `GPIO 32` | ADC1 |
| **ACS712 30A n°3** | Courant Zone 3 | `GPIO 36` | ADC1 (VP) |
| **ZMPT101B** | Tension secteur AC | `GPIO 35` | ADC1 |
| **OLED SSD1306** | Affichage I2C `128×64` | `GPIO 21` (SDA) / `GPIO 22` (SCL) | Adresse `0x3C` |
| **Relais Zone 1** | Commande Zone 1 | `GPIO 25` | Mode NC (`RELAY_ACTIVE_LOW = false`) |
| **Relais Zone 2** | Commande Zone 2 | `GPIO 26` | Mode NC (`RELAY_ACTIVE_LOW = false`) |
| **Relais Zone 3** | Commande Zone 3 | `GPIO 27` | Mode NC (`RELAY_ACTIVE_LOW = false`) |

> [!CAUTION]
> **Sécurité électrique** : Le secteur 220–230 V AC est dangereux et potentiellement mortel.
> - Ne jamais câbler le secteur sur une breadboard.
> - Chaque sortie analogique **5 V** des capteurs doit impérativement passer par un **pont diviseur de tension** avant d'entrer sur un GPIO de l'ESP32 (`3.3 V` max) :
>   `OUT capteur → 10 kΩ → GPIO ESP32 → 20 kΩ → GND`
> - Toutes les masses (`GND`) basse tension doivent être communes.

---

## Structure du dépôt

```text
SEM-Energy-Meter/
├── android_app/                  # Application Android native (Kotlin + Compose)
│   ├── app/
│   │   ├── google-services.example.json
│   │   └── src/main/             # Code source, UI, repository Firebase, icônes
│   └── README.md
├── esp32_sem_firebase/           # Firmware ESP32 (Arduino C++)
│   ├── esp32_sem_firebase.ino
│   ├── secrets.example.h         # Modèle de configuration (sans identifiants réels)
│   └── README.md
├── docs/
│   ├── RESUME_PROJET_SEM.md      # Documentation technique synthétique
│   └── SEM-Energy-Meter-Guide.pdf
├── assets/
│   └── sem-energy-logo.png
├── firestore.rules               # Règles de sécurité Firestore (modèle)
├── .gitignore
├── LICENSE
└── README.md
```

---

## Démarrage rapide

### 1. Configuration Firebase
1. Créez un projet dans la [console Firebase](https://console.firebase.google.com/).
2. Activez **Authentication** (méthode *E-mail / Mot de passe*) et créez un compte pour l'ESP32 et un compte pour l'utilisateur mobile.
3. Créez une base **Cloud Firestore**.
4. Déployez les règles inspirées de `firestore.rules`.

#### Structure Firestore (`meters/home_meter`)
- **Mesures (écrites par l'ESP32 toutes les 5 s)** : `voltage`, `current1..3`, `power1..3`, `energy1_kwh..energy3_kwh`, `total_power`, `total_kwh`, `online`, `timestamp`.
- **Commandes & réglages (lus toutes les 2 s)** : `room1_name..room3_name`, `relay1..3`, `cutoff_a`, `voltage_calib`, `calibrate_zero`, `wifi_ssid`, `wifi_password`, `reset_energy`.
- **Historique (`meters/home_meter/readings`)** : instantané enregistré toutes les 60 s.

### 2. Firmware ESP32
1. Copiez `esp32_sem_firebase/secrets.example.h` vers `esp32_sem_firebase/secrets.h`.
2. Renseignez vos identifiants Wi-Fi et Firebase dans `secrets.h`.
3. Dans Arduino IDE, installez les bibliothèques **Adafruit SSD1306** et **Adafruit GFX Library**.
4. Sélectionnez la carte **ESP32 Dev Module** et téléversez `esp32_sem_firebase.ino`.
5. Ouvrez le moniteur série à `115200 bauds` pour récupérer l'adresse IP du tableau de bord web local.

### 3. Application Android
1. Copiez `android_app/app/google-services.example.json` vers `android_app/app/google-services.json` (ou téléchargez votre fichier depuis la console Firebase).
2. Ouvrez le dossier `android_app/` dans **Android Studio**.
3. Laissez Gradle synchroniser les dépendances, puis exécutez **Build > Build APK(s)**.

---

## Confidentialité & sécurité

Aucun identifiant personnel, mot de passe Wi-Fi, clé API Firebase, fichier `google-services.json`, `local.properties` ni binaire compilé (`.apk`, `.zip`) n'est inclus dans ce dépôt grâce au fichier `.gitignore`.

---

## Auteur

**Bilal Lamzaouak**  
Projet réalisé et développé par **Bilal Lamzaouak**.

## Licence

Ce projet est distribué sous licence **MIT**. Consultez le fichier [LICENSE](LICENSE) pour plus d'informations.
