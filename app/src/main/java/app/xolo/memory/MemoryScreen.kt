package app.xolo.memory

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.xolo.XoloApp
import app.xolo.debug.XoloLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "What Xolo remembers": every fact and event, each with Delete; privacy switch;
 * backup / restore to a file you choose; Forget everything.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryScreen(app: XoloApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val memory = app.memory
    val scope = app.appScope
    val changes by memory.changes.collectAsStateWithLifecycle()
    val privacy by memory.privacy.collectAsStateWithLifecycle()
    val facts by produceState(emptyList<Fact>(), changes) { value = memory.facts() }
    val events by produceState(emptyList<MemoryEvent>(), changes) { value = memory.events(limit = 300) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmForget by remember { mutableStateOf(false) }
    var restoreFrom by remember { mutableStateOf<Uri?>(null) }

    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = try {
                val json = memory.exportJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) }
                }
                "Backup saved. Keep the file safe: it contains what Xolo knows about you."
            } catch (e: Exception) {
                XoloLog.e("Memory", "backup failed", e)
                "Backup failed: ${e.message}"
            }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreFrom = uri
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0E11)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("What Xolo remembers", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Text(
            "Everything stays on this phone. No pictures, sounds or full conversations are kept: " +
                "only the things below.",
            fontSize = 13.sp, color = Color(0xFFB0BEC5),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = privacy, onCheckedChange = { memory.setPrivacy(it) })
            Spacer(Modifier.width(8.dp))
            Text("Privacy: stop watching and remembering (camera off, nothing new is saved)", fontSize = 14.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { backup.launch("xolo-memory.json") }) { Text("Back up…") }
            OutlinedButton(onClick = { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                Text("Restore…")
            }
            OutlinedButton(onClick = { confirmForget = true }) { Text("Forget everything", color = Color(0xFFFF8A80)) }
        }
        message?.let { Text(it, fontSize = 13.sp, color = Color(0xFFA8F7FF)) }

        Text("Things you asked me to remember (${facts.size})", style = MaterialTheme.typography.titleMedium)
        if (facts.isEmpty()) {
            Text("Nothing yet. Say \"Remember that …\".", fontSize = 13.sp, color = Color(0xFFB0BEC5))
        }
        facts.forEach { f ->
            Item(text = f.text, sub = WhenLabel.of(f.at)) { scope.launch { memory.deleteFact(f.id) } }
        }

        Text("What happened (${events.size})", style = MaterialTheme.typography.titleMedium)
        if (events.isEmpty()) {
            Text("Nothing yet.", fontSize = 13.sp, color = Color(0xFFB0BEC5))
        }
        events.forEach { e ->
            val text = when (e.kind) {
                EventKind.ARRIVED -> "You came to the desk" + (e.detail.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                EventKind.LEFT -> "You left" + (e.detail.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                EventKind.CHAT -> "We talked: ${e.detail}"
            }
            Item(text = text, sub = WhenLabel.of(e.at)) { scope.launch { memory.deleteEvent(e.id) } }
        }
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget everything?") },
            text = { Text("Xolo will forget every fact and event. This can't be undone (unless you made a backup).") },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    scope.launch {
                        memory.forgetEverything()
                        app.chat.forget()
                        message = "Xolo forgot everything."
                    }
                }) { Text("Forget", color = Color(0xFFFF8A80)) }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
        )
    }

    restoreFrom?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreFrom = null },
            title = { Text("Restore this backup?") },
            text = { Text("What Xolo remembers now will be replaced by the backup.") },
            confirmButton = {
                TextButton(onClick = {
                    restoreFrom = null
                    scope.launch {
                        message = try {
                            val json = withContext(Dispatchers.IO) {
                                context.contentResolver.openInputStream(uri)!!.use { input ->
                                    val out = java.io.ByteArrayOutputStream()
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        out.write(buf, 0, n)
                                        require(out.size() <= MAX_BACKUP_BYTES) { "too big" }
                                    }
                                    out.toString(Charsets.UTF_8.name())
                                }
                            }
                            val n = memory.importJson(json)
                            app.chat.forget()
                            "Restored $n items."
                        } catch (e: Throwable) {
                            // Only the kind of error: the message could contain the whole backup file.
                            XoloLog.w("Memory", "restore failed: ${e.javaClass.simpleName}")
                            "Restore failed: this file is not a Xolo memory backup (or it is damaged). Nothing was changed."
                        }
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { restoreFrom = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Item(text: String, sub: String, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, fontSize = 14.sp)
            Text(sub, fontSize = 12.sp, color = Color(0xFF8A99A6))
        }
        TextButton(onClick = onDelete) { Text("Delete") }
    }
}

/** A real backup is a few hundred kB at most; bigger files are refused (they could run the phone out of memory). */
private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024
