package com.sem.energymeter.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseUser
import com.sem.energymeter.data.FirebaseRepository
import com.sem.energymeter.data.MeterConfig
import com.sem.energymeter.data.MeterReading
import com.sem.energymeter.R
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max

private val Blue = Color(0xFF0D6EFD)
private val Navy = Color(0xFF07111F)
private val DarkCard = Color(0xFF111E2E)

@Composable
fun SemEnergyApp() {
    val repo = remember { FirebaseRepository() }
    var user by remember { mutableStateOf(repo.auth.currentUser) }
    var dark by remember { mutableStateOf(true) }
    SemTheme(dark) {
        Surface(Modifier.fillMaxSize()) {
            if (user == null) LoginScreen(repo) { user = it }
            else HomeScreen(repo, user!!, dark, { dark = it }) { repo.auth.signOut(); user = null }
        }
    }
}

@Composable
private fun LoginScreen(repo: FirebaseRepository, onSuccess: (FirebaseUser) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Navy).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.sem_logo), "SEM Energy logo", Modifier.size(104.dp).clip(RoundedCornerShape(24.dp)))
        Spacer(Modifier.height(20.dp)); Text("SEM Energy", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Suivez votre consommation en temps réel", color = Color(0xFF8DA2BA), fontSize = 14.sp)
        Spacer(Modifier.height(34.dp))
        OutlinedTextField(email, { email = it }, label = { Text("E-mail") }, leadingIcon = { Icon(Icons.Default.Email, null) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(password, { password = it }, label = { Text("Mot de passe") }, leadingIcon = { Icon(Icons.Default.Lock, null) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
        if (message.isNotBlank()) { Spacer(Modifier.height(10.dp)); Text(message, color = Color(0xFFFF6B6B), fontSize = 13.sp) }
        Spacer(Modifier.height(20.dp))
        Button(onClick = {
            if (email.isBlank() || password.length < 6) { message = "Vérifiez l’e-mail et le mot de passe (6 caractères minimum)."; return@Button }
            loading = true; message = ""
            val task = if (register) repo.auth.createUserWithEmailAndPassword(email.trim(), password) else repo.auth.signInWithEmailAndPassword(email.trim(), password)
            task.addOnSuccessListener { onSuccess(it.user!!) }.addOnFailureListener { message = it.localizedMessage ?: "Connexion impossible"; loading = false }
        }, enabled = !loading, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) {
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp) else Text(if (register) "Créer le compte" else "Se connecter")
        }
        TextButton(onClick = { register = !register; message = "" }) { Text(if (register) "J’ai déjà un compte" else "Créer un compte") }
        TextButton(onClick = {
            if (email.isBlank()) message = "Entrez d’abord votre e-mail."
            else repo.auth.sendPasswordResetEmail(email.trim()).addOnSuccessListener { message = "Lien de réinitialisation envoyé." }.addOnFailureListener { message = it.localizedMessage ?: "Erreur" }
        }) { Text("Mot de passe oublié ?") }
    }
}

private enum class Tab(val label: String) { Dashboard("Accueil"), Analytics("Analyses"), Alerts("Alertes"), Settings("Réglages") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(repo: FirebaseRepository, user: FirebaseUser, dark: Boolean, onTheme: (Boolean) -> Unit, onLogout: () -> Unit) {
    var reading by remember { mutableStateOf(MeterReading()) }
    var config by remember { mutableStateOf(MeterConfig()) }
    var history by remember { mutableStateOf(emptyList<MeterReading>()) }
    var error by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(Tab.Dashboard) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val live = repo.listenMeter({ reading = it; error = "" }, { error = it })
        val hist = repo.listenHistory { history = it }
        val cfg = repo.listenConfig({ config = it }, { error = it })
        onDispose { live.remove(); hist.remove(); cfg.remove() }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { TopAppBar(title = { Column { Text("SEM Energy", fontWeight = FontWeight.Bold); Text(if (error.isBlank()) "Compteur connecté" else "Hors connexion", fontSize = 11.sp, color = if (error.isBlank()) Color(0xFF21C87A) else Color.Red) } }, actions = { IconButton(onClick = { tab = Tab.Alerts }) { Icon(Icons.Default.Notifications, null) } }) },
        bottomBar = { NavigationBar { Tab.entries.forEach { item -> NavigationBarItem(selected = tab == item, onClick = { tab = item }, icon = { Icon(when(item) { Tab.Dashboard -> Icons.Default.Home; Tab.Analytics -> Icons.Default.BarChart; Tab.Alerts -> Icons.Default.Notifications; Tab.Settings -> Icons.Default.Settings }, null) }, label = { Text(item.label, fontSize = 10.sp) }) } } }
    ) { pad -> AnimatedContent(tab, label = "screen", modifier = Modifier.padding(pad)) { selected ->
        when(selected) {
            Tab.Dashboard -> Dashboard(reading, config) { index, enabled ->
                val prev = config
                config = when(index) {
                    0 -> config.copy(relay1 = enabled)
                    1 -> config.copy(relay2 = enabled)
                    else -> config.copy(relay3 = enabled)
                }
                repo.setRelay(index, enabled) { err ->
                    config = prev
                    error = err
                    scope.launch {
                        snackbarHostState.showSnackbar("Erreur relais : $err", duration = SnackbarDuration.Long)
                    }
                }
            }
            Tab.Analytics -> Analytics(reading, history)
            Tab.Alerts -> Alerts(reading)
            Tab.Settings -> SettingsScreen(
                user = user,
                dark = dark,
                config = config,
                onTheme = onTheme,
                onSaveNames = { names, done -> repo.updateRoomNames(names, done) },
                onTriggerTare = { done -> repo.triggerZeroCalibration(done) },
                onSaveCalibration = { cutoff, vCal, done -> repo.updateCalibration(cutoff, vCal, done) },
                onSaveWifi = { ssid, pass, done -> repo.updateWiFiCredentials(ssid, pass, done) },
                onResetEnergy = { done -> repo.resetEnergy(done) },
                onLogout = onLogout
            )
        }
    } }
}

@Composable
private fun Dashboard(r: MeterReading, config: MeterConfig, onRelay: (Int, Boolean) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        Text("Bonjour 👋", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Vue d’ensemble", fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        ElevatedCard(Modifier.fillMaxWidth(), colors = CardDefaults.elevatedCardColors(containerColor = Blue)) {
            Column(Modifier.padding(20.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("PUISSANCE TOTALE", color = Color.White.copy(.75f)); Icon(Icons.Default.Bolt, null, tint = Color.White) }
                Text("${r.totalPower.f(0)} W", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                Row { Text("${r.voltage.f(1)} V", color = Color.White); Spacer(Modifier.width(22.dp)); Text("${(r.current1+r.current2+r.current3).f(2)} A", color = Color.White) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Énergie", "${r.totalEnergy.f(3)} kWh", Icons.Default.BatteryChargingFull, Modifier.weight(1f))
            StatCard("Coût estimé", "${(r.totalEnergy * 1.25).f(2)} MAD", Icons.Default.Payments, Modifier.weight(1f))
        }
        Spacer(Modifier.height(22.dp)); Text("Pièces & capteurs", fontSize = 20.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(10.dp))
        ZoneCard(config.room1Name, "Capteur 1", r.current1, r.power1, r.energy1, config.relay1, { onRelay(0, it) }, Color(0xFF28A7FF), Icons.Default.Weekend)
        ZoneCard(config.room2Name, "Capteur 2", r.current2, r.power2, r.energy2, config.relay2, { onRelay(1, it) }, Color(0xFFFF9F43), Icons.Default.Kitchen)
        ZoneCard(config.room3Name, "Capteur 3", r.current3, r.power3, r.energy3, config.relay3, { onRelay(2, it) }, Color(0xFF9B6CFF), Icons.Default.Bed)
        Spacer(Modifier.height(8.dp)); Text("Dernière mise à jour : ${r.timestamp?.toDate()?.let { SimpleDateFormat("dd/MM • HH:mm:ss", Locale.getDefault()).format(it) } ?: "en attente de l’ESP32"}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
}

@Composable private fun StatCard(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    ElevatedCard(modifier) { Column(Modifier.padding(15.dp)) { Icon(icon, null, tint = Blue); Spacer(Modifier.height(10.dp)); Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp); Text(value, fontWeight = FontWeight.Bold, fontSize = 18.sp) } }
}

@Composable private fun ZoneCard(name: String, sensor: String, current: Double, power: Double, energy: Double, relayOn: Boolean, onRelay: (Boolean) -> Unit, accent: Color, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    ElevatedCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(accent.copy(.16f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = accent) }
        Spacer(Modifier.width(13.dp)); Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.Bold, fontSize = 17.sp); Text("$sensor • ${current.f(2)} A", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        Column(horizontalAlignment = Alignment.End) { Text("${power.f(0)} W", fontWeight = FontWeight.Bold, fontSize = 18.sp); Text("${energy.f(3)} kWh", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp); Switch(checked = relayOn, onCheckedChange = onRelay, modifier = Modifier.height(30.dp)) }
    } }
}

@Composable private fun Analytics(r: MeterReading, history: List<MeterReading>) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        Text("Analyses", fontSize = 27.sp, fontWeight = FontWeight.Bold); Text("Historique des 24 dernières mesures", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(18.dp)); ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
            Text("Puissance totale", fontWeight = FontWeight.Bold); Text("${r.totalPower.f(0)} W", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Blue)
            Spacer(Modifier.height(20.dp)); LineChart(history.map { if (it.totalPower.isFinite()) it.totalPower.toFloat() else 0f }, Modifier.fillMaxWidth().height(190.dp))
        } }
        Spacer(Modifier.height(14.dp)); ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text("Répartition actuelle", fontWeight = FontWeight.Bold); Spacer(Modifier.height(12.dp)); ProgressRow("Salon", r.power1, max(1.0, r.totalPower), Color(0xFF28A7FF)); ProgressRow("Cuisine", r.power2, max(1.0, r.totalPower), Color(0xFFFF9F43)); ProgressRow("Chambre", r.power3, max(1.0, r.totalPower), Color(0xFF9B6CFF)) } }
    }
}

@Composable private fun LineChart(values: List<Float>, modifier: Modifier) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(.25f)
    Canvas(modifier) {
        val usable = if (values.size > 1) values else listOf(0f, values.firstOrNull() ?: 0f)
        val hi = max(1f, usable.maxOrNull() ?: 1f); val path = Path()
        usable.forEachIndexed { i, v -> val x = size.width * i / (usable.size - 1); val y = size.height - (v / hi * size.height * .85f); if (i == 0) path.moveTo(x,y) else path.lineTo(x,y) }
        drawLine(gridColor, Offset(0f,size.height), Offset(size.width,size.height), 2f)
        drawPath(path, Blue, style = Stroke(7f, cap = StrokeCap.Round))
    }
}

@Composable private fun ProgressRow(name: String, value: Double, total: Double, color: Color) { Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.width(74.dp)); LinearProgressIndicator({ (value/total).toFloat().coerceIn(0f,1f) }, Modifier.weight(1f).height(8.dp).clip(CircleShape), color = color); Text(" ${value.f(0)} W", Modifier.width(70.dp), fontSize = 12.sp) } }

@Composable private fun Alerts(r: MeterReading) {
    val alerts = buildList { if (r.voltage > 250) add("Tension élevée : ${r.voltage.f(1)} V"); if (r.voltage in 1.0..190.0) add("Tension faible : ${r.voltage.f(1)} V"); if (r.totalPower > 3000) add("Puissance élevée : ${r.totalPower.f(0)} W") }
    Column(Modifier.fillMaxSize().padding(18.dp)) { Text("Notifications", fontSize = 27.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(18.dp)); if (alerts.isEmpty()) EmptyState("Tout va bien", "Aucune alerte détectée.") else alerts.forEach { ElevatedCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Warning, null, tint = Color(0xFFFF9F43)); Spacer(Modifier.width(12.dp)); Text(it) } } } }
}

@Composable private fun EmptyState(title: String, body: String) { Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF21C87A), modifier = Modifier.size(60.dp)); Spacer(Modifier.height(12.dp)); Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant) } }

@Composable private fun SettingsScreen(
    user: FirebaseUser,
    dark: Boolean,
    config: MeterConfig,
    onTheme: (Boolean) -> Unit,
    onSaveNames: (List<String>, (Boolean, String) -> Unit) -> Unit,
    onTriggerTare: ((Boolean, String) -> Unit) -> Unit,
    onSaveCalibration: (Double, Double, (Boolean, String) -> Unit) -> Unit,
    onSaveWifi: (String, String, (Boolean, String) -> Unit) -> Unit,
    onResetEnergy: ((Boolean, String) -> Unit) -> Unit,
    onLogout: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("sem_settings", Context.MODE_PRIVATE) }
    var tariff by remember { mutableStateOf(prefs.getFloat("tariff", 1.25f).toString()) }
    var limit by remember { mutableStateOf(prefs.getFloat("limit", 3000f).toString()) }
    var room1 by remember(config.room1Name) { mutableStateOf(config.room1Name) }
    var room2 by remember(config.room2Name) { mutableStateOf(config.room2Name) }
    var room3 by remember(config.room3Name) { mutableStateOf(config.room3Name) }
    var cutoff by remember(config.cutoffA) { mutableStateOf(config.cutoffA.toString()) }
    var voltageCalib by remember(config.voltageCalib) { mutableStateOf(config.voltageCalib.toString()) }
    var wifiSsid by remember(config.wifiSsid) { mutableStateOf(config.wifiSsid) }
    var wifiPass by remember(config.wifiPassword) { mutableStateOf(config.wifiPassword) }
    var showWifiPass by remember { mutableStateOf(false) }
    var nameMessage by remember { mutableStateOf("") }
    var calibMessage by remember { mutableStateOf("") }
    var wifiMessage by remember { mutableStateOf("") }
    var resetMessage by remember { mutableStateOf("") }
    var tareLoading by remember { mutableStateOf(false) }
    var wifiLoading by remember { mutableStateOf(false) }
    var resetLoading by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Remise à zéro du compteur", fontWeight = FontWeight.Bold) },
            text = { Text("Voulez-vous vraiment réinitialiser les compteurs d’énergie (kWh) à 0 ? Cette opération effacera le cumul en mémoire Flash de l'ESP32.") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDialog = false
                        resetLoading = true
                        onResetEnergy { ok, msg ->
                            resetLoading = false
                            resetMessage = (if (ok) "✓ " else "") + msg
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Confirmer le reset") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showResetDialog = false }) { Text("Annuler") }
            }
        )
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        Text("Réglages & Système", fontSize = 27.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(18.dp))
        
        // 1. Compte & Thème
        ElevatedCard(Modifier.fillMaxWidth()) { 
            Column(Modifier.padding(18.dp)) { 
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Blue.copy(.15f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.AccountCircle, null, tint = Blue)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Compte connecté", fontWeight = FontWeight.Bold)
                        Text(user.email ?: "Utilisateur", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    Text("Actif", color = Color(0xFF21C87A), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { 
                    Icon(Icons.Default.DarkMode, null, tint = Blue)
                    Spacer(Modifier.width(12.dp))
                    Text("Mode sombre", Modifier.weight(1f))
                    Switch(dark, onTheme) 
                }
            } 
        }

        // 2. Configuration Wi-Fi ESP32
        Spacer(Modifier.height(14.dp))
        ElevatedCard(Modifier.fillMaxWidth()) { 
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Wifi, null, tint = Blue)
                    Spacer(Modifier.width(10.dp))
                    Text("Configuration Wi-Fi de l’ESP32", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text("Modifiez le réseau Wi-Fi de l'ESP32 à distance. L'ESP32 enregistrera ces données en mémoire Flash et s'y connectera automatiquement.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    wifiSsid, 
                    { wifiSsid = it }, 
                    label = { Text("Nom du réseau Wi-Fi (SSID)") }, 
                    leadingIcon = { Icon(Icons.Default.Router, null) },
                    singleLine = true, 
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    wifiPass, 
                    { wifiPass = it }, 
                    label = { Text("Mot de passe Wi-Fi") }, 
                    leadingIcon = { Icon(Icons.Default.Lock, null) },
                    trailingIcon = {
                        IconButton(onClick = { showWifiPass = !showWifiPass }) {
                            Icon(if (showWifiPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                        }
                    },
                    visualTransformation = if (showWifiPass) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true, 
                    modifier = Modifier.fillMaxWidth()
                )

                if (wifiMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(wifiMessage, color = if (wifiMessage.startsWith("✓")) Color(0xFF21C87A) else MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }

                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (wifiSsid.isBlank()) { wifiMessage = "Le SSID ne peut pas être vide."; return@Button }
                        wifiLoading = true
                        wifiMessage = ""
                        onSaveWifi(wifiSsid, wifiPass) { ok, msg ->
                            wifiLoading = false
                            wifiMessage = (if (ok) "✓ " else "") + msg
                        }
                    },
                    enabled = !wifiLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (wifiLoading) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else {
                        Icon(Icons.Default.Upload, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Transmettre le Wi-Fi à l'ESP32")
                    }
                }
            }
        }

        // 3. Gestion Énergie & Tarif
        Spacer(Modifier.height(14.dp))
        ElevatedCard(Modifier.fillMaxWidth()) { 
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Payments, null, tint = Blue)
                    Spacer(Modifier.width(10.dp))
                    Text("Tarif & Gestion Énergie", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(tariff, { tariff = it }, label = { Text("Tarif (MAD / kWh)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(limit, { limit = it }, label = { Text("Limite de puissance d'alerte (W)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Button(onClick = { prefs.edit().putFloat("tariff", tariff.toFloatOrNull() ?: 1.25f).putFloat("limit", limit.toFloatOrNull() ?: 3000f).apply() }, modifier = Modifier.fillMaxWidth()) { Text("Enregistrer les seuils de facturation") }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))

                if (resetMessage.isNotBlank()) {
                    Text(resetMessage, color = if (resetMessage.startsWith("✓")) Color(0xFF21C87A) else MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                }

                OutlinedButton(
                    onClick = { showResetDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (resetLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else {
                        Icon(Icons.Default.RestartAlt, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Remise à zéro des kWh (Compteur)")
                    }
                }
            } 
        }

        // 4. Étalonnage & Calibration
        Spacer(Modifier.height(14.dp))
        ElevatedCard(Modifier.fillMaxWidth()) { 
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, null, tint = Blue)
                    Spacer(Modifier.width(10.dp))
                    Text("Étalonnage & Calibration", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text("Calibrez les capteurs à distance sans reflasher l'ESP32. Débranchez toutes les charges avant de lancer le zéro.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = {
                        tareLoading = true
                        onTriggerTare { ok, msg ->
                            tareLoading = false
                            calibMessage = (if (ok) "✓ " else "") + msg
                        }
                    },
                    enabled = !tareLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00A86B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (tareLoading) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Envoi à l'ESP32...")
                    } else {
                        Icon(Icons.Default.Refresh, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Calibrer le Zéro (Tare à 0 charge)")
                    }
                }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))

                Text("Ajustements fins", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    cutoff,
                    { cutoff = it },
                    label = { Text("Seuil anti-bruit courant (A)") },
                    supportingText = { Text("Ex: 0.35 ou 0.40 A pour masquer le bruit à vide") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    voltageCalib,
                    { voltageCalib = it },
                    label = { Text("Facteur tension ZMPT (défaut: 0.5128)") },
                    supportingText = { Text("Ajustez pour correspondre à votre multimètre") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (calibMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(calibMessage, color = if (calibMessage.startsWith("✓")) Color(0xFF21C87A) else MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }

                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        val c = cutoff.toDoubleOrNull() ?: 0.35
                        val v = voltageCalib.toDoubleOrNull() ?: 0.5128
                        onSaveCalibration(c, v) { ok, msg ->
                            calibMessage = (if (ok) "✓ " else "") + msg
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enregistrer les paramètres de calibration")
                }
            } 
        }

        // 5. Noms des Chambres
        Spacer(Modifier.height(14.dp))
        ElevatedCard(Modifier.fillMaxWidth()) { 
            Column(Modifier.padding(18.dp)) {
                Text("Noms des chambres / zones", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("12 caractères maximum. Utilisez des lettres latines pour l’OLED.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(room1, { room1 = it.take(12) }, label = { Text("Chambre / Zone 1") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(room2, { room2 = it.take(12) }, label = { Text("Chambre / Zone 2") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(room3, { room3 = it.take(12) }, label = { Text("Chambre / Zone 3") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (nameMessage.isNotBlank()) Text(nameMessage, color = if (nameMessage.startsWith("✓")) Color(0xFF21C87A) else MaterialTheme.colorScheme.error, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Button(onClick = { onSaveNames(listOf(room1, room2, room3)) { ok, msg -> nameMessage = (if (ok) "✓ " else "") + msg } }, modifier = Modifier.fillMaxWidth()) { Text("Enregistrer les noms") }
            } 
        }

        // 6. Section À Propos du Projet (About Project)
        Spacer(Modifier.height(14.dp))
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, null, tint = Blue)
                    Spacer(Modifier.width(10.dp))
                    Text("À propos du projet SEM", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text("SEM (Smart Energy Meter) est une solution IoT complète de mesure, suivi et contrôle de consommation électrique multi-zones.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = {}, label = { Text("v2.0 Pro", fontSize = 11.sp) }, leadingIcon = { Icon(Icons.Default.Verified, null, Modifier.size(16.dp), tint = Blue) })
                    AssistChip(onClick = {}, label = { Text("ESP32 IoT", fontSize = 11.sp) }, leadingIcon = { Icon(Icons.Default.Memory, null, Modifier.size(16.dp)) })
                    AssistChip(onClick = {}, label = { Text("Firestore", fontSize = 11.sp) }, leadingIcon = { Icon(Icons.Default.CloudSync, null, Modifier.size(16.dp), tint = Color(0xFFFF9F43)) })
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))

                Text("Spécifications & Broches ESP32 :", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Text("• Capteurs Courant ACS712 30A : GPIO 34, 32, 36 (ADC1)", fontSize = 12.sp)
                Text("• Capteur Tension ZMPT101B : GPIO 35 (ADC1)", fontSize = 12.sp)
                Text("• Écran OLED I2C SSD1306 : GPIO 21 (SDA), GPIO 22 (SCL)", fontSize = 12.sp)
                Text("• Module 3 Relais : GPIO 25, 26, 27 (Relais NC)", fontSize = 12.sp)
                Text("• Serveur Local autonome : http://IP-ESP32/", fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Text("Projet réalisé et développé par Bilal Lamzaouak", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Blue)
            }
        }

        Spacer(Modifier.height(18.dp)); OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Icon(Icons.AutoMirrored.Filled.Logout, null); Spacer(Modifier.width(8.dp)); Text("Se déconnecter") }
        Spacer(Modifier.height(16.dp)); Text("SEM Energy Meter • v2.0 Pro", Modifier.align(Alignment.CenterHorizontally), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
}

private fun Double.f(decimals: Int) = "% .${decimals}f".format(Locale.US, this).trim()

@Composable
private fun SemTheme(dark: Boolean, content: @Composable () -> Unit) {
    val colors = if (dark) darkColorScheme(primary = Blue, background = Navy, surface = Navy, surfaceVariant = DarkCard, onBackground = Color(0xFFF3F7FC), onSurface = Color(0xFFF3F7FC)) else lightColorScheme(primary = Blue, background = Color(0xFFF4F7FB), surface = Color.White)
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}
