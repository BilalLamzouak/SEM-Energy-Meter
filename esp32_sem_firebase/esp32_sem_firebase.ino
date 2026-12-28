#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <Preferences.h>
#include <time.h>
#include <math.h>
#include "secrets.h"

// SEM Energy Meter - ESP32 + ZMPT101B + 3 x ACS712 30A + OLED I2C + Firestore.
// IMPORTANT: power the sensors from 5 V, but protect every ESP32 ADC input with
// a 10 kΩ / 20 kΩ divider: sensor OUT -> 10 kΩ -> GPIO -> 20 kΩ -> GND.

constexpr uint8_t CURRENT_COUNT = 3;
// GPIO23 is not an ADC pin. GPIO36 is ADC1 and remains usable while Wi-Fi is active.
constexpr uint8_t CURRENT_PINS[CURRENT_COUNT] = {34, 32, 36};
constexpr uint8_t RELAY_PINS[CURRENT_COUNT] = {25, 26, 27};
constexpr bool RELAY_ACTIVE_LOW = false;
constexpr uint8_t VOLTAGE_PIN = 35;
constexpr uint8_t SDA_PIN = 21;
constexpr uint8_t SCL_PIN = 22;
constexpr uint8_t OLED_ADDRESS = 0x3C;
constexpr uint8_t OLED_WIDTH = 128;
constexpr uint8_t OLED_HEIGHT = 64;
constexpr int8_t OLED_RESET_PIN = -1;

constexpr float ADC_DIVIDER_RATIO = 20.0f / 30.0f;
float acs712MvPerAmp[CURRENT_COUNT] = {66.0f, 66.0f, 66.0f};
float zmptCalibration = 0.534f;
float currentCutoffA = 0.90f;
constexpr float VOLTAGE_CUTOFF_V = 60.0f;
constexpr float FILTER_ALPHA = 0.10f;
constexpr uint32_t SAMPLE_WINDOW_MS = 600;
constexpr uint32_t SAMPLE_PERIOD_US = 500;
constexpr uint32_t FIREBASE_LIVE_MS = 5000;
constexpr uint32_t FIREBASE_HISTORY_MS = 60000;
constexpr uint32_t FIREBASE_CONFIG_MS = 2000;
constexpr uint32_t SAVE_ENERGY_MS = 300000;

Adafruit_SSD1306 oled(OLED_WIDTH, OLED_HEIGHT, &Wire, OLED_RESET_PIN);
Preferences prefs;
WiFiClientSecure tls;
WebServer server(80);

struct RawReading {
  float voltageRmsMv;
  float currentRmsMv[CURRENT_COUNT];
  double covarianceMv2[CURRENT_COUNT];
  uint32_t samples;
};

float voltageNoiseMv = 0.0f;
float currentNoiseMv[CURRENT_COUNT] = {};
float voltageV = 0.0f;
float currentA[CURRENT_COUNT] = {};
float powerW[CURRENT_COUNT] = {};
float energyWh[CURRENT_COUNT] = {};
String roomNames[CURRENT_COUNT] = {"Salon", "Cuisine", "Chambre"};
bool relayEnabled[CURRENT_COUNT] = {true, true, true};
String idToken;
String refreshToken;
uint32_t tokenExpiresAt = 0;
uint32_t lastMeasureMs = 0;
uint32_t lastLiveMs = 0;
uint32_t lastHistoryMs = 0;
uint32_t lastConfigMs = 0;
uint32_t lastSaveMs = 0;
uint32_t lastLcdMs = 0;
uint8_t lcdPage = 0;

String activeSsid = WIFI_SSID;
String activePass = WIFI_PASSWORD;

float totalPower();
float totalEnergyWh();
void autoZero();
void clearCalibrateZeroFlag();
void clearResetEnergyFlag();
void saveCalibration();
void loadCalibration();
void loadWiFiCredentials();

// Page served locally by the ESP32. No Internet is needed: the phone and ESP32
// only need to be connected to the same Wi-Fi network.
const char WEB_PAGE[] PROGMEM = R"HTML(
<!doctype html><html lang="fr"><head><meta name="viewport" content="width=device-width,initial-scale=1">
<title>SEM Energy Meter</title><style>
*{box-sizing:border-box}body{margin:0;background:#07121d;color:#e9f4ff;font-family:Arial,sans-serif}
main{max-width:760px;margin:auto;padding:22px}h1{font-size:24px;margin:0 0 4px}.sub{color:#91aac2;margin-bottom:18px}
.main{display:grid;grid-template-columns:1fr 1fr;gap:12px}.card{background:#102536;border:1px solid #24445b;border-radius:16px;padding:16px}
.label{font-size:13px;color:#9ab2c8}.value{font-size:31px;font-weight:700;margin-top:6px;color:#4dd7ff}.zones{margin-top:12px}
.zone{display:flex;justify-content:space-between;align-items:center;border-top:1px solid #24445b;padding:13px 0}.zone:first-child{border:0}
.right{text-align:right}.on{color:#69e58a}.off{color:#ff8e8e}footer{margin-top:18px;color:#91aac2;font-size:13px}
@media(max-width:480px){main{padding:14px}.main{grid-template-columns:1fr}.value{font-size:29px}}
</style></head><body><main><h1>SEM Energy Meter</h1><div class="sub">Mesures directes ESP32</div>
<section class="main"><div class="card"><div class="label">Tension</div><div class="value" id="v">-- V</div></div>
<div class="card"><div class="label">Puissance totale</div><div class="value" id="p">-- W</div></div>
<div class="card"><div class="label">Energie totale</div><div class="value" id="e">-- kWh</div></div>
<div class="card"><div class="label">Wi-Fi</div><div class="value" id="wifi">...</div></div></section>
<section class="card zones"><div class="label">Zones et relais</div><div id="zones"></div></section>
<footer id="last">Mise a jour...</footer></main><script>
function n(x,d){return Number(x).toFixed(d)}
async function load(){try{let d=await (await fetch('/api/status',{cache:'no-store'})).json();
document.querySelector('#v').textContent=n(d.voltage,1)+' V';document.querySelector('#p').textContent=n(d.total_power,0)+' W';
document.querySelector('#e').textContent=n(d.total_kwh,4)+' kWh';document.querySelector('#wifi').textContent=d.ip;
document.querySelector('#zones').innerHTML=d.zones.map(z=>'<div class="zone"><div><b>'+z.name+'</b><br><span class="label">'+n(z.current,2)+' A · '+n(z.power,0)+' W</span></div><div class="right '+(z.relay?'on':'off')+'">'+(z.relay?'RELAIS ON':'RELAIS OFF')+'</div></div>').join('');
document.querySelector('#last').textContent='Derniere mise a jour : '+new Date().toLocaleTimeString()}catch(e){document.querySelector('#last').textContent='Connexion ESP32 perdue'}}
load();setInterval(load,2000);</script></body></html>
)HTML";

String jsonSafe(const String &value) {
  String out;
  out.reserve(value.length() + 4);
  for (size_t i = 0; i < value.length(); i++) {
    const char c = value[i];
    if (c == '"' || c == '\\') out += '\\';
    out += c;
  }
  return out;
}

String localStatusJson() {
  String json = "{\"voltage\":" + String(voltageV, 2) +
    ",\"total_power\":" + String(totalPower(), 2) +
    ",\"total_kwh\":" + String(totalEnergyWh() / 1000.0f, 6) +
    ",\"ip\":\"" + WiFi.localIP().toString() + "\",\"zones\":[";
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
    if (i) json += ',';
    json += "{\"name\":\"" + jsonSafe(roomNames[i]) + "\",\"current\":" + String(currentA[i], 3) +
      ",\"power\":" + String(powerW[i], 2) + ",\"relay\":" + (relayEnabled[i] ? "true" : "false") + "}";
  }
  return json + "]}";
}

void startWebServer() {
  server.on("/", HTTP_GET, []() { server.send_P(200, "text/html; charset=utf-8", WEB_PAGE); });
  server.on("/api/status", HTTP_GET, []() { server.send(200, "application/json", localStatusJson()); });
  server.onNotFound([]() { server.send(404, "text/plain", "404 - page not found"); });
  server.begin();
  Serial.printf("Local web page: http://%s/\n", WiFi.localIP().toString().c_str());
}

void showMessage(const char *title, const char *message = nullptr) {
  oled.clearDisplay();
  oled.setTextColor(SSD1306_WHITE);
  oled.setTextSize(1);
  oled.setCursor(0, 10);
  oled.println(title);
  if (message != nullptr) {
    oled.setCursor(0, 32);
    oled.println(message);
  }
  oled.display();
}

float correctedRms(float measured, float noise) {
  const float value = measured * measured - noise * noise;
  return value > 0.0f ? sqrtf(value) : 0.0f;
}

float totalPower() { return powerW[0] + powerW[1] + powerW[2]; }
float totalEnergyWh() { return energyWh[0] + energyWh[1] + energyWh[2]; }

String jsonValue(const String &json, const char *key) {
  String marker = String('"') + key + "\"";
  int p = json.indexOf(marker);
  if (p < 0) return "";
  p = json.indexOf(':', p + marker.length());
  if (p < 0) return "";
  p++;
  while (p < (int)json.length() && (json[p] == ' ' || json[p] == '"')) p++;
  int end = p;
  while (end < (int)json.length() && json[end] != '"' && json[end] != ',' && json[end] != '}') end++;
  return json.substring(p, end);
}

String firestoreStringField(const String &json, const String &field, const String &fallback, int maxLen = 32) {
  int start = json.indexOf("\"" + field + "\"");
  if (start < 0) return fallback;
  start = json.indexOf("\"stringValue\"", start);
  if (start < 0) return fallback;
  start = json.indexOf(':', start);
  start = json.indexOf('"', start + 1);
  if (start < 0) return fallback;
  const int end = json.indexOf('"', start + 1);
  return end > start ? json.substring(start + 1, end).substring(0, maxLen) : fallback;
}

bool firestoreBoolField(const String &json, const String &field, bool fallback) {
  int start = json.indexOf("\"" + field + "\"");
  if (start < 0) return fallback;
  start = json.indexOf("\"booleanValue\"", start);
  if (start < 0) return fallback;
  start = json.indexOf(':', start);
  if (start < 0) return fallback;
  const String value = json.substring(start + 1, start + 8);
  if (value.indexOf("true") >= 0) return true;
  if (value.indexOf("false") >= 0) return false;
  return fallback;
}

float firestoreDoubleField(const String &json, const String &field, float fallback) {
  int start = json.indexOf("\"" + field + "\"");
  if (start < 0) return fallback;
  int dPos = json.indexOf("\"doubleValue\"", start);
  int iPos = json.indexOf("\"integerValue\"", start);
  int valPos = -1;
  if (dPos >= 0 && (iPos < 0 || dPos < iPos)) {
    valPos = dPos;
  } else if (iPos >= 0) {
    valPos = iPos;
  }
  if (valPos < 0 || (valPos - start) > 100) return fallback;
  int colon = json.indexOf(':', valPos);
  if (colon < 0) return fallback;
  colon++;
  while (colon < (int)json.length() && (json[colon] == ' ' || json[colon] == '"')) colon++;
  int end = colon;
  while (end < (int)json.length() && json[end] != ',' && json[end] != '}' && json[end] != '"' && json[end] != ' ') end++;
  if (end > colon) {
    return json.substring(colon, end).toFloat();
  }
  return fallback;
}

void applyRelays() {
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
    const uint8_t level = relayEnabled[i]
      ? (RELAY_ACTIVE_LOW ? LOW : HIGH)
      : (RELAY_ACTIVE_LOW ? HIGH : LOW);
    digitalWrite(RELAY_PINS[i], level);
  }
}

bool credentialsConfigured() {
  return String(WIFI_SSID) != "YOUR_WIFI_NAME" &&
         String(FIREBASE_USER_PASSWORD) != "YOUR_FIREBASE_USER_PASSWORD";
}

void loadWiFiCredentials() {
  activeSsid = WIFI_SSID;
  activePass = WIFI_PASSWORD;
  prefs.putString("wifi_ssid", activeSsid);
  prefs.putString("wifi_pass", activePass);
}

void connectWiFi() {
  if (WiFi.status() == WL_CONNECTED) return;
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(activeSsid.c_str(), activePass.c_str());
  showMessage("WiFi connexion", activeSsid.c_str());
  Serial.printf("Connecting to %s", activeSsid.c_str());
  const uint32_t started = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - started < 20000) {
    delay(300); Serial.print('.');
  }
  Serial.println();
  if (WiFi.status() == WL_CONNECTED) {
    Serial.printf("WiFi OK: %s\n", WiFi.localIP().toString().c_str());
    configTime(0, 0, "pool.ntp.org", "time.google.com");
  } else {
    Serial.println("WiFi timeout; retrying later.");
  }
}

bool firebaseSignIn() {
  if (WiFi.status() != WL_CONNECTED) return false;
  HTTPClient http;
  String url = String("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=") + FIREBASE_API_KEY;
  if (!http.begin(tls, url)) return false;
  http.addHeader("Content-Type", "application/json");
  String body = String("{\"email\":\"") + FIREBASE_USER_EMAIL + "\",\"password\":\"" + FIREBASE_USER_PASSWORD + "\",\"returnSecureToken\":true}";
  const int code = http.POST(body);
  const String response = http.getString();
  http.end();
  if (code != 200) {
    Serial.printf("Firebase sign-in failed (%d): %s\n", code, response.c_str());
    return false;
  }
  idToken = jsonValue(response, "idToken");
  refreshToken = jsonValue(response, "refreshToken");
  const uint32_t expires = jsonValue(response, "expiresIn").toInt();
  tokenExpiresAt = millis() + max(300UL, expires - 120UL) * 1000UL;
  Serial.println("Firebase authentication OK.");
  return idToken.length() > 100;
}

bool firebaseRefresh() {
  if (refreshToken.isEmpty()) return firebaseSignIn();
  HTTPClient http;
  String url = String("https://securetoken.googleapis.com/v1/token?key=") + FIREBASE_API_KEY;
  if (!http.begin(tls, url)) return false;
  http.addHeader("Content-Type", "application/x-www-form-urlencoded");
  const int code = http.POST(String("grant_type=refresh_token&refresh_token=") + refreshToken);
  const String response = http.getString();
  http.end();
  if (code != 200) return firebaseSignIn();
  idToken = jsonValue(response, "id_token");
  String renewedRefresh = jsonValue(response, "refresh_token");
  if (!renewedRefresh.isEmpty()) refreshToken = renewedRefresh;
  const uint32_t expires = jsonValue(response, "expires_in").toInt();
  tokenExpiresAt = millis() + max(300UL, expires - 120UL) * 1000UL;
  return true;
}

bool ensureFirebaseToken() {
  if (idToken.isEmpty()) return firebaseSignIn();
  if ((int32_t)(millis() - tokenExpiresAt) >= 0) return firebaseRefresh();
  return true;
}

String firestorePayload() {
  String p;
  p.reserve(900);
  p = "{\"fields\":{";
  p += "\"voltage\":{\"doubleValue\":" + String(voltageV, 2) + "},";
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
    p += "\"current" + String(i + 1) + "\":{\"doubleValue\":" + String(currentA[i], 3) + "},";
    p += "\"power" + String(i + 1) + "\":{\"doubleValue\":" + String(powerW[i], 2) + "},";
    p += "\"energy" + String(i + 1) + "_kwh\":{\"doubleValue\":" + String(energyWh[i] / 1000.0f, 6) + "},";
  }
  p += "\"total_power\":{\"doubleValue\":" + String(totalPower(), 2) + "},";
  p += "\"total_kwh\":{\"doubleValue\":" + String(totalEnergyWh() / 1000.0f, 6) + "},";
  p += "\"online\":{\"booleanValue\":true},";
  char iso[25] = "1970-01-01T00:00:00Z";
  time_t now = time(nullptr);
  if (now > 1700000000) strftime(iso, sizeof(iso), "%Y-%m-%dT%H:%M:%SZ", gmtime(&now));
  p += "\"timestamp\":{\"timestampValue\":\"" + String(iso) + "\"}}}";
  return p;
}

bool sendFirestore(bool history) {
  if (WiFi.status() != WL_CONNECTED || !ensureFirebaseToken()) return false;
  HTTPClient http;
  String base = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID + "/databases/(default)/documents/";
  String url;
  if (history) {
    const time_t now = time(nullptr);
    url = base + "meters/home_meter/readings?documentId=" + String((uint32_t)now);
  } else {
    url = base + "meters/home_meter?updateMask.fieldPaths=voltage"
      "&updateMask.fieldPaths=current1&updateMask.fieldPaths=current2&updateMask.fieldPaths=current3"
      "&updateMask.fieldPaths=power1&updateMask.fieldPaths=power2&updateMask.fieldPaths=power3"
      "&updateMask.fieldPaths=energy1_kwh&updateMask.fieldPaths=energy2_kwh&updateMask.fieldPaths=energy3_kwh"
      "&updateMask.fieldPaths=total_power&updateMask.fieldPaths=total_kwh"
      "&updateMask.fieldPaths=online&updateMask.fieldPaths=timestamp";
  }
  if (!http.begin(tls, url)) return false;
  http.addHeader("Authorization", "Bearer " + idToken);
  http.addHeader("Content-Type", "application/json");
  const String payload = firestorePayload();
  const int code = history ? http.POST(payload) : http.sendRequest("PATCH", payload);
  const String response = http.getString();
  http.end();
  const bool ok = code >= 200 && code < 300;
  Serial.printf("Firestore %s: HTTP %d%s\n", history ? "history" : "live", code, ok ? "" : (" - " + response).c_str());
  if (code == 401) idToken = "";
  return ok;
}

void clearCalibrateZeroFlag() {
  if (WiFi.status() != WL_CONNECTED || !ensureFirebaseToken()) return;
  HTTPClient http;
  String url = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
    "/databases/(default)/documents/meters/home_meter?updateMask.fieldPaths=calibrate_zero";
  if (!http.begin(tls, url)) return;
  http.addHeader("Authorization", "Bearer " + idToken);
  http.addHeader("Content-Type", "application/json");
  String payload = "{\"fields\":{\"calibrate_zero\":{\"booleanValue\":false}}}";
  http.sendRequest("PATCH", payload);
  http.end();
}

void clearResetEnergyFlag() {
  if (WiFi.status() != WL_CONNECTED || !ensureFirebaseToken()) return;
  HTTPClient http;
  String url = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
    "/databases/(default)/documents/meters/home_meter?updateMask.fieldPaths=reset_energy";
  if (!http.begin(tls, url)) return;
  http.addHeader("Authorization", "Bearer " + idToken);
  http.addHeader("Content-Type", "application/json");
  String payload = "{\"fields\":{\"reset_energy\":{\"booleanValue\":false}}}";
  http.sendRequest("PATCH", payload);
  http.end();
}

bool fetchRemoteConfig() {
  if (WiFi.status() != WL_CONNECTED || !ensureFirebaseToken()) return false;
  HTTPClient http;
  const String url = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
    "/databases/(default)/documents/meters/home_meter";
  if (!http.begin(tls, url)) return false;
  http.addHeader("Authorization", "Bearer " + idToken);
  const int code = http.GET();
  const String response = http.getString();
  http.end();
  if (code == 404) {
    Serial.println("Meter document absent; relays remain OFF until first measurement.");
    return false;
  }
  if (code < 200 || code >= 300) {
    Serial.printf("Config read failed: HTTP %d\n", code);
    if (code == 401) idToken = "";
    return false;
  }
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
    roomNames[i] = firestoreStringField(response, "room" + String(i + 1) + "_name", roomNames[i]);
    relayEnabled[i] = firestoreBoolField(response, "relay" + String(i + 1), relayEnabled[i]);
  }
  applyRelays();

  const float newCutoff = firestoreDoubleField(response, "cutoff_a", currentCutoffA);
  const float newZmpt = firestoreDoubleField(response, "voltage_calib", zmptCalibration);
  if (fabs(newCutoff - currentCutoffA) > 0.001f || fabs(newZmpt - zmptCalibration) > 0.0001f) {
    currentCutoffA = newCutoff;
    zmptCalibration = newZmpt;
    saveCalibration();
    Serial.printf("Remote calibration updated: cutoff=%.2f, zmpt=%.4f\n", currentCutoffA, zmptCalibration);
  }

  const bool triggerZero = firestoreBoolField(response, "calibrate_zero", false);
  if (triggerZero) {
    Serial.println("Remote Tare requested from App!");
    autoZero();
    clearCalibrateZeroFlag();
  }

  const String newSsid = firestoreStringField(response, "wifi_ssid", "", 32);
  const String newPass = firestoreStringField(response, "wifi_password", "", 64);
  if (newSsid.length() > 0 && newSsid != activeSsid) {
    Serial.printf("Remote Wi-Fi update: SSID='%s'\n", newSsid.c_str());
    activeSsid = newSsid;
    activePass = newPass;
    prefs.putString("wifi_ssid", activeSsid);
    prefs.putString("wifi_pass", activePass);
    showMessage("Nouveau WiFi", activeSsid.c_str());
    delay(1500);
    WiFi.disconnect();
    WiFi.begin(activeSsid.c_str(), activePass.c_str());
  }

  const bool triggerReset = firestoreBoolField(response, "reset_energy", false);
  if (triggerReset) {
    Serial.println("Remote Energy Reset requested from App!");
    for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
      energyWh[i] = 0.0f;
      prefs.putFloat(("energy" + String(i)).c_str(), 0.0f);
    }
    showMessage("Energie", "Compteur a 0 kWh");
    clearResetEnergyFlag();
  }

  Serial.printf("Config: %s=%s | %s=%s | %s=%s\n",
    roomNames[0].c_str(), relayEnabled[0] ? "ON" : "OFF",
    roomNames[1].c_str(), relayEnabled[1] ? "ON" : "OFF",
    roomNames[2].c_str(), relayEnabled[2] ? "ON" : "OFF");
  return true;
}

RawReading sampleSignals(uint32_t windowMs) {
  double sumV = 0.0, sumV2 = 0.0;
  double sumI[CURRENT_COUNT] = {}, sumI2[CURRENT_COUNT] = {}, sumIV[CURRENT_COUNT] = {};
  uint32_t count = 0;
  uint32_t nextSample = micros();
  const uint32_t started = millis();
  while (millis() - started < windowMs) {
    while ((int32_t)(micros() - nextSample) < 0) delayMicroseconds(5);
    nextSample += SAMPLE_PERIOD_US;
    const float v = analogReadMilliVolts(VOLTAGE_PIN);
    sumV += v; sumV2 += (double)v * v;
    for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
      const float c = analogReadMilliVolts(CURRENT_PINS[i]);
      sumI[i] += c; sumI2[i] += (double)c * c; sumIV[i] += (double)c * v;
    }
    count++;
  }
  RawReading r = {};
  const double meanV = sumV / count;
  r.voltageRmsMv = sqrtf(max(0.0, sumV2 / count - meanV * meanV));
  r.samples = count;
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
    const double meanI = sumI[i] / count;
    r.currentRmsMv[i] = sqrtf(max(0.0, sumI2[i] / count - meanI * meanI));
    r.covarianceMv2[i] = sumIV[i] / count - meanI * meanV;
  }
  return r;
}

void saveCalibration() {
  prefs.putFloat("noise_v", voltageNoiseMv);
  prefs.putFloat("noise_c1", currentNoiseMv[0]);
  prefs.putFloat("noise_c2", currentNoiseMv[1]);
  prefs.putFloat("noise_c3", currentNoiseMv[2]);
  prefs.putFloat("cutoff_a", currentCutoffA);
  prefs.putFloat("zmpt_cal", zmptCalibration);
}

void loadCalibration() {
  voltageNoiseMv = prefs.getFloat("noise_v", 0.0f);
  currentNoiseMv[0] = prefs.getFloat("noise_c1", 0.0f);
  currentNoiseMv[1] = prefs.getFloat("noise_c2", 0.0f);
  currentNoiseMv[2] = prefs.getFloat("noise_c3", 0.0f);
  currentCutoffA = prefs.getFloat("cutoff_a", 0.85f);
  zmptCalibration = prefs.getFloat("zmpt_cal", 0.534f);
  Serial.printf("Loaded calib: V_noise=%.2f I1=%.2f I2=%.2f I3=%.2f | Cutoff=%.2f | ZMPT=%.4f\n",
    voltageNoiseMv, currentNoiseMv[0], currentNoiseMv[1], currentNoiseMv[2], currentCutoffA, zmptCalibration);
}

void autoZero() {
  showMessage("Calibration", "Zero en cours...");
  Serial.println("Auto-zero: measuring noise for 3 seconds.");
  const RawReading zero = sampleSignals(3000);
  voltageNoiseMv = zero.voltageRmsMv;
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) currentNoiseMv[i] = zero.currentRmsMv[i];
  saveCalibration();
  Serial.printf("Noise mV: V=%.2f I1=%.2f I2=%.2f I3=%.2f\n", voltageNoiseMv, currentNoiseMv[0], currentNoiseMv[1], currentNoiseMv[2]);
}

void updateMeasurements() {
  const RawReading r = sampleSignals(SAMPLE_WINDOW_MS);
  float measuredV = correctedRms(r.voltageRmsMv, voltageNoiseMv) / ADC_DIVIDER_RATIO * zmptCalibration;
  if (measuredV < VOLTAGE_CUTOFF_V) measuredV = 0.0f;
  voltageV = voltageV == 0.0f ? measuredV : voltageV + FILTER_ALPHA * (measuredV - voltageV);
  if (measuredV == 0.0f && voltageV < VOLTAGE_CUTOFF_V) voltageV = 0.0f;

  for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
    float measuredI = correctedRms(r.currentRmsMv[i], currentNoiseMv[i]) / (acs712MvPerAmp[i] * ADC_DIVIDER_RATIO);
    // Si le relais est ouvert (zone coupée), forcer le courant à 0 — EMI résiduel ignoré
    if (!relayEnabled[i]) measuredI = 0.0f;
    if (measuredI < currentCutoffA) measuredI = 0.0f;
    currentA[i] = currentA[i] == 0.0f ? measuredI : currentA[i] + FILTER_ALPHA * (measuredI - currentA[i]);
    if (measuredI == 0.0f && currentA[i] < currentCutoffA) currentA[i] = 0.0f;
    const float apparent = voltageV * currentA[i];
    float real = fabs(r.covarianceMv2[i]) * zmptCalibration /
      (acs712MvPerAmp[i] * ADC_DIVIDER_RATIO * ADC_DIVIDER_RATIO);
    if (real > apparent) real = apparent;
    if (apparent < 1.0f) real = 0.0f;
    powerW[i] = powerW[i] == 0.0f ? real : powerW[i] + FILTER_ALPHA * (real - powerW[i]);
    if (powerW[i] < 1.0f) powerW[i] = 0.0f;
  }

  const uint32_t now = millis();
  const float hours = lastMeasureMs == 0 ? 0.0f : (now - lastMeasureMs) / 3600000.0f;
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) energyWh[i] += powerW[i] * hours;
  lastMeasureMs = now;
  Serial.printf("V %.1f | I %.2f %.2f %.2f A | P %.0f %.0f %.0f W | Total %.0f W | %.5f kWh\n",
    voltageV, currentA[0], currentA[1], currentA[2], powerW[0], powerW[1], powerW[2], totalPower(), totalEnergyWh()/1000.0f);
}

void updateLcd() {
  if (millis() - lastLcdMs < 2200) return;
  lastLcdMs = millis();
  oled.clearDisplay();
  oled.setTextColor(SSD1306_WHITE);
  oled.setTextSize(1);
  if (lcdPage == 0) {
    oled.setCursor(0, 0); oled.println("SEM ENERGY - LIVE");
    oled.drawLine(0, 11, 127, 11, SSD1306_WHITE);
    oled.setTextSize(2);
    oled.setCursor(0, 18); oled.printf("%.1f V", voltageV);
    oled.setCursor(0, 43); oled.printf("%.0f W", totalPower());
    oled.setTextSize(1);
    oled.setCursor(102, 54); oled.print(WiFi.status() == WL_CONNECTED ? "WiFi" : "OFF");
  } else if (lcdPage == 1) {
    oled.setCursor(0, 0); oled.println("ZONES / RELAIS");
    oled.drawLine(0, 11, 127, 11, SSD1306_WHITE);
    oled.setTextSize(1);
    oled.setCursor(0, 18); oled.printf("%-8.8s %.2fA %s", roomNames[0].c_str(), currentA[0], relayEnabled[0] ? "ON" : "OFF");
    oled.setCursor(0, 34); oled.printf("%-8.8s %.2fA %s", roomNames[1].c_str(), currentA[1], relayEnabled[1] ? "ON" : "OFF");
    oled.setCursor(0, 50); oled.printf("%-8.8s %.2fA %s", roomNames[2].c_str(), currentA[2], relayEnabled[2] ? "ON" : "OFF");
  } else {
    oled.setCursor(0, 0); oled.println("ENERGIE TOTALE");
    oled.drawLine(0, 11, 127, 11, SSD1306_WHITE);
    oled.setTextSize(2);
    oled.setCursor(0, 23); oled.printf("%.4f", totalEnergyWh()/1000.0f);
    oled.setTextSize(1);
    oled.setCursor(0, 50); oled.print("kWh vers Firebase");
  }
  lcdPage = (lcdPage + 1) % 3;
  oled.display();
}

void loadEnergy() {
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) energyWh[i] = prefs.getFloat(("energy" + String(i)).c_str(), 0.0f);
}

void saveEnergy() {
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) prefs.putFloat(("energy" + String(i)).c_str(), energyWh[i]);
  lastSaveMs = millis();
}

void setup() {
  Serial.begin(115200);
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) {
    pinMode(RELAY_PINS[i], OUTPUT);
    relayEnabled[i] = true;
  }
  applyRelays();
  analogReadResolution(12);
  for (uint8_t i = 0; i < CURRENT_COUNT; i++) analogSetPinAttenuation(CURRENT_PINS[i], ADC_11db);
  analogSetPinAttenuation(VOLTAGE_PIN, ADC_11db);
  Wire.begin(SDA_PIN, SCL_PIN);
  if (!oled.begin(SSD1306_SWITCHCAPVCC, OLED_ADDRESS)) {
    Serial.println("OLED SSD1306 not detected at 0x3C.");
    while (true) delay(1000);
  }
  showMessage("SEM ENERGY METER", "OLED + Firebase");
  prefs.begin("sem-energy", false); 
  loadEnergy(); 
  loadCalibration();
  loadWiFiCredentials();
  tls.setInsecure(); // Prototype only: TLS encrypted, certificate not pinned.

  if (!credentialsConfigured()) {
    showMessage("Configuration", "Edit secrets.h");
    Serial.println("STOP: configure Wi-Fi and Firebase password in secrets.h.");
    while (true) delay(1000);
  }
  connectWiFi();
  startWebServer();
  autoZero();
  firebaseSignIn();
  fetchRemoteConfig();
  lastMeasureMs = lastLiveMs = lastHistoryMs = lastConfigMs = lastSaveMs = millis();
}

void loop() {
  if (WiFi.status() != WL_CONNECTED) connectWiFi();
  server.handleClient();
  updateMeasurements();
  updateLcd();
  const uint32_t now = millis();
  if (now - lastLiveMs >= FIREBASE_LIVE_MS) { if (sendFirestore(false)) lastLiveMs = now; }
  if (now - lastHistoryMs >= FIREBASE_HISTORY_MS) { if (sendFirestore(true)) lastHistoryMs = now; }
  if (now - lastConfigMs >= FIREBASE_CONFIG_MS) { fetchRemoteConfig(); lastConfigMs = now; }
  if (now - lastSaveMs >= SAVE_ENERGY_MS) saveEnergy();
  delay(50);
}
