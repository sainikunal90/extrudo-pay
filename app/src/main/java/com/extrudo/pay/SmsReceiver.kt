package com.extrudo.pay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Reads bank SMS for UPI credits, only when switched on in the app. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION || !Reporter.smsOn(context)) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        val sender = parts[0].originatingAddress ?: ""
        // Bank and UPI SMS come from short sender IDs like "AX-KOTAKB", never a phone number.
        if (sender.any { it.isLetter() }.not()) return
        val text = parts.joinToString("") { it.messageBody ?: "" }
        if (!text.contains("upi", ignoreCase = true) && !text.contains("credited", ignoreCase = true)) return
        val payment = PaymentParser.parse(text) ?: return
        Reporter.report(context, payment, "Bank SMS", text, "$sender|${parts[0].timestampMillis}")
    }
}
