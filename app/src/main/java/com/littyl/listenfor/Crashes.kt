package com.littyl.listenfor

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

private const val KEEP_REPORTS = 20
private const val EVENT_LOG_BYTES = 64 * 1024
private const val STALL_MS = 5_000L

/** Small local files only. They leave the phone through Share diagnostics and nowhere else. */
internal object Crashes {
    fun directory(context: Context) = File(context.filesDir, "crashes")

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, "crash", "thread=${thread.name}\n${error.stackTraceToString()}") }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun header() =
        "time=${Instant.now()} app=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) " +
            "api=${Build.VERSION.SDK_INT} phone=${Build.MANUFACTURER} ${Build.MODEL}\n"

    @Synchronized
    fun write(context: Context, kind: String, text: String) {
        val dir = directory(context).apply { mkdirs() }
        File(dir, "$kind-${System.currentTimeMillis()}.txt").writeText(header() + text)
        dir.listFiles { f -> f.name != "events.log" }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(KEEP_REPORTS)
            ?.forEach { it.delete() }
    }

    private val events = java.util.concurrent.Executors.newSingleThreadExecutor { work ->
        Thread(work, "ListenFor events").apply { isDaemon = true }
    }

    /** One line per notable event: stops, capture faults, recoveries. */
    fun note(context: Context, kind: String, detail: String) {
        val app = context.applicationContext
        val line = "${Instant.now()} $kind $detail\n"
        events.execute {
            runCatching {
                val log = File(directory(app).apply { mkdirs() }, "events.log")
                if (log.length() > EVENT_LOG_BYTES)
                    log.writeText(log.readText().takeLast(EVENT_LOG_BYTES / 2))
                log.appendText(line)
            }
        }
    }

    /** Android 11+ remembers why earlier processes died, including ANRs. */
    fun exits(context: Context): JSONArray {
        val result = JSONArray()
        if (Build.VERSION.SDK_INT < 30) return result
        val reasons =
            context
                .getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 20)
        for (exit in reasons) {
            val row =
                JSONObject()
                    .put("time", Instant.ofEpochMilli(exit.timestamp).toString())
                    .put("reason", exit.reason)
                    .put("status", exit.status)
                    .put("importance", exit.importance)
                    .put("description", exit.description ?: JSONObject.NULL)
                    .put("pssKb", exit.pss)
                    .put("rssKb", exit.rss)
            if (exit.reason == ApplicationExitInfo.REASON_ANR)
                runCatching {
                    exit.traceInputStream?.bufferedReader()?.use {
                        val buffer = CharArray(EVENT_LOG_BYTES)
                        val n = it.read(buffer)
                        if (n > 0) row.put("trace", String(buffer, 0, n))
                    }
                }
            result.put(row)
        }
        return result
    }
}

/** Writes the main thread's stack when it stops answering. One report per stall. */
internal class AnrWatchdog(private val context: Context) : Thread("ListenFor ANR watchdog") {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var answered = 0L
    private val answer = Runnable { answered = SystemClock.uptimeMillis() }

    init {
        isDaemon = true
        priority = MIN_PRIORITY
    }

    override fun run() {
        var reported = false
        while (!isInterrupted) {
            val asked = SystemClock.uptimeMillis()
            main.post(answer)
            try {
                sleep(STALL_MS)
            } catch (_: InterruptedException) {
                return
            }
            // uptimeMillis stops during deep sleep, so a sleeping phone is not a stall.
            if (answered >= asked) reported = false
            else if (!reported) {
                reported = true
                val stack =
                    Looper.getMainLooper().thread.stackTrace.joinToString("\n") { "  at $it" }
                Log.e("ListenForAnr", "main thread stalled\n$stack")
                runCatching {
                    Crashes.write(context, "anr", "main thread stalled ${STALL_MS}ms\n$stack")
                }
            }
        }
    }
}
