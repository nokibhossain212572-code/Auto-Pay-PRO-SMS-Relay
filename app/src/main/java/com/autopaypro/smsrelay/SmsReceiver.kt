package com.autopaypro.smsrelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val prefs = context.getSharedPreferences("relay", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("configured", false)) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isEmpty()) return
        val body = messages.joinToString("") { it.messageBody.orEmpty() }.trim()
        val address = messages.firstOrNull()?.originatingAddress.orEmpty()
        if (body.length !in 20..5000) return

        val identity = (address + " " + body).lowercase()
        val senderDigits = address.filter { it.isDigit() }
        val method = when {
            identity.contains("nagad") || senderDigits == "16167" || senderDigits.endsWith("16167") -> "Nagad"
            identity.contains("bkash") || senderDigits == "16247" || senderDigits.endsWith("16247") -> "bKash"
            else -> return
        }

        // Only queue SMS that has the complete minimum payment structure.
        if (!Regex("(?i)\\b(received|cash\\s*in)\\b").containsMatchIn(body)) return
        val trx = Regex("(?i)\\b(?:TrxID|TxnID)\\s*:?\\s*([A-Z0-9_-]{4,40})\\b")
            .find(body)?.groupValues?.get(1)?.uppercase() ?: return
        if (!Regex("(?i)(?:Amount\\s*:\\s*Tk|received\\s+Tk|Cash\\s*In\\s*Received\\.?\\s*Amount\\s*:\\s*Tk)\\s*[0-9,]+(?:\\.[0-9]{1,2})?").containsMatchIn(body)) return
        if (!Regex("(?i)(?:from\\s+|sender\\s*:\\s*|uddokta\\s*:\\s*)01[3-9][0-9]{8}").containsMatchIn(body)) return

        val data = Data.Builder()
            .putString("raw_message", body)
            .putString("sender", address)
            .putString("payment_method", method)
            .build()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SmsForwardWorker>()
            .setInputData(data)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        // A single transaction ID can only have one active forwarding job on this phone.
        WorkManager.getInstance(context).enqueueUniqueWork(
            "mfs-sms-$method-$trx",
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
