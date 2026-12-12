package com.iskcon.bbt

import android.content.Context
import android.os.Build
import com.iskcon.bbt.ui.screens.live.request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/**
 * Crash and error reports for testing and production. A crash is written to a small file the moment it happens
 * (the app is about to die, so nothing is sent then) and sent to POST /client-errors on the next start.
 * Unexpected non-fatal errors are queued the same way and sent after the next refresh.
 */
object CrashReporter {
    private const val FILE = "pending_error_reports.jsonl"
    private const val MAX_BYTES = 200_000L

    /** Current screen name, set by the UI, so a report says where it happened. */
    @Volatile var screen: String = ""

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { save(app, build("crash", error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Queue a non-fatal error (sent on the next flush). */
    fun record(context: Context, error: Throwable) {
        runCatching { save(context.applicationContext, build("error", error)) }
    }

    private fun build(kind: String, e: Throwable): JSONObject = JSONObject()
        .put("kind", kind)
        .put("message", (e.javaClass.name + ": " + (e.message ?: "")).take(2000))
        .put("stack", e.stackTraceToString().take(20000))
        .put("screen", screen)
        .put("appVersion", BuildConfig.VERSION_NAME)
        .put("versionCode", BuildConfig.VERSION_CODE)
        .put("device", "${Build.MANUFACTURER} ${Build.MODEL}".take(100))
        .put("android", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        .put("build", BuildConfig.ENV)
        .put("occurredAt", Instant.now().toString())

    @Synchronized
    private fun save(context: Context, report: JSONObject) {
        val f = File(context.filesDir, FILE)
        if (f.exists() && f.length() > MAX_BYTES) return // a crash loop must not fill the phone
        f.appendText(report.toString() + "\n")
    }

    /** Send queued reports (up to 20 at a time). Safe to call any time; failures keep the file for next time. */
    suspend fun flush(context: Context, token: String) {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return
        val lines = synchronized(this) { f.readLines().filter { it.isNotBlank() } }
        if (lines.isEmpty()) { f.delete(); return }
        val batch = lines.take(20)
        val reports = JSONArray()
        batch.forEach { line -> runCatching { reports.put(JSONObject(line)) } }
        request("/client-errors", token, JSONObject().put("reports", reports))
        synchronized(this) {
            val now = f.readLines().filter { it.isNotBlank() }
            val rest = now.drop(batch.size)
            if (rest.isEmpty()) f.delete() else f.writeText(rest.joinToString("\n", postfix = "\n"))
        }
    }
}
