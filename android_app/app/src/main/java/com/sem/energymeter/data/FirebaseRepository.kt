package com.sem.energymeter.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions

data class MeterReading(
    val voltage: Double = 0.0,
    val current1: Double = 0.0,
    val current2: Double = 0.0,
    val current3: Double = 0.0,
    val power1: Double = 0.0,
    val power2: Double = 0.0,
    val power3: Double = 0.0,
    val totalPower: Double = 0.0,
    val energy1: Double = 0.0,
    val energy2: Double = 0.0,
    val energy3: Double = 0.0,
    val totalEnergy: Double = 0.0,
    val timestamp: Timestamp? = null
)

data class MeterConfig(
    val room1Name: String = "Salon",
    val room2Name: String = "Cuisine",
    val room3Name: String = "Chambre",
    val relay1: Boolean = false,
    val relay2: Boolean = false,
    val relay3: Boolean = false,
    val cutoffA: Double = 0.35,
    val voltageCalib: Double = 0.5128,
    val calibrateZero: Boolean = false,
    val wifiSsid: String = "",
    val wifiPassword: String = "",
    val resetEnergy: Boolean = false
) {
    fun name(index: Int) = listOf(room1Name, room2Name, room3Name)[index]
    fun relay(index: Int) = listOf(relay1, relay2, relay3)[index]
}

class FirebaseRepository {
    val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val meter = db.collection("meters").document("home_meter")
    private val settings = meter

    fun listenMeter(onUpdate: (MeterReading) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        meter.addSnapshotListener { snapshot, error ->
            if (error != null) { onError(error.localizedMessage ?: "Firebase error"); return@addSnapshotListener }
            if (snapshot == null || !snapshot.exists()) { onUpdate(MeterReading()); return@addSnapshotListener }
            fun n(name: String) = snapshot.getDouble(name) ?: 0.0
            onUpdate(MeterReading(
                voltage = n("voltage"), current1 = n("current1"), current2 = n("current2"), current3 = n("current3"),
                power1 = n("power1"), power2 = n("power2"), power3 = n("power3"),
                totalPower = n("total_power"), energy1 = n("energy1_kwh"), energy2 = n("energy2_kwh"),
                energy3 = n("energy3_kwh"), totalEnergy = n("total_kwh"), timestamp = snapshot.getTimestamp("timestamp")
            ))
        }

    fun listenHistory(onUpdate: (List<MeterReading>) -> Unit): ListenerRegistration =
        meter.collection("readings").orderBy("timestamp", Query.Direction.DESCENDING).limit(24)
            .addSnapshotListener { snapshots, _ ->
                val values = snapshots?.documents?.map { d ->
                    fun n(name: String) = d.getDouble(name) ?: 0.0
                    MeterReading(n("voltage"), n("current1"), n("current2"), n("current3"), n("power1"), n("power2"), n("power3"), n("total_power"), n("energy1_kwh"), n("energy2_kwh"), n("energy3_kwh"), n("total_kwh"), d.getTimestamp("timestamp"))
                }?.reversed().orEmpty()
                onUpdate(values)
            }

    fun listenConfig(onUpdate: (MeterConfig) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        settings.addSnapshotListener { snapshot, error ->
            if (error != null) { onError(error.localizedMessage ?: "Config Firebase error"); return@addSnapshotListener }
            if (snapshot == null || !snapshot.exists()) { onUpdate(MeterConfig()); return@addSnapshotListener }
            onUpdate(MeterConfig(
                room1Name = snapshot.getString("room1_name") ?: "Salon",
                room2Name = snapshot.getString("room2_name") ?: "Cuisine",
                room3Name = snapshot.getString("room3_name") ?: "Chambre",
                relay1 = snapshot.getBoolean("relay1") ?: false,
                relay2 = snapshot.getBoolean("relay2") ?: false,
                relay3 = snapshot.getBoolean("relay3") ?: false,
                cutoffA = snapshot.getDouble("cutoff_a") ?: 0.35,
                voltageCalib = snapshot.getDouble("voltage_calib") ?: 0.5128,
                calibrateZero = snapshot.getBoolean("calibrate_zero") ?: false,
                wifiSsid = snapshot.getString("wifi_ssid") ?: "",
                wifiPassword = snapshot.getString("wifi_password") ?: "",
                resetEnergy = snapshot.getBoolean("reset_energy") ?: false
            ))
        }

    fun setRelay(index: Int, enabled: Boolean, onError: (String) -> Unit = {}) {
        settings.set(mapOf("relay${index + 1}" to enabled), SetOptions.merge())
            .addOnFailureListener { onError(it.localizedMessage ?: "Relay update failed") }
    }

    fun updateRoomNames(names: List<String>, onDone: (Boolean, String) -> Unit) {
        val clean = names.mapIndexed { i, value -> value.trim().take(12).ifBlank { "Room ${i + 1}" } }
        settings.set(mapOf(
            "room1_name" to clean[0], "room2_name" to clean[1], "room3_name" to clean[2]
        ), SetOptions.merge())
            .addOnSuccessListener { onDone(true, "Noms enregistrés") }
            .addOnFailureListener { onDone(false, it.localizedMessage ?: "Échec de l'enregistrement") }
    }

    fun triggerZeroCalibration(onDone: (Boolean, String) -> Unit) {
        settings.set(mapOf("calibrate_zero" to true), SetOptions.merge())
            .addOnSuccessListener { onDone(true, "Ordre de calibration envoyé à l'ESP32 !") }
            .addOnFailureListener { onDone(false, it.localizedMessage ?: "Échec de l'envoi") }
    }

    fun updateCalibration(cutoff: Double, voltageCalib: Double, onDone: (Boolean, String) -> Unit) {
        settings.set(mapOf(
            "cutoff_a" to cutoff,
            "voltage_calib" to voltageCalib
        ), SetOptions.merge())
            .addOnSuccessListener { onDone(true, "Paramètres enregistrés sur Firebase !") }
            .addOnFailureListener { onDone(false, it.localizedMessage ?: "Échec de l'enregistrement") }
    }

    fun updateWiFiCredentials(ssid: String, pass: String, onDone: (Boolean, String) -> Unit) {
        settings.set(mapOf(
            "wifi_ssid" to ssid.trim(),
            "wifi_password" to pass
        ), SetOptions.merge())
            .addOnSuccessListener { onDone(true, "Identifiants Wi-Fi envoyés à l'ESP32 !") }
            .addOnFailureListener { onDone(false, it.localizedMessage ?: "Échec de l'envoi Wi-Fi") }
    }

    fun resetEnergy(onDone: (Boolean, String) -> Unit) {
        settings.set(mapOf("reset_energy" to true), SetOptions.merge())
            .addOnSuccessListener { onDone(true, "Ordre de réinitialisation des kWh envoyé !") }
            .addOnFailureListener { onDone(false, it.localizedMessage ?: "Échec de la remise à zéro") }
    }
}
