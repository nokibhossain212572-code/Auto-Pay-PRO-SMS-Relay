package com.devicemonitorpro

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class UsageSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("device_monitor_secure_state", Context.MODE_PRIVATE)
        val token = prefs.getString("device_token", "").orEmpty()
        if (token.isBlank() || !prefs.getBoolean("usage_consent", false)) return Result.success()
        val ops = applicationContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val allowed = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), applicationContext.packageName) == AppOpsManager.MODE_ALLOWED
        if (!allowed) return Result.success()
        return try {
            val now = System.currentTimeMillis()
            val manager = applicationContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val stats = manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - TimeUnit.DAYS.toMillis(1), now)
                .filter { it.totalTimeInForeground > 0 && it.packageName != applicationContext.packageName }
                .sortedByDescending { it.totalTimeInForeground }.take(20)
            for (item in stats) {
                post(token, JSONObject().put("kind", "usage_summary").put("packageName", item.packageName)
                    .put("durationMinutes", TimeUnit.MILLISECONDS.toMinutes(item.totalTimeInForeground).toInt().coerceAtMost(1440))
                    .put("day", LocalDate.now().toString()))
            }
            val events = manager.queryEvents(now - TimeUnit.HOURS.toMillis(24), now)
            val event = UsageEvents.Event()
            var currentPackage: String? = null
            var currentSince: Long? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && event.packageName != applicationContext.packageName) {
                    currentPackage = event.packageName
                    currentSince = event.timeStamp
                } else if (event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND && event.packageName == currentPackage) {
                    currentPackage = null
                    currentSince = null
                }
            }
            if (!currentPackage.isNullOrBlank()) {
                post(token, JSONObject().put("kind", "usage_current").put("packageName", currentPackage)
                    .put("since", currentSince ?: now).put("observedAt", now))
            }
            Result.success()
        } catch (_: Exception) { Result.retry() }
    }

    private fun post(token: String, body: JSONObject) {
        val c = URL("https://device-monitor-pro-api.onrender.com/api/devices/telemetry").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15000
        c.readTimeout = 15000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Authorization", "Bearer $token")
        c.doOutput = true
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = c.responseCode
        if (status !in 200..299) throw IllegalStateException("Telemetry upload failed: $status")
        c.inputStream?.close()
        c.disconnect()
    }
}
