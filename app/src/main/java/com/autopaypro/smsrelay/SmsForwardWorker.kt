package com.autopaypro.smsrelay

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL

class SmsForwardWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("relay", Context.MODE_PRIVATE)
        val endpoint = prefs.getString("url", "")?.trim().orEmpty()
        val secret = prefs.getString("secret", "").orEmpty()
        val raw = inputData.getString("raw_message")?.trim().orEmpty()
        val method = inputData.getString("payment_method").orEmpty()
        val smsAddress = inputData.getString("sender").orEmpty()

        if (!isAllowedEndpoint(endpoint) || secret.length < 32) return Result.failure()
        if (raw.length !in 20..5000 || method !in setOf("bKash", "Nagad")) return Result.failure()

        // Require a real incoming-payment template, transaction ID, amount and payer.
        if (!Regex("(?i)\\b(received|cash\\s*in)\\b").containsMatchIn(raw)) return Result.failure()
        val trx = Regex("(?i)\\b(?:TrxID|TxnID)\\s*:?\\s*([A-Z0-9_-]{4,40})\\b")
            .find(raw)?.groupValues?.get(1)?.uppercase() ?: return Result.failure()
        val amountText = Regex(
            "(?i)(?:Amount\\s*:\\s*Tk|received\\s+Tk|Cash\\s*In\\s*Received\\.?\\s*Amount\\s*:\\s*Tk)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)"
        ).find(raw)?.groupValues?.get(1)?.replace(",", "") ?: return Result.failure()
        val amount = try { BigDecimal(amountText) } catch (_: Exception) { return Result.failure() }
        if (amount <= BigDecimal.ZERO || amount > BigDecimal("1000000")) return Result.failure()
        val payer = Regex(
            "(?i)(?:from\\s+|sender\\s*:\\s*|uddokta\\s*:\\s*)(01[3-9][0-9]{8})"
        ).find(raw)?.groupValues?.get(1) ?: return Result.failure()

        // Verify the selected gateway against the SMS sender/body before forwarding.
        val identity = (smsAddress + " " + raw).lowercase()
        val senderDigits = smsAddress.filter { it.isDigit() }
        val gatewayMatches = when (method) {
            "bKash" -> identity.contains("bkash") || senderDigits == "16247" || senderDigits.endsWith("16247")
            "Nagad" -> identity.contains("nagad") || senderDigits == "16167" || senderDigits.endsWith("16167")
            else -> false
        }
        if (!gatewayMatches) return Result.failure()

        val payload = JSONObject()
            .put("payment_method", method)
            .put("transaction_id", trx)
            .put("trx_id", trx)
            .put("amount", amount.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString())
            .put("sender_number", payer)
            .put("payer_number", payer)
            .put("sender", smsAddress)
            .put("raw_message", raw)

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("x-sms-relay-secret", secret)
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val responseText = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(4096) }.orEmpty()

            when {
                code in 200..299 -> {
                    val response = try { JSONObject(responseText) } catch (_: Exception) { null }
                    if (response?.optBoolean("ok", false) == true) Result.success()
                    else Result.retry()
                }
                code == 408 || code == 425 || code == 429 || code >= 500 -> Result.retry()
                else -> Result.failure()
            }
        } catch (_: Exception) {
            Result.retry()
        } finally {
            conn?.disconnect()
        }
    }

    private fun isAllowedEndpoint(value: String): Boolean {
        return try {
            val uri = java.net.URI(value)
            uri.scheme == "https" &&
                uri.host == "auto-pay-pro-api.nokibhossain212572.workers.dev" &&
                uri.path == "/api/add-balance/sms-webhook" &&
                uri.rawQuery == null && uri.rawUserInfo == null
        } catch (_: Exception) {
            false
        }
    }
}
