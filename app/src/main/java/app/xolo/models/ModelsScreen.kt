package app.xolo.models

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.xolo.XoloApp
import app.xolo.llm.LlmStatus
import app.xolo.speech.SpeechCatalog
import kotlinx.coroutines.launch

/** "Brain models" screen: brain and speech files, what's installed, and importing new files. */
@Composable
fun ModelsScreen(app: XoloApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = app.models
    val brainImport by store.importState.collectAsStateWithLifecycle()
    val speechImport by app.speech.importState.collectAsStateWithLifecycle()
    val importState = if (speechImport !is ImportState.Idle) speechImport else brainImport
    val version by store.version.collectAsStateWithLifecycle()
    val speechVersion by app.speech.version.collectAsStateWithLifecycle()
    val llmStatus by app.llm.status.collectAsStateWithLifecycle()
    val active = remember(version) { store.active() }
    val totalRamGb = remember {
        val mi = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        mi.totalMem / 1e9
    }

    var confirmDelete by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    // Several files can be picked at once (e.g. all six speech files); they are imported one by one.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        app.appScope.launch {
            var speechChanged = false
            // One wrong file doesn't stop the others (its error message stays on screen).
            for (uri in uris) {
                val (name, size) = runCatching { store.queryNameAndSize(uri) }.getOrNull() ?: continue
                val speechSpec = SpeechCatalog.byFileName(name)
                    ?: SpeechCatalog.all.firstOrNull { size != null && it.sizeBytes == size }
                if (speechSpec != null) {
                    if (app.speech.import(uri, speechSpec, size)) speechChanged = true
                } else {
                    val before = store.active()
                    store.import(uri) ?: continue
                    if (before == null || app.llm.status.value !is LlmStatus.Ready) app.reloadBrain()
                }
            }
            if (speechChanged) app.reloadVoice()
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0E11)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Brain models", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Text(
            "Brain status: " + when (val s = llmStatus) {
                LlmStatus.NoModel -> "no model loaded"
                is LlmStatus.Loading -> "loading ${s.model}…"
                is LlmStatus.Ready -> "${s.model} ready on ${s.backend} (loaded in %.1f s)".format(s.loadMs / 1000.0)
                is LlmStatus.Failed -> "failed to load ${s.model}: ${s.message}"
            },
            fontSize = 14.sp,
        )
        Text(
            "This phone: %.1f GB RAM, %s free storage. ".format(totalRamGb, ModelStore.mb(store.freeSpaceBytes())) +
                when {
                    totalRamGb >= 11 -> "Any model fits; Gemma 4 E2B is the best balance, E4B is smarter but slower."
                    totalRamGb >= 7 -> "Recommended: Gemma 4 E2B."
                    totalRamGb >= 5 -> "Recommended: Qwen3 1.7B (small). Gemma 4 E2B may be too heavy."
                    else -> "Warning: this phone may be too weak for an on-device brain."
                },
            fontSize = 13.sp,
            color = Color(0xFFB0BEC5),
        )

        // Import progress / result
        when (val s = importState) {
            is ImportState.Copying -> {
                Text("Copying and checking ${s.name}… ${ModelStore.mb(s.done)} of ${ModelStore.mb(s.total)}")
                LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
                Text("Keep Xolo open until this finishes.", fontSize = 12.sp, color = Color(0xFFB0BEC5))
            }
            is ImportState.Done -> Message(s.message, Color(0xFF7CE38B)) {
                store.clearImportMessage(); app.speech.clearImportMessage()
            }
            is ImportState.Failed -> Message(s.message, Color(0xFFFF8A80)) {
                store.clearImportMessage(); app.speech.clearImportMessage()
            }
            ImportState.Idle -> {}
        }

        Button(
            onClick = { picker.launch(arrayOf("*/*")) },
            enabled = importState !is ImportState.Copying,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Import files…") }
        Text(
            "Download the files below in your phone's browser first, then tap Import and " +
                "pick them from Downloads (long-press to pick several). Xolo copies them into its " +
                "private storage and checks them.",
            fontSize = 12.sp,
            color = Color(0xFFB0BEC5),
        )

        ModelCatalog.all.forEach { spec ->
            val installed = remember(version) { store.isInstalled(spec) }
            val isActive = active?.id == spec.id
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(spec.displayName + if (isActive) "  •  in use" else "", style = MaterialTheme.typography.titleMedium)
                    Text("${spec.tier} · ${ModelStore.mb(spec.sizeBytes)} · ${spec.license}", fontSize = 13.sp)
                    Text(
                        if (installed) "Installed ✓" else "Not installed",
                        fontSize = 13.sp,
                        color = if (installed) Color(0xFF7CE38B) else Color(0xFFB0BEC5),
                    )
                    Text("File: ${spec.fileName}", fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (installed && !isActive) {
                            Button(onClick = { store.setActive(spec); app.reloadBrain() }) { Text("Use this") }
                        }
                        if (installed) {
                            OutlinedButton(onClick = {
                                confirmDelete = spec.displayName to {
                                    store.delete(spec)
                                    if (isActive) app.reloadBrain()
                                }
                            }) { Text("Delete") }
                        } else {
                            OutlinedButton(onClick = { copyLink(context, spec.url) }) { Text("Copy download link") }
                        }
                    }
                }
            }
        }

        Text("Voice & hearing files", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
        Text(
            "Xolo needs all six to hear its wake phrase, understand you and talk back. " +
                "The two voices are both included so you can choose one by ear (debug panel → Voice tester).",
            fontSize = 13.sp,
            color = Color(0xFFB0BEC5),
        )
        SpeechCatalog.all.forEach { spec ->
            val installed = remember(speechVersion) { app.speech.isInstalled(spec) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(spec.role.label, style = MaterialTheme.typography.titleMedium)
                    Text("${spec.displayName} · ${ModelStore.mb(spec.sizeBytes)} · ${spec.license}", fontSize = 13.sp)
                    Text(
                        if (installed) "Installed ✓" else "Not installed",
                        fontSize = 13.sp,
                        color = if (installed) Color(0xFF7CE38B) else Color(0xFFB0BEC5),
                    )
                    Text("File: ${spec.fileName}", fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (installed) {
                            OutlinedButton(onClick = {
                                confirmDelete = spec.displayName to { app.speech.delete(spec); app.reloadVoice() }
                            }) { Text("Delete") }
                        } else {
                            OutlinedButton(onClick = { copyLink(context, spec.url) }) { Text("Copy download link") }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    // A big file is a long download: ask before deleting it.
    confirmDelete?.let { (name, delete) ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete $name?") },
            text = { Text("You would have to download and import it again to use it.") },
            confirmButton = { TextButton(onClick = { confirmDelete = null; delete() }) { Text("Delete", color = Color(0xFFFF8A80)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

private fun copyLink(context: android.content.Context, url: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("Download link", url))
    Toast.makeText(context, "Link copied. Paste it into Chrome.", Toast.LENGTH_LONG).show()
}

@Composable
private fun Message(text: String, color: Color, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(text, color = color, fontSize = 14.sp)
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}
