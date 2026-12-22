package com.devicemonitorpro

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest.permission.CAMERA
import android.Manifest.permission.POST_NOTIFICATIONS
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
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
    val trimmed = text.trimStart()
    if (!trimmed.startsWith("{")) {
        val hint = if (trimmed.startsWith("<")) "API returned HTML instead of JSON. Check backend URL/deployment and Render service logs." else "API returned an invalid response."
        throw IllegalStateException("$hint (HTTP $status)")
    }
    val json = try { JSONObject(text) } catch (_: Exception) {
        throw IllegalStateException("API response was not valid JSON (HTTP $status).")
    }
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

private fun configureUsageSync(context: Context, enabled: Boolean) {
    val work = WorkManager.getInstance(context)
    if (!enabled) { work.cancelUniqueWork("device-monitor-usage-sync"); return }
    val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val request = PeriodicWorkRequestBuilder<UsageSyncWorker>(15, TimeUnit.MINUTES).setConstraints(constraints).build()
    work.enqueueUniquePeriodicWork("device-monitor-usage-sync", ExistingPeriodicWorkPolicy.UPDATE, request)
}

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
    var cameraGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var notificationsGranted by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    var shareDialog by remember { mutableStateOf("") }
    var selectedShareText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Agree to connect this device to the admin panel.") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                locationGranted = hasLocation(context)
                usageGranted = hasUsage(context)
                cameraGranted = ContextCompat.checkSelfPermission(context, CAMERA) == PackageManager.PERMISSION_GRANTED
                notificationsGranted = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraGranted = it }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsGranted = it }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locationGranted = hasLocation(context)
        if (!locationGranted) locationConsent = false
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
                configureUsageSync(context, usage && hasUsage(context))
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

    LaunchedEffect(deviceToken, usageConsent, usageGranted) { if (deviceToken.isNotBlank()) { configureUsageSync(context, usageConsent && usageGranted); syncNow() } }

    if (shareDialog.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { shareDialog = ""; selectedShareText = "" },
            title = { Text(if (shareDialog == "sms") "Share selected SMS" else "Share selected call details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter only the details you want to share with the admin panel.")
                    OutlinedTextField(value = selectedShareText, onValueChange = { selectedShareText = it.take(2000) }, label = { Text("Selected details") }, minLines = 3)
                }
            },
            confirmButton = {
                TextButton(enabled = selectedShareText.isNotBlank() && !busy && deviceToken.isNotBlank(), onClick = {
                    val kind = if (shareDialog == "sms") "sms_shared" else "call_shared"
                    val payload = selectedShareText
                    shareDialog = ""
                    scope.launch {
                        busy = true
                        try {
                            withContext(Dispatchers.IO) {
                                request("/api/devices/telemetry", "POST", JSONObject().put("kind", kind).put("content", payload), deviceToken)
                            }
                            message = "Selected details shared with admin."
                        } catch (e: Exception) { message = e.message ?: "Sharing failed." }
                        finally { busy = false; selectedShareText = "" }
                    }
                }) { Text("SHARE SELECTED") }
            },
            dismissButton = { TextButton(onClick = { shareDialog = ""; selectedShareText = "" }) { Text("CANCEL") } }
        )
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF087F5B),
            secondary = Color(0xFF3867C8),
            background = Color(0xFFF5F7F8),
            surface = Color.White,
            onSurface = Color(0xFF17212B)
        )
    ) {
        val bg = Color(0xFFF5F7F8)
        val panel = Color.White
        val muted = Color(0xFF687582)
        val mint = Color(0xFF087F5B)
        Surface(Modifier.fillMaxSize(), color = bg) {
            LazyColumn(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(shape = RoundedCornerShape(15.dp), color = Color(0xFFE7F5EF), modifier = Modifier.size(46.dp)) {
                                Box(contentAlignment = androidx.compose.ui.Alignment.Center) { Text("◈", color = mint, fontSize = 27.sp) }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text("DEVICE MONITOR", color = Color(0xFF17212B), fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 1.sp)
                                Text("PRO  •  DEVICE CONTROL", color = muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                            }
                        }
                        Surface(color = Color(0xFFE7F5EF), shape = RoundedCornerShape(30.dp)) {
                            Text(if (deviceToken.isBlank()) "NOT CONNECTED" else "● CONNECTED", color = mint, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(if (deviceToken.isBlank()) "Connect your\ndevice securely." else "Your device.\nYour control.", color = Color(0xFF17212B), fontSize = 31.sp, lineHeight = 36.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("A clear, consent-first dashboard for device connection and activity sharing.", color = muted, fontSize = 13.sp, lineHeight = 19.sp)
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = panel,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("DEVICE OVERVIEW", color = mint, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text("LIVE STATUS", color = muted, fontSize = 9.sp, letterSpacing = 1.sp)
                            }
                            Text(if (deviceToken.isBlank()) "Ready to connect" else deviceModel(), color = Color(0xFF17212B), fontSize = 21.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            Text(if (deviceToken.isBlank()) "Your device has not been linked yet." else "Device ID  •  $deviceId", color = muted, fontSize = 11.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                StatusTile("LOCATION", if (locationConsent && locationGranted) "ON" else "OFF", Modifier.weight(1f), mint)
                                StatusTile("APP USAGE", if (usageConsent && usageGranted) "ON" else "OFF", Modifier.weight(1f), Color(0xFF8AB4F8))
                            }
                            if (deviceToken.isNotBlank()) {
                                Button(onClick = { syncNow() }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Text(if (busy) "SYNCING…" else "↻   SYNC DEVICE NOW", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(vertical = 5.dp))
                                }
                            }
                        }
                    }
                }
                if (deviceToken.isBlank()) {
                    item {
                        Surface(shape = RoundedCornerShape(22.dp), color = panel, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("SECURE ENROLLMENT", color = mint, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text("Connect this phone to your admin panel", color = Color(0xFF17212B), fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                Text("After you agree, the app sends a random installation ID, device brand/model and app version. It does not collect IMEI.", color = muted, fontSize = 12.sp, lineHeight = 18.sp)
                                Text("Location and app usage remain disabled until you separately enable them.", color = muted, fontSize = 12.sp, lineHeight = 18.sp)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(checked = agreed, onCheckedChange = { agreed = it }, enabled = !busy)
                                    Text("I understand and agree to register this device.", color = Color(0xFF17212B), fontSize = 12.sp)
                                }
                                Button(onClick = { connectDevice() }, enabled = agreed && !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Text(if (busy) "CONNECTING…" else "CONNECT DEVICE  →", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(vertical = 5.dp))
                                }
                            }
                        }
                    }
                }
                item {
                        Text("PRIVACY & SHARING CONTROLS", color = mint, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    }
                    item {
                        ShareCard(
                            title = "Location sharing",
                            subtitle = "Sends the last available Android location only when you press SYNC NOW. No hidden continuous tracking.",
                            enabled = locationConsent,
                            permission = if (locationGranted) "Android permission allowed" else "Android permission not allowed",
                            accent = mint,
                            busy = busy,
                            onToggle = { enabled ->
                                if (enabled && !hasLocation(context)) locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                else updateConsent(enabled, usageConsent)
                            }
                        )
                    }
                    item {
                        ShareCard(
                            title = "App usage summary",
                            subtitle = "With Usage Access enabled, an app-usage summary syncs in the background about every 15 minutes. Android may delay background work.",
                            enabled = usageConsent,
                            permission = if (usageGranted) "Android Usage Access allowed" else "Android Usage Access not allowed",
                            accent = Color(0xFF8AB4F8),
                            busy = busy,
                            onToggle = { enabled ->
                                if (enabled && !hasUsage(context)) {
                                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    message = "Enable Device Monitor Pro in Usage Access settings, then return and enable sharing again."
                                } else updateConsent(locationConsent, enabled)
                            }
                        )
                    }
                    item {
                        ShareCard("Camera permission", "Camera is available only for an action started visibly on this phone. No remote or background capture.", cameraGranted, if (cameraGranted) "Android permission allowed" else "Permission not granted", Color(0xFFB7791F), busy) { enabled ->
                            if (enabled) cameraPermission.launch(CAMERA) else message = "Revoke camera access in Android Settings > Apps > Device Monitor Pro > Permissions."
                        }
                    }
                    item {
                        ShareCard("Notifications", "Allows this app to show its own status notifications. It does not read other apps' notifications.", notificationsGranted, if (notificationsGranted) "Android permission allowed" else "Permission not granted", Color(0xFF3867C8), busy) { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= 33) notificationPermission.launch(POST_NOTIFICATIONS)
                            else if (!enabled) message = "Revoke notifications in Android Settings > Apps > Device Monitor Pro > Notifications."
                        }
                    }
                    item {
                        ShareCard("Share selected SMS", "Only message text you manually choose and enter will be sent to the admin activity feed. No inbox reading.", false, "Manual owner selection", Color(0xFFB54778), busy) { enabled ->
                            if (enabled && deviceToken.isNotBlank()) { shareDialog = "sms"; selectedShareText = "" } else message = "Connect this device before sharing selected SMS."
                        }
                    }
                    item {
                        ShareCard("Share selected call details", "Share only call details you manually enter. No automatic call-log access or upload.", false, "Manual owner selection", Color(0xFFB7791F), busy) { enabled ->
                            if (enabled && deviceToken.isNotBlank()) { shareDialog = "call"; selectedShareText = "" } else message = "Connect this device before sharing selected call details."
                        }
                    }
                    if (deviceToken.isNotBlank()) item {
                        Surface(color = Color(0xFFFFF1EF), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("DEVICE MANAGEMENT", color = Color(0xFFB42318), fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text("Disconnect this phone", color = Color(0xFF17212B), fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                Text("Unpairing revokes this device connection and stops future sharing.", color = muted, fontSize = 12.sp)
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { request("/api/devices/unpair", "POST", token = deviceToken) }
                                            WorkManager.getInstance(context).cancelUniqueWork("device-monitor-usage-sync")
                                            store.edit().clear().apply()
                                            ownerToken = ""; deviceToken = ""; deviceId = ""; agreed = false
                                            locationConsent = false; usageConsent = false
                                            message = "Device unpaired. It will stop sending data."
                                        } catch (e: Exception) { message = e.message ?: "Could not unpair device." }
                                    }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                                    Text("UNPAIR THIS DEVICE", color = Color(0xFFB42318))
                                }
                            }
                        }
                    }
                item {
                    Surface(color = Color(0xFFE7F5EF), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("●", color = mint, fontSize = 14.sp)
                            Text(message, color = Color(0xFF17212B), fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                }
                item {
                    Text("PRIVACY FIRST  •  You can stop sharing or unpair at any time. Camera and microphone are not remotely activated or recorded.", color = Color(0xFF687582), fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(horizontal = 3.dp, vertical = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun StatusTile(label: String, value: String, modifier: Modifier = Modifier, accent: Color) {
    Surface(modifier = modifier, color = Color(0xFFEAF3EF), shape = RoundedCornerShape(13.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = Color(0xFF687582), fontSize = 9.sp, letterSpacing = 1.sp)
            Text(value, color = accent, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }
    }
}

@Composable
private fun ShareCard(title: String, subtitle: String, enabled: Boolean, permission: String, accent: Color, busy: Boolean, onToggle: (Boolean) -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(title, color = Color(0xFF17212B), fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Switch(checked = enabled, onCheckedChange = onToggle, enabled = !busy)
            }
            Text(subtitle, color = Color(0xFF687582), fontSize = 12.sp, lineHeight = 18.sp)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(color = Color(0xFFEAF3EF), shape = RoundedCornerShape(30.dp)) {
                    Text(permission, color = accent, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
                Text(if (enabled) "SHARING ON" else "SHARING OFF", color = if (enabled) accent else Color(0xFF9AA8A0), fontSize = 9.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
    }
}
