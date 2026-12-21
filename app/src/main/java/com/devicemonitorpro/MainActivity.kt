package com.devicemonitorpro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF15251F)
private val Green = Color(0xFF087F5B)
private val Canvas = Color(0xFFF3F6F4)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DeviceMonitorApp() }
    }
}

@Composable
private fun DeviceMonitorApp() {
    var paired by remember { mutableStateOf(false) }
    var consentLocation by remember { mutableStateOf(false) }
    var consentUsage by remember { mutableStateOf(false) }
    var cameraActive by remember { mutableStateOf(false) }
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
                            Text(if (paired) "This device is paired locally (demo state)." else "Pair this phone with your account using a one-time code.")
                            Button(onClick = { paired = !paired }) {
                                Text(if (paired) "UNPAIR DEVICE" else "START SECURE PAIRING")
                            }
                        }
                    }
                }
                item {
                    Text("PERMISSIONS & SHARING", color = Green, fontSize = 12.sp)
                    PermissionCard("Location sharing", "Share location only after the device owner enables it.", consentLocation) { consentLocation = it }
                    PermissionCard("App usage summary", "Share screen-time summaries only after the owner opts in.", consentUsage) { consentUsage = it }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Camera session", style = MaterialTheme.typography.titleLarge, color = Ink)
                            Text("Camera is never accessed in the background. Start a visible local preview only after explicit confirmation.")
                            if (cameraActive) {
                                Text("● CAMERA SESSION ACTIVE", color = Color(0xFFB3261E))
                                Button(onClick = { cameraActive = false }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E))) { Text("STOP CAMERA SESSION") }
                            } else {
                                Button(onClick = { cameraActive = true }, enabled = paired) { Text("START VISIBLE CAMERA SESSION") }
                            }
                            if (!paired) Text("Pair the device first.", color = Color.Gray)
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(18.dp)) {
                            Text("Device status", style = MaterialTheme.typography.titleLarge, color = Ink)
                            Text("Battery • Network • Last sync", color = Color.Gray)
                            Text("Waiting for secure account pairing and API configuration.")
                        }
                    }
                }
                item {
                    Text("You stay in control. Revoke permissions in Android Settings or unpair this device at any time.", color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(title: String, description: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, style = MaterialTheme.typography.titleMedium)
                Text(description, color = Color.Gray, fontSize = 12.sp)
            }
            Switch(checked = enabled, onCheckedChange = onChange)
        }
    }
}
