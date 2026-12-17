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
import app.xolo.MainActivity
import app.xolo.XoloApp
import app.xolo.brain.PetProfile
import app.xolo.body.BodyLink
import app.xolo.setup.HomeScreen
import app.xolo.system.Heat
import app.xolo.system.SystemAlarms
import app.xolo.system.XoloService
import app.xolo.senses.EyesMode
import app.xolo.speech.EarsMode
import app.xolo.speech.SpeechCatalog
import app.xolo.speech.VoiceEngine
import app.xolo.speech.VoiceSettings
import app.xolo.speech.VoiceStatus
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
 * Chat, voice tester, ears controls, live numbers, and the debug log.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugOverlay(
    snapshot: PetSnapshot,
    app: XoloApp,
    onClose: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenPrompt: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val brain = app.brain
    val chatUi by app.chat.ui.collectAsStateWithLifecycle()
    val llmStatus by app.llm.status.collectAsStateWithLifecycle()
    val llmStats by app.llm.stats.collectAsStateWithLifecycle()
    val latency by app.chat.latency.collectAsStateWithLifecycle()
    val earsMode by app.ears.mode.collectAsStateWithLifecycle()
    val earsDetail by app.ears.detail.collectAsStateWithLifecycle()
    val heard by app.ears.heard.collectAsStateWithLifecycle()
    val voiceStatus by app.speaker.status.collectAsStateWithLifecycle()
    val speaking by app.speaker.speaking.collectAsStateWithLifecycle()
    var voice by remember { mutableStateOf(app.speaker.settings) }
    var earsOn by remember { mutableStateOf(app.ears.enabled) }
    var sensitivity by remember { mutableStateOf(app.ears.sensitivity) }
    var wakePhrase by remember { mutableStateOf(app.ears.wakePhrase) }
    var micBoost by remember { mutableStateOf(app.ears.micBoost) }
    var sttWake by remember { mutableStateOf(app.ears.sttWake) }
    val eyesMode by app.eyes.mode.collectAsStateWithLifecycle()
    val eyesFps by app.eyes.fps.collectAsStateWithLifecycle()
    val sensesStatus by app.behaviors.status.collectAsStateWithLifecycle()
    val skillsStatus by app.skills.status.collectAsStateWithLifecycle()
    var cameraOn by remember { mutableStateOf(app.eyes.enabled) }
    var words by remember { mutableStateOf(app.behaviors.words) }
    var nightStart by remember { mutableStateOf(app.behaviors.nightStart) }
    var nightEnd by remember { mutableStateOf(app.behaviors.nightEnd) }
    val scope = rememberCoroutineScope()
    val heat by app.health.heat.collectAsStateWithLifecycle()
    val inBackground by XoloService.running.collectAsStateWithLifecycle()
    var backgroundOn by remember { mutableStateOf(XoloService.enabled(context)) }
    var homeOn by remember { mutableStateOf(HomeScreen.isOn(context)) }
    val bodyStatus by app.bodyLink.status.collectAsStateWithLifecycle()
    val bodyConnected by app.bodyLink.connected.collectAsStateWithLifecycle()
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
                appendLine("Ears:     ${earsMode.label}" + if (earsMode == EarsMode.FAILED) " ($earsDetail)" else "")
                appendLine("Heard:    ${heard.ifEmpty { "—" }}")
                appendLine("Voice:    " + when (val v = voiceStatus) {
                    VoiceStatus.MissingModels -> "speech files missing (tap Speech files)"
                    VoiceStatus.Loading -> "loading…"
                    is VoiceStatus.Ready -> "${v.engine.name.lowercase()} ready, ${v.speakers} voices, ${v.sampleRate} Hz"
                    is VoiceStatus.Failed -> "FAILED: ${v.message}"
                })
                appendLine("Brain:    " + when (val st = llmStatus) {
                    LlmStatus.NoModel -> "no model (tap Brain models)"
                    is LlmStatus.Loading -> "loading ${st.model}…"
                    is LlmStatus.Ready -> "${st.model} on ${st.backend}, loaded in %.1f s".format(st.loadMs / 1000.0)
                    is LlmStatus.Failed -> "FAILED ${st.model}: ${st.message}"
                })
                appendLine("Speed:    first piece ${llmStats.firstTokenMs?.let { "$it ms" } ?: "—"}, " +
                    "${llmStats.tokensPerSecond?.let { "%.1f tokens/s".format(it) } ?: "— tokens/s"} " +
                    "(${llmStats.pieces} pieces), context ${llmStats.contextTokens ?: "—"} tokens")
                appendLine("Latency:  from end of speech: text ${ms(latency.sttMs)}, " +
                    "first word ${ms(latency.firstTokenMs)}, first audio ${ms(latency.firstAudioMs)}")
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

        Section("Voice")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = earsOn, onCheckedChange = { on ->
                earsOn = on
                app.ears.setEnabled(on)
                if (on && !app.ears.modelsInstalled()) onOpenModels()
                else if (on) (context as? MainActivity)?.askMicPermission()
            })
            Spacer(Modifier.width(8.dp))
            Text("Listen for the wake phrase (green dot = microphone on)", fontSize = 13.sp)
        }
        Text("Wake phrase (what you say to wake Xolo):", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpeechCatalog.WAKE_PHRASES.forEach { p ->
                if (p.id == wakePhrase.id) {
                    Button(onClick = {}) { Text(p.label) }
                } else {
                    OutlinedButton(onClick = { wakePhrase = p; app.ears.setWakePhrase(p) }) { Text(p.label) }
                }
            }
        }
        Stepper("Wake sensitivity", "$sensitivity of 5", onMinus = {
            sensitivity = (sensitivity - 1).coerceAtLeast(1); app.ears.setSensitivity(sensitivity)
        }, onPlus = {
            sensitivity = (sensitivity + 1).coerceAtMost(5); app.ears.setSensitivity(sensitivity)
        })
        Text(
            "Higher = reacts more easily, but may also wake up by mistake.",
            fontSize = 12.sp, color = Color(0xFFB0BEC5),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = sttWake, onCheckedChange = { sttWake = it; app.ears.setSttWake(it) })
            Spacer(Modifier.width(8.dp))
            Text(
                "Second check with speech-to-text (hears the wake phrase from further away; " +
                    "uses a little more battery while people talk)",
                fontSize = 13.sp,
            )
        }
        Stepper("Mic boost (distance)", "up to x$micBoost", onMinus = {
            micBoost = (micBoost - 1).coerceAtLeast(1); app.ears.setMicBoost(micBoost)
        }, onPlus = {
            micBoost = (micBoost + 1).coerceAtMost(8); app.ears.setMicBoost(micBoost)
        })
        Text(
            "Higher = hears you from further away, but also more room noise. x1 = off.",
            fontSize = 12.sp, color = Color(0xFFB0BEC5),
        )

        Text("Voice tester", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VoiceEngine.entries.forEach { e ->
                val chosen = voice.engine == e
                val label = if (e == VoiceEngine.KITTEN) "Kitten" else "Piper"
                if (chosen) Button(onClick = {}) { Text(label) }
                else OutlinedButton(onClick = {
                    voice = voice.copy(engine = e, speakerId = 0)
                    scope.launch {
                        app.speaker.load(voice)
                        voice = app.speaker.settings // may have fallen back to the other voice
                    }
                }) { Text(label) }
            }
        }
        val speakers = (voiceStatus as? VoiceStatus.Ready)?.speakers ?: 1
        fun tweak(v: VoiceSettings) { voice = v; app.speaker.tweak(v) }
        Stepper("Voice number", "${voice.speakerId + 1} of $speakers",
            onMinus = { tweak(voice.copy(speakerId = (voice.speakerId - 1).mod(speakers))) },
            onPlus = { tweak(voice.copy(speakerId = (voice.speakerId + 1).mod(speakers))) })
        Stepper("Pitch", "%.2f".format(voice.pitch),
            onMinus = { tweak(voice.copy(pitch = (voice.pitch - 0.05f).coerceAtLeast(0.7f))) },
            onPlus = { tweak(voice.copy(pitch = (voice.pitch + 0.05f).coerceAtMost(1.8f))) })
        Stepper("Speed", "%.1f".format(voice.speed),
            onMinus = { tweak(voice.copy(speed = (voice.speed - 0.1f).coerceAtLeast(0.6f))) },
            onPlus = { tweak(voice.copy(speed = (voice.speed + 0.1f).coerceAtMost(1.6f))) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = {
                    app.speaker.stop()
                    brain.touch()
                    scope.launch {
                        app.speaker.say("Hi ${PetProfile.OWNER_NAME}! I'm ${PetProfile.PET_NAME}.")
                        app.speaker.say("It's 13:54, and I feel great today.")
                        app.speaker.finish() // marks the end, so the ears switch back on
                    }
                },
                enabled = voiceStatus is VoiceStatus.Ready,
            ) { Text("Test voice") }
            if (speaking) OutlinedButton(onClick = { app.speaker.stop() }) { Text("Stop") }
            OutlinedButton(onClick = onOpenModels) { Text("Speech files…") }
        }

        Section("Senses")
        Mono("Eyes: ${eyesMode.label}" + if (eyesMode == EyesMode.WATCHING) ", %.1f frames/s".format(eyesFps) else "")
        Mono(sensesStatus.ifEmpty { "(starting…)" })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = cameraOn, onCheckedChange = { on ->
                cameraOn = on
                app.eyes.setEnabled(on)
                if (on) (context as? MainActivity)?.askCameraPermission()
            })
            Spacer(Modifier.width(8.dp))
            Text("Look with the front camera (green dot = camera on; nothing is saved)", fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = words, onCheckedChange = { words = it; app.behaviors.setWords(it) })
            Spacer(Modifier.width(8.dp))
            Text("Say little words when greeting, poked, petted or shaken", fontSize = 13.sp)
        }
        Stepper("Night starts", "%02d:00".format(nightStart),
            onMinus = { nightStart = (nightStart - 1).mod(24); app.behaviors.setNight(nightStart, nightEnd) },
            onPlus = { nightStart = (nightStart + 1).mod(24); app.behaviors.setNight(nightStart, nightEnd) })
        Stepper("Night ends", "%02d:00".format(nightEnd),
            onMinus = { nightEnd = (nightEnd - 1).mod(24); app.behaviors.setNight(nightStart, nightEnd) },
            onPlus = { nightEnd = (nightEnd + 1).mod(24); app.behaviors.setNight(nightStart, nightEnd) })
        Text(
            "At night Xolo sleeps; only the wake phrase or a touch wakes it. Same hour twice = no night.",
            fontSize = 12.sp, color = Color(0xFFB0BEC5),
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
        Mono(skillsStatus.ifEmpty { "(skills starting…)" })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = onOpenModels) { Text("Brain models…") }
            Button(onClick = onOpenMemory) { Text("Memory…") }
            OutlinedButton(onClick = onOpenPrompt) { Text("Personality…") }
        }

        Section("Phone")
        Mono("${app.health.describe()}\nBackground: ${if (inBackground) "running" else "not running"}" +
            "\nNotifications: ${if (SystemAlarms.canNotify(context)) "allowed" else "not allowed"}" +
            (if (heat != Heat.COOL) "\n(${heat.name.lowercase()}: fewer camera frames${if (heat == Heat.HOT) ", no thinking" else ", short replies"})" else ""))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = backgroundOn, onCheckedChange = { on ->
                backgroundOn = on
                XoloService.setEnabled(context, on)
                if (on) XoloService.start(context)
            })
            Spacer(Modifier.width(8.dp))
            Text("Keep listening and watching when the screen is off (shows a notification)", fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = homeOn, onCheckedChange = { on -> homeOn = on; HomeScreen.set(context, on) })
            Spacer(Modifier.width(8.dp))
            Text("Use Xolo as the home screen (then pick it in Android's list)", fontSize = 13.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!SystemAlarms.canNotify(context)) {
                OutlinedButton(onClick = { (context as? MainActivity)?.askNotificationPermission() }) { Text("Allow notifications") }
            }
            OutlinedButton(onClick = onOpenSetup) { Text("Setup…") }
            OutlinedButton(onClick = onOpenAbout) { Text("About and licenses…") }
        }

        Section("Robot body (optional)")
        Mono("Body: $bodyStatus")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = {
                if (!app.bodyLink.hasPermission()) (context as? MainActivity)?.ask(BodyLink.PERMISSIONS)
                else app.bodyLink.findAndConnect()
            }) { Text(if (app.bodyLink.hasPermission()) "Find and connect" else "Allow Nearby devices") }
            if (app.bodyLink.paired) OutlinedButton(onClick = { app.bodyLink.forget() }) { Text("Forget body") }
            if (bodyConnected) {
                OutlinedButton(onClick = { app.bodyLink.test("N") }) { Text("Nod") }
                OutlinedButton(onClick = { app.bodyLink.test("S") }) { Text("Shake") }
                OutlinedButton(onClick = { app.bodyLink.test("happy") }) { Text("Happy") }
                OutlinedButton(onClick = { app.bodyLink.test("C") }) { Text("Look ahead") }
            }
        }

        Section("Debug log")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = verbose, onCheckedChange = { verbose = it; XoloLog.setVerbose(it) })
            Spacer(Modifier.width(8.dp))
            Text("Verbose log (includes what you type/say)", fontSize = 13.sp)
        }
        if (verbose) {
            Text("The verbose log contains what you said to ${app.xolo.brain.PetProfile.PET_NAME} and what it answered " +
                "(never speech that wasn't for it). Check it before posting it anywhere public.",
                fontSize = 12.sp, color = Color(0xFFFFB74D))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = {
                scope.launch {
                    val text = withContext(Dispatchers.IO) { buildDebugReport(context) }
                    shareText(context, "Xolo debug log", text)
                }
            }) { Text("Share debug log") }
            if (verbose) OutlinedButton(onClick = { testCrash() }) { Text("Test crash") } // for testing only
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun testCrash() {
    XoloLog.w("Debug", "Test crash requested from debug overlay")
    throw RuntimeException("Test crash from the debug overlay (this is on purpose)")
}

private fun ms(v: Long?) = v?.let { "$it ms" } ?: "—"

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onMinus) { Text("–") }
        Text(value, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
        OutlinedButton(onClick = onPlus) { Text("+") }
    }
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
