package app.xolo.debug

import android.content.Context
import android.os.Build
import app.xolo.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Catches crashes, saves the details to a file, and lets the next launch show them
 * with a "Share" button. Then lets Android handle the crash as usual.
 */
object CrashReporter {

    private fun file(context: Context) = File(context.filesDir, "last_crash.txt")

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val report = buildString {
                    appendLine("Xolo crash report")
                    appendLine("Time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
                    appendLine(deviceSummary())
                    appendLine("Thread: ${thread.name}")
                    appendLine()
                    append(error.stackTraceToString())
                }
                file(appContext).writeText(report)
                XoloLog.writeNow("E", "Crash", report)
            } catch (_: Throwable) {
                // Never let the crash handler itself crash.
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** The saved crash report from last time, or null if there was none. */
    fun pending(context: Context): String? =
        file(context).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }

    fun clear(context: Context) {
        file(context).delete()
    }

    fun deviceSummary(): String =
        "App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), " +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
}
