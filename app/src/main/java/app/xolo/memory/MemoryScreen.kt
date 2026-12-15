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
import app.xolo.brain.PetProfile
import app.xolo.debug.XoloLog
import app.xolo.routine.NotesSearch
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
    val diary by produceState(emptyList<DiaryEntry>(), changes) { value = memory.diary() }
    val notes by produceState(emptyList<NotePiece>(), changes) { value = memory.notes() }
    val profile by produceState("", changes) { value = memory.getValue("about_profile").orEmpty() }
    val routineText = app.routine.routine.describe(PetProfile.OWNER_NAME)
    val importNotes = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            var files = 0
            var failed = 0
            var full = false
            // All notes together stay under a limit, so searching them stays quick.
            var total = runCatching { memory.notes().sumOf { it.text.length.toLong() } }.getOrDefault(0L)
            for (uri in uris) {
                try {
                    val (title, pieces) = withContext(Dispatchers.Default) {
                        val (t, text) = readNote(context, uri)
                        t to NotesSearch.split(text)
                    }
                    if (pieces.isEmpty()) { failed++; continue }
                    val size = pieces.sumOf { it.length.toLong() }
                    if (total + size > MAX_ALL_NOTES_CHARS) { full = true; continue }
                    memory.addNote(title, pieces)
                    total += size
                    files++
                } catch (e: Throwable) {
                    XoloLog.w("Memory", "note import failed: ${e.javaClass.simpleName}")
                    failed++
                }
            }
            message = "Imported $files note${if (files != 1) "s" else ""}." +
                (if (failed > 0) " $failed file${if (failed != 1) "s" else ""} could not be read (text files only, up to 1 MB)." else "") +
                (if (full) " Notes are full (about 3 MB of text in all): delete some notes first." else "")
        }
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
            OutlinedButton(onClick = { importNotes.launch(arrayOf("text/*", "application/octet-stream")) }) { Text("Import notes…") }
            OutlinedButton(onClick = { confirmForget = true }) { Text("Forget everything", color = Color(0xFFFF8A80)) }
        }
        message?.let { Text(it, fontSize = 13.sp, color = Color(0xFFA8F7FF)) }

        Text("About you", style = MaterialTheme.typography.titleMedium)
        Text(
            listOf(profile, routineText).filter { it.isNotBlank() }.joinToString("\n\n").ifBlank {
                "Nothing learned yet. After a few days Xolo knows your routine, and after a few nights it writes a profile from its diary."
            },
            fontSize = 14.sp,
        )
        if (profile.isNotBlank()) {
            TextButton(onClick = { scope.launch { memory.setValue("about_profile", null); memory.setValue("about_profile_updated", null) } }) {
                Text("Forget the profile", color = Color(0xFFFF8A80))
            }
        }

        val byTitle = notes.groupBy { it.title }
        Text("Your notes (${byTitle.size})", style = MaterialTheme.typography.titleMedium)
        if (byTitle.isEmpty()) {
            Text("None. Import text or Markdown files (schedule, to-do list, things about you); Xolo searches them when they're relevant.",
                fontSize = 13.sp, color = Color(0xFFB0BEC5))
        }
        byTitle.forEach { (title, pieces) ->
            Item(text = title, sub = "${pieces.sumOf { it.text.length }} characters · ${WhenLabel.of(pieces.first().at)}") {
                scope.launch { memory.deleteNote(title) }
            }
        }

        Text("Diary (${diary.size})", style = MaterialTheme.typography.titleMedium)
        if (diary.isEmpty()) {
            Text("Xolo writes a few lines about your day while it sleeps at night.", fontSize = 13.sp, color = Color(0xFFB0BEC5))
        }
        diary.forEach { d ->
            Item(text = d.text, sub = d.day) { scope.launch { memory.deleteDiary(d.id) } }
        }

        Text("Things you asked me to remember (${facts.size})", style = MaterialTheme.typography.titleMedium)
        if (facts.isEmpty()) {
            Text("Nothing yet. Say \"Remember that …\".", fontSize = 13.sp, color = Color(0xFFB0BEC5))
        }
        facts.forEach { f ->
            Item(text = f.text, sub = WhenLabel.of(f.at) + if (f.source == "noticed") " · noticed by Xolo" else "") {
                scope.launch { memory.deleteFact(f.id) }
            }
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
            text = {
                Text(
                    "Xolo will forget everything it knows: facts, the arrive/leave log, chat summaries, the diary, " +
                        "the \"about you\" profile, imported notes, and all timers, alarms and reminders. " +
                        "This can't be undone (unless you made a backup).",
                )
            },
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
                            val why = when (e.message) {
                                "This backup was made by a newer Xolo." -> "it was made by a newer Xolo (update this one first)"
                                "This backup is empty." -> "the backup is empty"
                                "too big" -> "the file is too big (over 10 MB)"
                                else -> "this file is not a Xolo memory backup (or it is damaged)"
                            }
                            "Restore failed: $why. Nothing was changed."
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

/** Reads an imported note: its file name (as the title) and its text (up to 1 MB). */
private fun readNote(context: android.content.Context, uri: Uri): Pair<String, String> {
    val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        ?.substringBeforeLast('.')?.take(80)
        ?: "Note"
    val text = context.contentResolver.openInputStream(uri)!!.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= MAX_NOTE_BYTES) { "too big" }
        }
        out.toString(Charsets.UTF_8.name())
    }
    // A binary file (a picture, a PDF) is not a note.
    require(text.count { it == '\u0000' || it == '\uFFFD' } < maxOf(10, text.length / 50)) { "not text" }
    return name to text
}

private const val MAX_NOTE_BYTES = 1024 * 1024
private const val MAX_ALL_NOTES_CHARS = 3_000_000L
