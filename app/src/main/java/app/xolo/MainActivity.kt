package app.xolo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.xolo.brain.PetSnapshot
import app.xolo.brain.PetState
import app.xolo.debug.CrashReporter
import app.xolo.debug.DebugOverlay
import app.xolo.debug.shareText
import app.xolo.face.FaceView
import app.xolo.models.ModelsScreen
import app.xolo.speech.EarsMode
import app.xolo.brain.PromptEditorScreen
import kotlinx.coroutines.delay

/** Screen brightness levels (0..1). Low on purpose: the phone is on all day. */
private const val BRIGHT_ACTIVE = 0.5f
private const val BRIGHT_IDLE = 0.2f
private const val BRIGHT_SLEEP = 0.01f
private const val IDLE_AFTER_MS = 60_000L
private const val OVERLAY_AUTO_CLOSE_MS = 120_000L

class MainActivity : ComponentActivity() {
    /** Shows Android's "Allow Xolo to record audio?" question (set up inside setContent). */
    private var askMic: () -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val app = application as XoloApp
        val brain = app.brain

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                // Light text everywhere (without this, plain Text is black on our dark screens).
                CompositionLocalProvider(LocalContentColor provides Color(0xFFE8EAED)) {
                val snap by brain.state.collectAsStateWithLifecycle()

                // Microphone permission: asked once per start, when the ears are ready but not allowed.
                val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    app.ears.setPermission(it)
                }
                askMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                val earsMode by app.ears.mode.collectAsStateWithLifecycle()
                var askedMic by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(earsMode) {
                    if (earsMode == EarsMode.NO_PERMISSION && !askedMic) { askedMic = true; askMic() }
                }
                var overlayOpen by rememberSaveable { mutableStateOf(false) }
                var screen by rememberSaveable { mutableStateOf(Screen.FACE) }
                BackHandler(enabled = screen != Screen.FACE) { screen = Screen.FACE }
                var crashText by remember { mutableStateOf(CrashReporter.pending(this)) }

                // Brightness: bright while used, dim when idle, nearly off while asleep.
                val tick by produceState(SystemClock.elapsedRealtime()) {
                    while (true) { delay(5_000); value = SystemClock.elapsedRealtime() }
                }
                val targetBrightness = when {
                    overlayOpen || screen != Screen.FACE -> BRIGHT_ACTIVE
                    snap.state == PetState.SLEEPING -> BRIGHT_SLEEP
                    tick - snap.lastInteractionAt < IDLE_AFTER_MS -> BRIGHT_ACTIVE
                    else -> BRIGHT_IDLE
                }
                val brightness by animateFloatAsState(targetBrightness, tween(2_000), label = "brightness")
                LaunchedEffect(brightness) {
                    window.attributes = window.attributes.apply { screenBrightness = brightness }
                }

                // The overlay is static UI (burn-in risk): close it when left alone.
                LaunchedEffect(overlayOpen, snap.lastInteractionAt) {
                    if (overlayOpen) { delay(OVERLAY_AUTO_CLOSE_MS); overlayOpen = false }
                }

                BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                    val landscape = maxWidth > maxHeight
                    if (screen == Screen.MODELS) {
                        ModelsScreen(app) { screen = Screen.FACE }
                    } else if (screen == Screen.PROMPT) {
                        PromptEditorScreen(app.prompts, app.chat) { screen = Screen.FACE }
                    } else if (!overlayOpen) {
                        FaceArea(snap, app, Modifier.fillMaxSize())
                    } else if (landscape) {
                        Row(Modifier.fillMaxSize()) {
                            FaceArea(snap, app, Modifier.weight(0.45f).fillMaxHeight())
                            DebugOverlay(snap, app, { overlayOpen = false }, { screen = Screen.MODELS }, { screen = Screen.PROMPT }, Modifier.weight(0.55f).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            FaceArea(snap, app, Modifier.weight(0.4f).fillMaxWidth())
                            DebugOverlay(snap, app, { overlayOpen = false }, { screen = Screen.MODELS }, { screen = Screen.PROMPT }, Modifier.weight(0.6f).fillMaxWidth())
                        }
                    }

                    // Invisible hot corner: triple-tap the top-left to open/close the debug overlay.
                    val taps = remember { TapCounter() }
                    if (screen == Screen.FACE) Box(
                        Modifier.align(Alignment.TopStart).size(96.dp).pointerInput(Unit) {
                            detectTapGestures(onTap = {
                                if (taps.tap()) { overlayOpen = !overlayOpen; brain.touch() }
                            })
                        },
                    )

                    StartupVersionLabel(Modifier.align(Alignment.BottomCenter))

                    crashText?.let { text ->
                        AlertDialog(
                            onDismissRequest = {},
                            title = { Text("Xolo crashed last time") },
                            text = {
                                Text(
                                    text,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    modifier = Modifier.heightIn(max = 320.dp)
                                        .verticalScroll(rememberScrollState()),
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { shareText(this@MainActivity, "Xolo crash report", text) }) {
                                    Text("Share")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    CrashReporter.clear(this@MainActivity)
                                    crashText = null
                                }) { Text("Close") }
                            },
                        )
                    }
                }
                } // CompositionLocalProvider
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val ears = (application as XoloApp).ears
        ears.setPermission(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        // Android only lets an app use the microphone while it is on screen (until Phase 6 adds
        // a background service), so the ears pause when Xolo is not visible.
        ears.setForeground(true)
    }

    override fun onStop() {
        (application as XoloApp).ears.setForeground(false)
        super.onStop()
    }

    /** Asks for the microphone (used by the debug overlay when the ears are switched on). */
    fun askMicPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) askMic()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Immersive mode: no status bar, no navigation bar. Swipe from an edge to see them briefly. */
    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private enum class Screen { FACE, MODELS, PROMPT }

/** The face, plus touch: a tap wakes Xolo if asleep, or stops it talking (more touch in Phase 4). */
@Composable
private fun FaceArea(snap: PetSnapshot, app: XoloApp, modifier: Modifier) {
    val brain = app.brain
    Box(
        modifier.pointerInput(Unit) {
            detectTapGestures(onTap = {
                when (brain.state.value.state) {
                    PetState.SLEEPING -> brain.wake()
                    PetState.THINKING, PetState.SPEAKING -> app.chat.stop() // tap = "stop talking"
                    PetState.LISTENING -> { app.ears.cancelListening(); brain.calm() }
                    else -> brain.touch()
                }
            })
        },
    ) {
        val voiceLevel by app.speaker.level.collectAsStateWithLifecycle()
        FaceView(snap, brain.faceEvents, voiceLevel = { voiceLevel })
    }
}

/** Shows the version for 5 seconds after start, then hides it (no static UI = no burn-in). */
@Composable
private fun StartupVersionLabel(modifier: Modifier) {
    var show by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(5_000); show = false }
    AnimatedVisibility(visible = show, exit = fadeOut(), modifier = modifier.padding(24.dp)) {
        Text("Xolo ${BuildConfig.VERSION_NAME}", color = Color(0xFF606060), fontSize = 14.sp)
    }
}

/** Counts taps; returns true on the third tap within ~0.7 s of each other. */
private class TapCounter {
    private var count = 0
    private var last = 0L
    fun tap(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - last > 700) count = 0
        last = now
        count++
        if (count >= 3) { count = 0; return true }
        return false
    }
}
