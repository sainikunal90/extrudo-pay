package com.extrudo.pay

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Android hands this service every notification once you allow
 * "notification access" for Extrudo Pay. It looks only at Paytm's
 * notifications and ignores everything else.
 */
class PaymentListenerService : NotificationListenerService() {

    companion object {
        val PAYTM_PACKAGES = setOf(
            "net.one97.paytm",       // Paytm
            "com.paytm.business",    // Paytm for Business
        )
    }

    override fun onListenerConnected() {
        Reporter.retryNow(this)
    }

    override fun onListenerDisconnected() {
        // Samsung sometimes unbinds listeners; ask Android to connect us again.
        requestRebind(ComponentName(this, PaymentListenerService::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in PAYTM_PACKAGES) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val e = n.extras ?: return
        val parts = listOfNotNull(
            e.getCharSequence(Notification.EXTRA_TITLE),
            e.getCharSequence(Notification.EXTRA_TEXT),
            e.getCharSequence(Notification.EXTRA_BIG_TEXT),
            e.getCharSequence(Notification.EXTRA_SUB_TEXT),
        ).map { it.toString() } + (e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() } ?: emptyList())
        val text = parts.distinct().joinToString(" · ").trim()
        if (text.isEmpty()) return

        val payment = PaymentParser.parse(text)
        if (payment == null) {
            Reporter.unknown(this, text)
            return
        }
        val source = if (sbn.packageName == "com.paytm.business") "Paytm Business" else "Paytm"
        Reporter.report(this, payment, source, text, "${sbn.key}|${sbn.postTime}")
    }
}
