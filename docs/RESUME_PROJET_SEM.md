# Résumé — Projet SEM Energy Meter

## Objectif

Projet de mesure et suivi de consommation électrique avec :

- ESP32 ;
- 3 capteurs de courant ACS712 30 A ;
- 1 capteur de tension ZMPT101B ;
- écran OLED I2C SSD1306 128×64 ;
- 3 relais pour commander trois chambres/zones ;
- Firebase Firestore pour les données et les commandes ;
- application Android native `SEM Energy Meter` ;
- site web local servi par l’ESP32.

> Sécurité : le 220 V est dangereux. Ne jamais monter le secteur sur une breadboard. Faire raccorder les relais et le secteur par une personne qualifiée, avec boîtier isolé et protections adaptées.

---

## Branchement ESP32 final

| Élément | Sortie/module | ESP32 |
|---|---|---|
| ACS712 n°1 | OUT | GPIO 34 |
| ACS712 n°2 | OUT | GPIO 32 |
| ACS712 n°3 | OUT | GPIO 36 |
| ZMPT101B | OUT | GPIO 35 |
| OLED SSD1306 | SDA | GPIO 21 |
| OLED SSD1306 | SCL | GPIO 22 |
| Relais chambre 1 | IN1 | GPIO 25 |
| Relais chambre 2 | IN2 | GPIO 26 |
| Relais chambre 3 | IN3 | GPIO 27 |

- Tous les GND doivent être communs.
- Les sorties analogiques des modules alimentés en 5 V doivent être protégées avant les GPIO ESP32 : `OUT capteur → résistance 10 kΩ → GPIO`, puis `GPIO → résistance 20 kΩ → GND`.
- GPIO23 **n’est pas une entrée analogique** : il ne peut pas lire un ACS712.
- GPIO36 est une entrée ADC1 valable avec le Wi‑Fi. Il est parfois marqué `VP` sur certaines cartes.
- GPIO35 est utilisé pour le ZMPT101B.
- Les relais sont configurés `active LOW` dans le code. Au démarrage ils sont OFF.

---

## Code ESP32

Fichier principal :

`esp32_sem_firebase/esp32_sem_firebase.ino`

Fichiers de configuration :

- `esp32_sem_firebase/secrets.h` : vrai Wi‑Fi et identifiants Firebase locaux, ne pas partager.
- `esp32_sem_firebase/secrets.example.h` : modèle à copier.
- `esp32_sem_firebase/README.md` : instructions rapides.

Le code fait les choses suivantes :

1. calibre le bruit pendant environ 3 secondes au démarrage : laisser le secteur et les charges débranchés pendant ce temps ;
2. lit tension, courant, puissance et énergie pour les trois zones ;
3. affiche les pages de mesure sur l’OLED ;
4. envoie les données à Firestore ;
5. lit depuis Firestore les noms des chambres et l’état des relais ;
6. sert une page web locale avec les mesures en direct.

### Site web local ESP32

Après upload, ouvrir le **Moniteur série à 115200**. Le code écrit une adresse comme :

`Local web page: http://192.168.1.50/`

Relier le téléphone au même Wi‑Fi que l’ESP32 puis ouvrir cette adresse dans Chrome. La page montre :

- tension ;
- puissance totale ;
- énergie totale ;
- courant et puissance pour chaque chambre ;
- état des trois relais.

Elle s’actualise automatiquement toutes les deux secondes. Elle ne nécessite pas Internet, mais le routeur Wi‑Fi doit rester allumé.

### Compilation ESP32

Le code avec le site local a été compilé avec succès pour `ESP32 Dev Module`.

- Occupation programme : environ 85 %.
- RAM : environ 15 %.

Ne pas ajouter une grande bibliothèque ou de grandes pages web sans vérifier de nouveau la taille.

---

## Firebase

Projet Firebase : `<YOUR_FIREBASE_PROJECT_ID>`

Application Android Firebase : package `com.sem.energymeter`.

Firestore utilise le document :

`meters/home_meter`

### Champs de mesures envoyés par l’ESP32

- `voltage`
- `current1`, `current2`, `current3`
- `power1`, `power2`, `power3`
- `energy1_kwh`, `energy2_kwh`, `energy3_kwh`
- `total_power`, `total_kwh`
- `online`, `timestamp`

### Champs de commandes lus par l’ESP32

- `room1_name`, `room2_name`, `room3_name`
- `relay1`, `relay2`, `relay3`

L’application Android écrit ces champs ; l’ESP32 les relit environ toutes les deux secondes. Les données live sont mises à jour environ toutes les 5 secondes et l’historique est ajouté toutes les 60 secondes dans :

`meters/home_meter/readings`

Ne jamais mettre dans une discussion publique : mot de passe Wi‑Fi, mot de passe Firebase, jetons d’authentification ou le contenu de `secrets.h`.

---

## Application Android

Dossier du projet : `android_app`

APK debug généré :

`outputs/SEM-Energy-Meter-debug.apk`

Archive source :

`outputs/SEM-Energy-Meter-Android-source.zip`

Fonctions présentes :

- connexion Firebase par e-mail / mot de passe ;
- lecture des mesures Firestore ;
- affichage des zones ;
- interrupteur ON/OFF pour chaque relais ;
- modification des noms des trois chambres ;
- les noms modifiés apparaissent aussi sur l’OLED après synchronisation Firestore.

Fichier Firebase Android téléchargé depuis la console Firebase :

`google-services.json`

Il doit être placé localement dans `android_app/app/google-services.json` (ignoré par Git). Un modèle est fourni dans `android_app/app/google-services.example.json`.

---

## Documentation et logo

- Guide PDF détaillé : `output/pdf/SEM-Energy-Meter-Guide.pdf`
- Logo créé : `branding/sem-energy-logo.png`

Note : le PDF antérieur peut encore mentionner GPIO33 dans un tableau. Le câblage et le code actuels utilisent bien **GPIO36** pour ACS712 n°3.

---

## À faire ensuite

1. Vérifier le sens, le GND commun et les diviseurs de tension pour chaque capteur.
2. Mettre les vrais identifiants dans `esp32_sem_firebase/secrets.h`.
3. Téléverser le code vers l’ESP32.
4. Faire la calibration de démarrage sans secteur/charge.
5. Vérifier la page locale avec l’adresse IP affichée dans le Moniteur série.
6. Tester d’abord les relais sans 220 V, puis faire le raccordement secteur de façon sécurisée.
7. Si les valeurs de tension ou courant restent fausses, ajuster `ZMPT_CALIBRATION`, les constantes `ACS712_MV_PER_AMP` et le montage des diviseurs.
