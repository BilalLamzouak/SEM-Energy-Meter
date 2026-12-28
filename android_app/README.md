# SEM Energy Meter Android

Application Android native liée à un projet Firebase Firestore (`<YOUR_FIREBASE_PROJECT_ID>`).

## Configuration Firebase

Copiez `app/google-services.example.json` vers `app/google-services.json` (ou téléchargez votre fichier depuis la console Firebase) et remplacez les valeurs par celles de votre projet Firebase.

## Installation

Installez `SEM-Energy-Meter-debug.apk` sur un téléphone Android 8 ou plus récent, puis connectez-vous avec un compte activé dans Firebase Authentication.

## Structure Firestore attendue

Document principal : `meters/home_meter`

Champs numériques : `voltage`, `current1`, `current2`, `current3`, `power1`, `power2`, `power3`, `total_power`, `energy1_kwh`, `energy2_kwh`, `energy3_kwh`, `total_kwh`.

Champ date : `timestamp`.

Historique : sous-collection `meters/home_meter/readings`, avec les mêmes champs. L'application affiche les 24 dernières mesures.

## Compilation

Ouvrez le dossier `android_app` dans Android Studio, attendez la synchronisation, puis choisissez **Build > Build APK(s)**.
