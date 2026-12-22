package com.devicemonitorpro

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val API = "https://device-monitor-pro-api.onrender.com"
private val Ink = Color(0xFF15251F)
private val Green = Color(0xFF087F5B)
private val Canvas = Color(0xFFF3F6F4)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DeviceMonitorApp() }
    }
}

private fun request(path: String, method: String = "GET", body: JSONObject? = null, token: String? = null): JSONObject {
    val connection = (URL(API + path).openConnection() as HttpURLConnection)
    connection.requestMethod = method
    connection.connectTimeout = 20000
    connection.readTimeout = 20000
    connection.setRequestProperty("Content-Type", "application/json")
    if (!token.isNullOrBlank()) connection.setRequestProperty("Authorization", "Bearer $token")
    if (body != null) {
        connection.doOutput = true
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
    }
    val status = connection.responseCode
    val stream = if (status in 200..299) connection.inputStream else connection.errorStream
    val text = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
    connection.disconnect()
    val json = JSONObject(text)
    if (status !in 200..299) throw IllegalStateException(json.optString("error", "Server error ($status)"))
    return json
}

private fun prefs(context: Context) = context.getSharedPreferences("device_monitor_secure_state", Context.MODE_PRIVATE)
private fun hasLocation(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun hasUsage(context: Context): Boolean {
    val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    @Suppress("DEPRECATION")
    return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
}

private fun deviceModel() = "${Build.MANUFACTURER} ${Build.MODEL}".take(120)

@Composable
private fun DeviceMonitorApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val store = remember { prefs(context) }
    var ownerToken by remember { mutableStateOf("") }
    var agreed by remember { mutableStateOf(false) }
    var deviceToken by remember { mutableStateOf(store.getString("device_token", "") ?: "") }
    var deviceId by remember { mutableStateOf(store.getString("device_id", "") ?: "") }
    var locationConsent by remember { mutableStateOf(store.getBoolean("location_consent", false)) }
    var usageConsent by remember { mutableStateOf(store.getBoolean("usage_consent", false)) }
    var locationGranted by remember { mutableStateOf(hasLocation(context)) }
    var usageGranted by remember { mutableStateOf(hasUsage(context)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Agree to connect this device to the admin panel.") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                locationGranted = hasLocation(context)
                usageGranted = hasUsage(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locationGranted = hasLocation(context)
        if (!locationGranted) locationConsent = false
    }

    fun saveSession(owner: String, device: String, id: String) {
        ownerToken = owner; deviceToken = device; deviceId = id
        store.edit().putString("owner_token", owner).putString("device_token", device).putString("device_id", id).apply()
    }

    fun connectDevice() {
        if (busy || !agreed) return
        busy = true
        scope.launch {
            try {
                var installId = store.getString("installation_id", null)
                if (installId.isNullOrBlank()) {
                    installId = UUID.randomUUID().toString()
                    store.edit().putString("installation_id", installId).apply()
                }
                val result = withContext(Dispatchers.IO) {
                    request("/api/devices/register", "POST",
                        JSONObject().put("installationId", installId)
                            .put("name", "Device Monitor - " + Build.MODEL).put("model", deviceModel()).put("appVersion", BuildConfig.VERSION_NAME))
                }
                deviceToken = result.getString("deviceToken")
                deviceId = result.getJSONObject("device").getString("id")
                store.edit().putString("device_token", deviceToken).putString("device_id", deviceId).putBoolean("enrollment_agreed", true).apply()
                message = "Device connected successfully."
            } catch (e: Exception) { message = e.message ?: "Could not connect to server." }
            finally { busy = false }
        }
    }
    fun updateConsent(location: Boolean, usage: Boolean) {
        if (deviceToken.isBlank() || deviceId.isBlank()) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    request("/api/devices/consent", "POST",
                        JSONObject().put("location", location).put("usage", usage), deviceToken)
                }
                locationConsent = location; usageConsent = usage
                store.edit().putBoolean("location_consent", location).putBoolean("usage_consent", usage).apply()
                message = "Your sharing choices have been saved."
            } catch (e: Exception) { message = e.message ?: "Consent update failed." }
            finally { busy = false }
        }
    }

    fun syncNow() {
        if (deviceToken.isBlank()) return
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val battery = (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
                    request("/api/devices/heartbeat", "POST",
                        JSONObject().put("batteryPercent", battery).put("model", deviceModel()).put("appVersion", BuildConfig.VERSION_NAME), deviceToken)
                    var sent = 0
                    if (locationConsent && hasLocation(context)) {
                        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                        val loc = try {
                            manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                        } catch (_: SecurityException) { null }
                        if (loc != null) {
                            request("/api/devices/telemetry", "POST",
                                JSONObject().put("kind", "location").put("latitude", loc.latitude)
                                    .put("longitude", loc.longitude).put("accuracyMeters", loc.accuracy.toDouble()), deviceToken)
                            sent++
                        }
                    }
                    if (usageConsent && hasUsage(context)) {
                        val now = System.currentTimeMillis()
                        val stats = (context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager)
                            .queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - TimeUnit.DAYS.toMillis(1), now)
                            .filter { it.totalTimeInForeground > 0 && it.packageName != context.packageName }
                            .sortedByDescending { it.totalTimeInForeground }.take(10)
                        for (item in stats) {
                            request("/api/devices/telemetry", "POST",
                                JSONObject().put("kind", "usage_summary").put("packageName", item.packageName)
                                    .put("durationMinutes", TimeUnit.MILLISECONDS.toMinutes(item.totalTimeInForeground).toInt().coerceAtMost(1440))
                                    .put("day", LocalDate.now().toString()), deviceToken)
                            sent++
                        }
                    }
                    "Device heartbeat sent. Telemetry records sent: $sent"
                }
                message = result
            } catch (e: Exception) { message = e.message ?: "Sync failed." }
            finally { busy = false }
        }
    }

    LaunchedEffect(deviceToken) { if (deviceToken.isNotBlank()) syncNow() }

    MaterialTheme(colorScheme = lightColorScheme(primary = Green, background = Canvas)) {
        Surface(Modifier.fillMaxSize(), color = Canvas) {
            LazyColumn(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Text("DEVICE MONITOR PRO", color = Green, fontSize = 12.sp)
                    Text("Your devices, clearly connected.", color = Ink, fontSize = 27.sp)
                    Text("Transparent, owner-approved device sharing.", color = Color.DarkGray)
                }
                if (deviceToken.isBlank()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Connect this device", style = MaterialTheme.typography.titleLarge, color = Ink)
                                Text("After you agree, a random installation ID, phone brand/model and app version will be sent to the administrator. IMEI is not collected.", fontSize = 13.sp, color = Color.DarkGray)
                                Text("Location and app usage stay off unless you separately enable them.", fontSize = 12.sp, color = Color.Gray)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(checked = agreed, onCheckedChange = { agreed = it }, enabled = !busy)
                                    Text("I understand and agree to register this device.")
                                }
                                Button(onClick = { connectDevice() }, enabled = agreed && !busy, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (busy) "Connecting…" else "CONNECT & AGREE")
                                }
                            }
                        }
                    }
                } else {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Create account / Sign in", style = MaterialTheme.typography.titleLarge, color = Ink)
                                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(password, { password = it }, label = { Text("Password (12+ characters)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(enabled = !busy, onClick = { account(true) }) { Text("Create account") }
                                    OutlinedButton(enabled = !busy, onClick = { account(false) }) { Text("Sign in") }
                                }
                                Text("After sign-in, this phone is registered to your account and appears in the platform admin device list.", fontSize = 12.sp, color = Color.Gray)
                            }
                        }
                    }
                } else {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Connected device", style = MaterialTheme.typography.titleLarge, color = Ink)
                                Text(deviceModel())
                                Text("Device ID: $deviceId", fontSize = 11.sp, color = Color.Gray)
                                Button(onClick = { syncNow() }, enabled = !busy) { Text(if (busy) "Working…" else "SYNC NOW") }
                                OutlinedButton(onClick = {
                                    store.edit().clear().apply()
                                    ownerToken = ""; deviceToken = ""; deviceId = ""
                                    locationConsent = false; usageConsent = false
                                    message = "Signed out on this phone. Previously shared records remain in the admin audit history."
                                }) { Text("Sign out on this phone") }
                            }
                        }
                    }
                    item {
                        Text("OPTIONAL DATA SHARING", color = Green, fontSize = 12.sp)
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Location sharing", style = MaterialTheme.typography.titleMedium, color = Ink)
                                Text("When enabled, the app sends the last location available from Android only when you press SYNC NOW. No hidden or continuous tracking.", fontSize = 12.sp, color = Color.Gray)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(if (locationConsent) "Sharing approved" else "Not sharing")
                                    Switch(checked = locationConsent, enabled = !busy, onCheckedChange = { enabled ->
                                        if (enabled && !hasLocation(context)) locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                        else updateConsent(enabled, usageConsent)
                                    })
                                }
                                Text("Android location permission: ${if (locationGranted) "Allowed" else "Not allowed"}", fontSize = 11.sp)
                            }
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("App usage summary", style = MaterialTheme.typography.titleMedium, color = Ink)
                                Text("When enabled, the top app package names and foreground minutes from the last 24 hours are sent only when you press SYNC NOW.", fontSize = 12.sp, color = Color.Gray)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(if (usageConsent) "Sharing approved" else "Not sharing")
                                    Switch(checked = usageConsent, enabled = !busy, onCheckedChange = { enabled ->
                                        if (enabled && !hasUsage(context)) {
                                            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            message = "Enable Device Monitor Pro in Usage Access settings, then return and enable sharing again."
                                        } else updateConsent(locationConsent, enabled)
                                    })
                                }
                                Text("Android Usage Access: ${if (usageGranted) "Allowed" else "Not allowed"}", fontSize = 11.sp)
                            }
                        }
                    }
                    item {
                        OutlinedButton(onClick = {
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { request("/api/devices/$deviceId", "DELETE", token = deviceToken) }
                                    store.edit().clear().apply()
                                    ownerToken = ""; deviceToken = ""; deviceId = ""
                                    message = "Device unpaired. The server will reject further uploads from this device."
                                } catch (e: Exception) { message = e.message ?: "Could not unpair device." }
                            }
                        }, enabled = !busy) { Text("UNPAIR THIS DEVICE") }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE7F3ED))) {
                        Text(message, modifier = Modifier.padding(14.dp), color = Ink)
                    }
                }
                item {
                    Text("You can turn off sharing or unpair at any time. Camera and microphone are not remotely activated or recorded.", color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
    }
}
