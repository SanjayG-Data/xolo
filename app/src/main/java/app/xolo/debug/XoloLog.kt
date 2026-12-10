package app.xolo.debug

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Small rotating log kept in the app's private storage (two files of max 256 KB).
 *
 * PRIVACY: never log audio, images or what was said. Anything personal must go
 * through [v] (verbose), which only writes when the "Verbose log" switch is on.
 * Nothing is written to Android's system log (logcat).
 */
object XoloLog {
    private const val MAX_BYTES = 256 * 1024
    private const val PREFS = "xolo_debug"
    private const val KEY_VERBOSE = "verbose"

    private var dir: File? = null
    private var appContext: Context? = null
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "xolo-log").apply { isDaemon = true }
    }
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US) // used on executor only

    @Volatile var verbose: Boolean = false
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        dir = File(context.filesDir, "logs").apply { mkdirs() }
        verbose = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_VERBOSE, false)
    }

    fun setVerbose(on: Boolean) {
        verbose = on
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putBoolean(KEY_VERBOSE, on)?.apply()
        i("Log", "verbose=$on")
    }

    fun i(tag: String, msg: String) = write("I", tag, msg)
    fun w(tag: String, msg: String) = write("W", tag, msg)
    fun e(tag: String, msg: String, t: Throwable? = null) =
        write("E", tag, if (t == null) msg else "$msg\n${t.stackTraceToString()}")

    /** Personal content (transcripts, typed text). Only logged when verbose is on. */
    fun v(tag: String, msg: () -> String) {
        if (verbose) write("V", tag, msg())
    }

    private fun write(level: String, tag: String, msg: String) {
        val time = System.currentTimeMillis()
        val thread = Thread.currentThread().name
        executor.execute { append(format(time, level, tag, thread, msg)) }
    }

    /** Used by the crash handler: writes immediately on the calling thread. */
    fun writeNow(level: String, tag: String, msg: String) {
        synchronized(this) {
            append(format(System.currentTimeMillis(), level, tag, Thread.currentThread().name, msg))
        }
    }

    private fun format(time: Long, level: String, tag: String, thread: String, msg: String): String =
        synchronized(timeFormat) { "${timeFormat.format(Date(time))} $level/$tag [$thread] $msg" }

    private fun append(line: String) {
        val d = dir ?: return
        try {
            val current = File(d, "xolo.log")
            if (current.length() > MAX_BYTES) {
                val old = File(d, "xolo.1.log")
                old.delete()
                current.renameTo(old)
            }
            File(d, "xolo.log").appendText(line + "\n")
        } catch (_: Throwable) {
            // Logging must never crash the app.
        }
    }

    /** The newest part of the log (both files), at most [maxChars] characters. */
    fun readTail(maxChars: Int): String {
        val d = dir ?: return ""
        // Let pending writes finish first.
        try { executor.submit {}.get(2, TimeUnit.SECONDS) } catch (_: Throwable) {}
        val text = buildString {
            listOf("xolo.1.log", "xolo.log").forEach { name ->
                val f = File(d, name)
                if (f.exists()) append(f.readText())
            }
        }
        return if (text.length <= maxChars) text else "…(older lines cut)…\n" + text.takeLast(maxChars)
    }
}
