package com.extrudo.pay

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One screen: setup, status checks and a log of recent payments. */
class MainActivity : Activity() {

    private lateinit var urlField: EditText
    private lateinit var keyField: EditText
    private lateinit var smsBox: CheckBox
    private lateinit var accessStatus: TextView
    private lateinit var batteryStatus: TextView
    private lateinit var logView: TextView
    private lateinit var unknownView: TextView
    private val time = SimpleDateFormat("d MMM, HH:mm:ss", Locale("en", "IN"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(16)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, dp(32))
        }
        col.addView(heading("Extrudo Pay", 24f))
        col.addView(body("Reads Paytm's \"payment received\" notifications and tells your Extrudo website, so the customer's order is marked Paid within seconds."))

        col.addView(heading("1. Connect to your website", 18f))
        urlField = field("Web app URL (ends in /exec)", InputType.TYPE_TEXT_VARIATION_URI)
        keyField = field("Extrudo Pay key", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        col.addView(urlField)
        col.addView(keyField)
        col.addView(button("Save and test connection") { saveAndTest() })

        col.addView(heading("2. Allow notification access", 18f))
        accessStatus = body("")
        col.addView(accessStatus)
        col.addView(body("On Android 13 and later, first open App info for Extrudo Pay, tap ⋮ (top right) and choose \"Allow restricted settings\"."))
        col.addView(button("Open App info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        col.addView(button("Open notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })

        col.addView(heading("3. Keep it running", 18f))
        batteryStatus = body("")
        col.addView(batteryStatus)
        col.addView(button("Turn off battery limits for Extrudo Pay") { askBatteryExemption() })
        col.addView(body("Also on Samsung: Settings › Battery › Background usage limits › Never sleeping apps › add Extrudo Pay."))

        col.addView(heading("Optional: bank SMS", 18f))
        smsBox = CheckBox(this).apply {
            text = "Also read UPI credit SMS from my bank"
            setOnCheckedChangeListener { _, on -> setSms(on) }
        }
        col.addView(smsBox)

        col.addView(heading("Recent activity", 18f))
        col.addView(button("Send waiting payments now") { Reporter.retryNow(this); refresh() })
        logView = body("").apply { setTextIsSelectable(true) }
        col.addView(logView)

        col.addView(heading("Paytm messages not understood", 18f))
        col.addView(body("If a payment shows here instead of above, copy the text and send it to whoever maintains the app so the reader can be updated."))
        unknownView = body("").apply { setTextIsSelectable(true) }
        col.addView(unknownView)

        setContentView(ScrollView(this).apply { addView(col); isFillViewport = true })

        val p = Reporter.prefs(this)
        urlField.setText(p.getString("url", ""))
        keyField.setText(p.getString("key", ""))
        smsBox.isChecked = p.getBoolean("sms", false)
    }

    override fun onResume() {
        super.onResume()
        Reporter.listener = { runOnUiThread { refresh() } }
        refresh()
    }

    override fun onPause() {
        Reporter.listener = null
        super.onPause()
    }

    private fun saveAndTest() {
        Reporter.prefs(this).edit()
            .putString("url", urlField.text.toString().trim())
            .putString("key", keyField.text.toString().trim())
            .apply()
        Toast.makeText(this, "Saved. Testing…", Toast.LENGTH_SHORT).show()
        Reporter.test(this) { msg -> runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); refresh() } }
        Reporter.retryNow(this)
    }

    private fun setSms(on: Boolean) {
        Reporter.prefs(this).edit().putBoolean("sms", on).apply()
        if (on && checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            smsBox.isChecked = false
            Toast.makeText(this, "SMS permission not given. If Android blocks it, allow restricted settings in App info first.", Toast.LENGTH_LONG).show()
        }
    }

    private fun askBatteryExemption() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun refresh() {
        val access = hasNotificationAccess()
        accessStatus.text = if (access) "✓ Notification access is on." else "✗ Notification access is off. Payments can't be read until you turn it on."
        accessStatus.setTextColor(if (access) 0xFF1E7F3C.toInt() else 0xFFB3261E.toInt())
        val pm = getSystemService(PowerManager::class.java)
        val free = pm.isIgnoringBatteryOptimizations(packageName)
        batteryStatus.text = if (free) "✓ Battery limits are off for this app." else "✗ Android may pause this app to save battery."
        batteryStatus.setTextColor(if (free) 0xFF1E7F3C.toInt() else 0xFFB3261E.toInt())

        val p = Reporter.prefs(this)
        val waiting = Reporter.pending(this)
        val lines = JSONArray(p.getString("log", "[]")).let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { "${time.format(Date(it.getLong("at")))}  ${it.getString("text")}" }
        }
        logView.text = (if (waiting > 0) "$waiting payment(s) waiting to be sent.\n\n" else "") +
            (lines.joinToString("\n\n").ifEmpty { "Nothing yet. Payments appear here as they arrive." })
        val unknown = JSONArray(p.getString("unknown", "[]")).let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { "${time.format(Date(it.getLong("at")))}\n${it.getString("text")}" }
        }
        unknownView.text = unknown.joinToString("\n\n").ifEmpty { "None." }
    }

    private fun hasNotificationAccess(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, PaymentListenerService::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun heading(t: String, size: Float) = TextView(this).apply {
        text = t
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(6))
    }

    private fun body(t: String) = TextView(this).apply {
        text = t
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun field(hint: String, variation: Int) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or variation
        isSingleLine = true
    }

    private fun button(t: String, onClick: (View) -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener(onClick)
    }
}
