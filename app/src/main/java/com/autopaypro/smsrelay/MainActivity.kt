package com.autopaypro.smsrelay

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    private lateinit var pairingCode: EditText
    private lateinit var deviceName: EditText
    private lateinit var status: TextView

    companion object {
        private const val API = "https://auto-pay-pro-api.nokibhossain212572.workers.dev"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("relay", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFFF5F7F6.toInt())
        }
        fun text(value: String, size: Float = 16f, bold: Boolean = false) = TextView(this).apply {
            text = value; textSize = size; setTextColor(0xFF17352B.toInt())
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 8, 0, 8)
        }
        root.addView(text("Auto Pay PRO SMS Relay", 23f, true))
        root.addView(text("bKash ও Nagad-এর incoming payment SMS সার্ভারে পাঠিয়ে সঙ্গে সঙ্গে যাচাই করবে।", 15f))
        root.addView(text("Admin Panel থেকে তৈরি করা Pairing Code এখানে দিন।", 14f, true))
        pairingCode = EditText(this).apply {
            setSingleLine(true); hint = "Pairing Code"
        }
        root.addView(pairingCode, ViewGroup.LayoutParams(-1, -2))
        deviceName = EditText(this).apply {
            setSingleLine(true); hint = "Device name"; setText("Auto Pay PRO SMS Phone")
        }
        root.addView(deviceName, ViewGroup.LayoutParams(-1, -2))
        val pair = Button(this).apply { text = "PAIR THIS PHONE" }
        root.addView(pair)
        val permission = Button(this).apply { text = "GRANT SMS PERMISSION" }
        root.addView(permission)
        val revoke = Button(this).apply { text = "UNPAIR THIS PHONE" }
        root.addView(revoke)
        status = text(
            if (!prefs.getString("device_token", "").isNullOrBlank()) "ফোন Pair করা আছে। SMS Relay প্রস্তুত।"
            else "প্রথমে Admin Panel → SMS Manager থেকে Pairing Code তৈরি করুন।",
            14f
        )
        root.addView(status)
        root.addView(text("শুধু নিজের bKash/Nagad পেমেন্ট গ্রহণকারী ফোনে ব্যবহার করুন। OTP/PIN কখনো দেবেন না। ফোনে Internet ও SMS permission চালু রাখুন।", 13f))

        pair.setOnClickListener {
            val code = pairingCode.text.toString().trim()
            val name = deviceName.text.toString().trim().ifBlank { "Auto Pay PRO SMS Phone" }
            if (!code.matches(Regex("[A-Za-z0-9_-]{10,40}"))) {
                status.text = "সঠিক Pairing Code দিন।"
            } else {
                status.text = "ফোন Pair করা হচ্ছে…"
                Thread {
                    var connection: HttpURLConnection? = null
                    try {
                        connection = (URL("$API/api/sms-bridge/pair").openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 12000
                            readTimeout = 15000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json; charset=utf-8")
                            setRequestProperty("Accept", "application/json")
                        }
                        val payload = JSONObject().put("code", code).put("device_name", name)
                        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                        val httpCode = connection.responseCode
                        val responseText = (if (httpCode in 200..299) connection.inputStream else connection.errorStream)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(4096) }.orEmpty()
                        val response = JSONObject(responseText.ifBlank { "{}" })
                        if (httpCode in 200..299 && response.optBoolean("ok", false)) {
                            val token = response.optString("device_token")
                            if (token.length < 40) throw IllegalStateException("Server did not return a valid device token")
                            prefs.edit().putString("device_token", token).putString("device_name", name)
                                .putBoolean("configured", true).apply()
                            runOnUiThread {
                                pairingCode.text.clear()
                                status.text = "ফোন সফলভাবে Pair হয়েছে। এখন SMS permission দিন।"
                            }
                        } else {
                            val message = response.optString("error", "Pairing failed (HTTP $httpCode)")
                            runOnUiThread { status.text = message }
                        }
                    } catch (e: Exception) {
                        runOnUiThread { status.text = "Pairing error: ${e.message ?: "Network error"}" }
                    } finally { connection?.disconnect() }
                }.start()
            }
        }
        permission.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECEIVE_SMS), 101)
            } else status.text = "SMS permission চালু আছে।"
        }
        revoke.setOnClickListener {
            prefs.edit().remove("device_token").putBoolean("configured", false).apply()
            status.text = "এই ফোনের token মুছে ফেলা হয়েছে। Admin Panel থেকেও device revoke করুন।"
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) status.text =
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) "SMS permission granted."
            else "SMS permission denied."
    }
}
