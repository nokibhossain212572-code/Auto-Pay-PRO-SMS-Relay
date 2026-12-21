package com.devicemonitorpro

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private val Ink = Color(0xFF15251F)
private val Green = Color(0xFF087F5B)
private val Canvas = Color(0xFFF3F6F4)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DeviceMonitorApp() }
    }
}

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun hasUsageAccess(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    @Suppress("DEPRECATION")
    val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
    return mode == AppOpsManager.MODE_ALLOWED
}

@Composable
private fun DeviceMonitorApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var paired by remember { mutableStateOf(false) }
    var locationGranted by remember { mutableStateOf(hasLocationPermission(context)) }
    var usageGranted by remember { mutableStateOf(hasUsageAccess(context)) }
    var cameraGranted by remember { mutableStateOf(hasCameraPermission(context)) }
    var cameraNotice by remember { mutableStateOf("Camera is not active.") }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
        cameraNotice = if (granted) "Camera permission granted. No camera is running yet." else "Camera permission was not granted."
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                locationGranted = hasLocationPermission(context)
                usageGranted = hasUsageAccess(context)
                cameraGranted = hasCameraPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = Green, background = Canvas)) {
        Surface(Modifier.fillMaxSize(), color = Canvas) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Text("DEVICE MONITOR PRO", color = Green, fontSize = 12.sp)
                    Text("Your devices, clearly connected.", color = Ink, fontSize = 27.sp)
                    Text("Owner-controlled monitoring • Privacy first", color = Color.DarkGray)
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Device pairing", style = MaterialTheme.typography.titleLarge, color = Ink)
                            Text(if (paired) "Local demo pairing state only. Account pairing is not connected yet." else "Secure account pairing is not connected in this build yet.")
                            Button(onClick = { paired = !paired }) { Text(if (paired) "TURN OFF DEMO PAIRING" else "DEMO PAIRING") }
                        }
                    }
                }
                item {
                    Text("ANDROID PERMISSIONS", color = Green, fontSize = 12.sp)
                    PermissionActionCard(
                        "Location permission",
                        if (locationGranted) "Android location permission is allowed." else "Tap to request Android location permission.",
                        locationGranted,
                        "ALLOW LOCATION"
                    ) {
                        locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                    PermissionActionCard(
                        "App usage access",
                        if (usageGranted) "Usage access is enabled in Android Settings." else "Android does not show a normal popup for this. Open Usage Access settings and enable Device Monitor Pro.",
                        usageGranted,
                        "OPEN USAGE ACCESS SETTINGS"
                    ) {
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Camera permission", style = MaterialTheme.typography.titleLarge, color = Ink)
                            Text(if (cameraGranted) "Android camera permission is allowed." else "Camera permission is requested only when you tap the button.")
                            Text(cameraNotice, color = Color.Gray, fontSize = 12.sp)
                            Button(onClick = {
                                if (cameraGranted) cameraNotice = "Permission is already allowed. A visible camera preview is not implemented in this build."
                                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }) { Text(if (cameraGranted) "CAMERA PERMISSION GRANTED" else "REQUEST CAMERA PERMISSION") }
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(18.dp)) {
                            Text("Permission status", style = MaterialTheme.typography.titleLarge, color = Ink)
                            Text("Location: ${if (locationGranted) "Allowed" else "Not allowed"}")
                            Text("App usage: ${if (usageGranted) "Allowed" else "Not allowed"}")
                            Text("Camera: ${if (cameraGranted) "Allowed" else "Not allowed"}")
                            Text("Granting permission does not start tracking or camera capture.", color = Color.Gray, fontSize = 12.sp)
                        }
                    }
                }
                item {
                    Text("You stay in control. You can revoke permissions in Android Settings or uninstall the app at any time.", color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PermissionActionCard(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = Ink, style = MaterialTheme.typography.titleMedium)
                Text(if (granted) "ALLOWED" else "NOT ALLOWED", color = if (granted) Green else Color(0xFFB3261E), fontSize = 11.sp)
            }
            Text(description, color = Color.Gray, fontSize = 12.sp)
            if (!granted) Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}
