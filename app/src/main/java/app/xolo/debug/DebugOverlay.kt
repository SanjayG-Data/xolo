package app.xolo.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.xolo.BuildConfig
import app.xolo.XoloApp
import app.xolo.llm.LlmStatus
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.xolo.brain.Emotion
import app.xolo.brain.FaceEvent
import app.xolo.brain.PetSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hidden developer panel (triple-tap the top-left corner).
 * Later phases fill in the transcript, tokens/second and latency lines.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugOverlay(
    snapshot: PetSnapshot,
    app: XoloApp,
    onClose: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenPrompt: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val brain = app.brain
    val chatUi by app.chat.ui.collectAsStateWithLifecycle()
    val llmStatus by app.llm.status.collectAsStateWithLifecycle()
    val llmStats by app.llm.stats.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val stats by produceState<DeviceStats?>(null) {
        while (true) {
            value = withContext(Dispatchers.Default) { runCatching { DeviceStats.read(context) }.getOrNull() }
            delay(2_000)
        }
    }
    var typed by remember { mutableStateOf("") }
    var verbose by remember { mutableStateOf(XoloLog.verbose) }
    val keyboard = LocalSoftwareKeyboardController.current

    Column(
        modifier
            .background(Color(0xF0101418))
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Xolo ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) { Text("Close") }
        }

        // Chat comes first, so the reply is never hidden behind the keyboard.
        Section("Type to Xolo")
        if (chatUi.userText.isNotEmpty()) {
            Text("You: ${chatUi.userText}", fontSize = 13.sp, color = Color(0xFFB0BEC5))
        }
        when {
            chatUi.reply.isNotEmpty() -> Text("Xolo: ${chatUi.reply}", fontSize = 16.sp, color = Color(0xFF4FE3F0))
            chatUi.busy -> Text("Xolo is thinking…", fontSize = 14.sp, color = Color(0xFFB0BEC5))
        }
        chatUi.error?.let { Text(it, fontSize = 13.sp, color = Color(0xFFFF8A80)) }
        val send = {
            if (typed.isNotBlank()) {
                app.chat.send(typed)
                typed = ""
                keyboard?.hide()
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it; brain.touch() },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Say something to Xolo…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
            Spacer(Modifier.width(6.dp))
            if (chatUi.busy) {
                OutlinedButton(onClick = { app.chat.stop() }) { Text("Stop") }
            } else {
                Button(onClick = send, enabled = typed.isNotBlank()) { Text("Send") }
            }
        }

        val s = stats
        Mono(
            buildString {
                appendLine("State:    ${snapshot.state}")
                appendLine("Emotion:  ${snapshot.emotion.tag}")
                appendLine("Heard:    —  (voice comes in Phase 3)")
                appendLine("Brain:    " + when (val st = llmStatus) {
                    LlmStatus.NoModel -> "no model (tap Brain models)"
                    is LlmStatus.Loading -> "loading ${st.model}…"
                    is LlmStatus.Ready -> "${st.model} on ${st.backend}, loaded in %.1f s".format(st.loadMs / 1000.0)
                    is LlmStatus.Failed -> "FAILED ${st.model}: ${st.message}"
                })
                appendLine("Speed:    first piece ${llmStats.firstTokenMs?.let { "$it ms" } ?: "—"}, " +
                    "${llmStats.tokensPerSecond?.let { "%.1f tokens/s".format(it) } ?: "— tokens/s"} " +
                    "(${llmStats.pieces} pieces), context ${llmStats.contextTokens ?: "—"} tokens")
                appendLine("Latency:  wake→end-of-speech —, →first token —, →first audio —")
                if (s == null) {
                    append("Phone:    reading…")
                } else {
                    appendLine("RAM:      app ${s.appMemoryMb} MB, phone free ${s.freeRamMb} / ${s.totalRamMb} MB" +
                        if (s.lowMemory) "  LOW!" else "")
                    appendLine("Battery:  ${s.batteryTempC?.let { "%.1f °C".format(it) } ?: "?"}, " +
                        "${s.batteryPercent ?: "?"}%" + if (s.charging) ", charging" else ", not charging")
                    append("Thermal:  ${s.thermalStatus}" +
                        (s.thermalHeadroom?.let { ", headroom %.2f (1.0 = throttling)".format(it) } ?: ""))
                }
            },
        )

        Section("Emotions (tap to show for 8 s)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Emotion.entries.forEach { e ->
                OutlinedButton(onClick = { brain.react(e) }) { Text(e.tag, fontSize = 13.sp) }
            }
        }

        Section("Behaviors")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { brain.sleep() }) { Text("Sleep") }
            OutlinedButton(onClick = { brain.wake() }) { Text("Wake") }
            OutlinedButton(onClick = { brain.faceEvent(FaceEvent.YAWN) }) { Text("Yawn") }
            OutlinedButton(onClick = { brain.faceEvent(FaceEvent.LOOK_AROUND) }) { Text("Look around") }
        }

        Section("Brain")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = onOpenModels) { Text("Brain models…") }
            OutlinedButton(onClick = onOpenPrompt) { Text("Personality…") }
        }

        Section("Debug log")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = verbose, onCheckedChange = { verbose = it; XoloLog.setVerbose(it) })
            Spacer(Modifier.width(8.dp))
            Text("Verbose log (includes what you type/say)", fontSize = 13.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = {
                scope.launch {
                    val text = withContext(Dispatchers.IO) { buildDebugReport(context) }
                    shareText(context, "Xolo debug log", text)
                }
            }) { Text("Share debug log") }
            OutlinedButton(onClick = { testCrash() }) { Text("Test crash") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun testCrash() {
    XoloLog.w("Debug", "Test crash requested from debug overlay")
    throw RuntimeException("Test crash from the debug overlay (this is on purpose)")
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = Color(0xFF4FE3F0),
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun Mono(text: String) {
    Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)
}
