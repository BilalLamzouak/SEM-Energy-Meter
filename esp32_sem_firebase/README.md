# ESP32 SEM Energy Meter (Firmware)

## Matériel et broches

- ACS712 30A n°1 : `GPIO 34`
- ACS712 30A n°2 : `GPIO 32`
- ACS712 30A n°3 : `GPIO 36`
- ZMPT101B : `GPIO 35`
- OLED SSD1306 SDA : `GPIO 21`
- OLED SSD1306 SCL : `GPIO 22`
- Adresse OLED : `0x3C` (`128×64` pixels)
- Relais zone 1 : `GPIO 25`
- Relais zone 2 : `GPIO 26`
- Relais zone 3 : `GPIO 27`

Chaque sortie analogique 5 V doit passer par un pont diviseur : `sortie capteur → 10 kΩ → GPIO ESP32 → 20 kΩ → GND`. Les masses des modules et de l'ESP32 doivent être communes.

## Logique relais & calibration

- Les relais sont configurés pour un câblage **NC (Normalement Fermé)** avec `RELAY_ACTIVE_LOW = false` et état initial `ON`.
- Lorsque le relais est coupé (`OFF`), le courant mesuré de la zone est forcé à `0 A` afin d'ignorer le bruit résiduel (EMI).
- Le seuil anti-bruit courant (`currentCutoffA = 0.90 A`) et le facteur tension (`zmptCalibration = 0.534`) peuvent être ajustés à distance depuis l'application Android via Firestore.

## Site web local

Après l'upload et la connexion Wi-Fi, ouvrez le **Moniteur série** à `115200` bauds. Le programme affiche par exemple `Local web page: http://192.168.1.50/`.

Connectez le téléphone au **même Wi-Fi**, puis ouvrez cette adresse dans un navigateur. La page locale s'actualise toutes les 2 secondes et fonctionne sans Internet.

## Avant l'upload

1. Copiez `secrets.example.h` vers `secrets.h`.
2. Remplacez les placeholders (`YOUR_WIFI_NAME`, `YOUR_WIFI_PASSWORD`, `YOUR_FIREBASE_*`) par vos propres identifiants locaux.
3. Dans Arduino IDE, installez **Adafruit SSD1306** et **Adafruit GFX Library**.
4. Choisissez la carte **ESP32 Dev Module** et le bon port série.
5. Laissez les charges débranchées pendant les 3 premières secondes de calibration (`autoZero`).

Le programme met à jour `meters/home_meter` toutes les **5 secondes**, lit la configuration/commandes toutes les **2 secondes**, et ajoute une mesure d'historique dans `meters/home_meter/readings` toutes les **60 secondes**.
