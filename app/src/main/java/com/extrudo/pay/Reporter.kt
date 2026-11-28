package com.extrudo.pay

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Sends each payment to the Extrudo order script, keeps unsent ones in a
 * queue that survives restarts, and retries them when the network is back.
 * Also keeps a short log of what happened, shown in the app.
 */
object Reporter {
    private const val PREFS = "extrudo_pay"
    private const val MAX_LOG = 40
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var retryDelaySeconds = 5L
    private var retryScheduled = false

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun scriptUrl(ctx: Context) = prefs(ctx).getString("url", "")!!.trim()
    fun key(ctx: Context) = prefs(ctx).getString("key", "")!!.trim()
    fun smsOn(ctx: Context) = prefs(ctx).getBoolean("sms", false)

    /** Called for every notification or SMS that looks like money received. */
    fun report(ctx: Context, p: Payment, source: String, text: String, uniqueKey: String) {
        val app = ctx.applicationContext
        val id = sha("$source|$uniqueKey|${p.amount}").take(24)
        val item = JSONObject()
            .put("id", id).put("amount", p.amount).put("payer", p.payer).put("ref", p.ref)
            .put("source", source).put("text", text.take(300)).put("at", System.currentTimeMillis())
        synchronized(this) {
            val q = queue(app)
            for (i in 0 until q.length()) if (q.getJSONObject(i).optString("id") == id) return
            if (seen(app, id)) return
            // Paytm often updates the same notification; one report per amount per two minutes is enough.
            val recentKey = "recent:$source:${p.amount}"
            val now = System.currentTimeMillis()
            if (now - prefs(app).getLong(recentKey, 0) < 120_000) return
            prefs(app).edit().putLong(recentKey, now).apply()
            q.put(item)
            saveQueue(app, q)
        }
        log(app, "₹%.2f from %s (%s): sending".format(p.amount, p.payer.ifEmpty { "unknown" }, source))
        worker.execute { flush(app) }
    }

    /** Remembers a message that came from Paytm but wasn't understood. */
    fun unknown(ctx: Context, text: String) {
        val p = prefs(ctx)
        val arr = JSONArray(p.getString("unknown", "[]"))
        val out = JSONArray().put(JSONObject().put("at", System.currentTimeMillis()).put("text", text.take(300)))
        for (i in 0 until minOf(arr.length(), 9)) out.put(arr.get(i))
        p.edit().putString("unknown", out.toString()).apply()
    }

    fun retryNow(ctx: Context) = worker.execute { flush(ctx.applicationContext) }

    /** Checks the URL and key with the script, without touching any order. */
    fun test(ctx: Context, done: (String) -> Unit) {
        val app = ctx.applicationContext
        worker.execute {
            val msg = try {
                val r = post(app, JSONObject().put("action", "paymentReport").put("key", key(app)).put("test", true))
                when {
                    r.optBoolean("test") -> "Connected. The script accepted the key."
                    r.optString("error") == "bad_key" -> "The script refused the key. Copy it again from the Apps Script log."
                    else -> "Unexpected reply: ${r.toString().take(120)}"
                }
            } catch (e: Exception) {
                "Couldn't reach the script: ${e.message ?: e.javaClass.simpleName}"
            }
            log(app, "Test: $msg")
            done(msg)
        }
    }

    private fun flush(ctx: Context) {
        while (true) {
            val item = synchronized(this) { queue(ctx).let { if (it.length() > 0) it.getJSONObject(0) else null } } ?: break
            val label = "₹%.2f".format(item.getDouble("amount"))
            try {
                val body = JSONObject(item.toString()).put("action", "paymentReport").put("key", key(ctx))
                body.remove("at")
                val r = post(ctx, body)
                when {
                    r.optBoolean("ok") && r.optBoolean("repeat") -> log(ctx, "$label: same payment as order ${r.optString("order")}, already Paid")
                    r.optBoolean("ok") && r.optBoolean("matched") -> log(ctx, "$label: order ${r.optString("order")} marked Paid ✓")
                    r.optBoolean("ok") -> log(ctx, "$label: no matching order (${r.optString("reason")}). Check it by hand.")
                    r.optString("error") == "bad_key" -> log(ctx, "$label: the script refused the key. Fix it in Setup, then tap Send again.")
                    else -> throw IllegalStateException(r.optString("error", "no reply"))
                }
                if (r.optString("error") == "bad_key") return  // keep it queued until the key is fixed
                synchronized(this) {
                    val q = queue(ctx)
                    val rest = JSONArray()
                    for (i in 0 until q.length()) if (q.getJSONObject(i).optString("id") != item.optString("id")) rest.put(q.get(i))
                    saveQueue(ctx, rest)
                    markSeen(ctx, item.optString("id"))
                }
                retryDelaySeconds = 5
            } catch (e: Exception) {
                log(ctx, "$label: not sent yet (${e.message ?: e.javaClass.simpleName}). Retrying in ${retryDelaySeconds}s.")
                scheduleRetry(ctx)
                return
            }
        }
    }

    private fun scheduleRetry(ctx: Context) {
        if (retryScheduled) return
        retryScheduled = true
        val delay = retryDelaySeconds
        retryDelaySeconds = minOf(retryDelaySeconds * 3, 300)
        worker.schedule({ retryScheduled = false; flush(ctx) }, delay, TimeUnit.SECONDS)
    }

    /** POSTs to the Apps Script web app and follows its redirect to read the reply. */
    private fun post(ctx: Context, body: JSONObject): JSONObject {
        val url = scriptUrl(ctx)
        require(url.startsWith("https://script.google.com/")) { "Set the script URL in Setup" }
        var conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10_000
        conn.readTimeout = 25_000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "text/plain;charset=utf-8")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        var hops = 0
        while (conn.responseCode in 300..399 && hops++ < 4) {
            val next = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            conn = URL(next).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10_000
            conn.readTimeout = 25_000
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code")
        return try { JSONObject(text) } catch (e: Exception) { throw IllegalStateException("reply wasn't JSON") }
    }

    fun log(ctx: Context, line: String) {
        val p = prefs(ctx)
        synchronized(this) {
            val arr = JSONArray(p.getString("log", "[]"))
            val out = JSONArray().put(JSONObject().put("at", System.currentTimeMillis()).put("text", line))
            for (i in 0 until minOf(arr.length(), MAX_LOG - 1)) out.put(arr.get(i))
            p.edit().putString("log", out.toString()).apply()
        }
        listener?.invoke()
    }

    @Volatile var listener: (() -> Unit)? = null

    fun pending(ctx: Context) = queue(ctx).length()

    private fun queue(ctx: Context) = JSONArray(prefs(ctx).getString("queue", "[]"))
    private fun saveQueue(ctx: Context, q: JSONArray) = prefs(ctx).edit().putString("queue", q.toString()).apply()

    private fun seen(ctx: Context, id: String) = prefs(ctx).getString("seen", "")!!.split(',').contains(id)
    private fun markSeen(ctx: Context, id: String) {
        val list = prefs(ctx).getString("seen", "")!!.split(',').filter { it.isNotEmpty() }.takeLast(199) + id
        prefs(ctx).edit().putString("seen", list.joinToString(",")).apply()
    }

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
