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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import kotlinx.coroutines.launch

/** "Brain models" screen: what's installed, which one is used, and importing new files. */
@Composable
fun ModelsScreen(app: XoloApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = app.models
    val importState by store.importState.collectAsStateWithLifecycle()
    val version by store.version.collectAsStateWithLifecycle()
    val llmStatus by app.llm.status.collectAsStateWithLifecycle()
    val active = remember(version) { store.active() }
    val totalRamGb = remember {
        val mi = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        mi.totalMem / 1e9
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            app.appScope.launch {
                val before = store.active()
                val spec = store.import(uri)
                if (spec != null && (before == null || app.llm.status.value !is LlmStatus.Ready)) app.reloadBrain()
            }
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
            is ImportState.Done -> Message(s.message, Color(0xFF7CE38B)) { store.clearImportMessage() }
            is ImportState.Failed -> Message(s.message, Color(0xFFFF8A80)) { store.clearImportMessage() }
            ImportState.Idle -> {}
        }

        Button(
            onClick = { picker.launch(arrayOf("*/*")) },
            enabled = importState !is ImportState.Copying,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Import model file…") }
        Text(
            "Download one of the files below in your phone's browser first, then tap Import and " +
                "pick it from Downloads. Xolo copies it into its private storage and checks it.",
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
                                store.delete(spec)
                                if (isActive) app.reloadBrain()
                            }) { Text("Delete") }
                        } else {
                            OutlinedButton(onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm.setPrimaryClip(ClipData.newPlainText("Model link", spec.url))
                                Toast.makeText(context, "Link copied. Paste it into Chrome.", Toast.LENGTH_LONG).show()
                            }) { Text("Copy download link") }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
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
