package app.xolo.debug

import android.content.Context
import android.content.Intent

/** GitHub issues accept up to 65,536 characters; stay below that so a log can be pasted there. */
private const val MAX_SHARE_CHARS = 60_000

fun shareText(context: Context, subject: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text.take(MAX_SHARE_CHARS))
    }
    context.startActivity(Intent.createChooser(send, subject))
}

fun buildDebugReport(context: Context): String {
    val crash = CrashReporter.pending(context)
    val header = buildString {
        appendLine("Xolo debug log")
        appendLine(CrashReporter.deviceSummary())
        appendLine("Verbose: ${XoloLog.verbose}")
        if (crash != null) {
            appendLine()
            appendLine("== Last crash ==")
            appendLine(crash.take(8_000))
        }
        appendLine()
        appendLine("== Log ==")
    }
    return header + XoloLog.readTail(MAX_SHARE_CHARS - header.length - 100)
}
