package app.xolo

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.xolo.system.XoloService
import app.xolo.setup.AboutScreen
import app.xolo.setup.SetupScreen
import app.xolo.setup.Setup
import app.xolo.brain.PetSnapshot
import app.xolo.brain.PetState
import app.xolo.debug.CrashReporter
import app.xolo.debug.DebugOverlay
import app.xolo.debug.shareText
import app.xolo.face.FaceView
import app.xolo.memory.MemoryScreen
import app.xolo.models.ModelsScreen
import app.xolo.senses.EyesMode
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
    /** Shows Android's "Allow Xolo to ...?" questions (set up inside setContent). */
    private var askPermissions: (List<String>) -> Unit = {}
    /** Goes up each time Android's permission question was answered (the setup screen watches it). */
    val permissionsChanged = mutableIntStateOf(0)

    /** Asks Android for these permissions (those already given are skipped). */
    fun ask(permissions: List<String>) {
        val missing = permissions.filterNot(::granted)
        if (missing.isEmpty()) return
        val asked = getSharedPreferences("xolo_permissions", MODE_PRIVATE)
        // Refused twice: Android won't ask again, so open Xolo's page in Android's settings instead.
        if (missing.all { asked.getBoolean(it, false) && !shouldShowRequestPermissionRationale(it) }) {
            Toast.makeText(this, "Tap Permissions, then allow it for Xolo.", Toast.LENGTH_LONG).show()
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
            return
        }
        asked.edit().apply { missing.forEach { putBoolean(it, true) } }.apply()
        askPermissions(missing)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val app = application as XoloApp
        val brain = app.brain
        // While a timer or alarm rings, Xolo shows over the lock screen and switches the screen on.
        lifecycleScope.launch {
            app.skills.isRinging.collect { ringing ->
                setShowWhenLocked(ringing)
                setTurnScreenOn(ringing)
            }
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                // Light text everywhere (without this, plain Text is black on our dark screens).
                CompositionLocalProvider(LocalContentColor provides Color(0xFFE8EAED)) {
                val snap by brain.state.collectAsStateWithLifecycle()

                // Microphone and camera permissions: asked once per start, when needed but not allowed.
                val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    updatePermissions()
                    permissionsChanged.intValue++
                }
                askPermissions = { perms -> if (perms.isNotEmpty()) permLauncher.launch(perms.toTypedArray()) }
                var screen by rememberSaveable { mutableStateOf(if (Setup.done(this@MainActivity)) Screen.FACE else Screen.SETUP) }
                val earsMode by app.ears.mode.collectAsStateWithLifecycle()
                val eyesMode by app.eyes.mode.collectAsStateWithLifecycle()
                var askedMic by rememberSaveable { mutableStateOf(false) }
                var askedCamera by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(earsMode, eyesMode, screen) {
                    if (screen == Screen.SETUP) return@LaunchedEffect // the setup screen asks itself
                    val need = buildList {
                        if (earsMode == EarsMode.NO_PERMISSION && !askedMic) { askedMic = true; add(Manifest.permission.RECORD_AUDIO) }
                        if (eyesMode == EyesMode.NO_PERMISSION && !askedCamera) { askedCamera = true; add(Manifest.permission.CAMERA) }
                    }
                    askPermissions(need)
                }
                var overlayOpen by rememberSaveable { mutableStateOf(false) }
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
                    } else if (screen == Screen.MEMORY) {
                        MemoryScreen(app) { screen = Screen.FACE }
                    } else if (screen == Screen.PROMPT) {
                        PromptEditorScreen(app.prompts, app.chat) { screen = Screen.FACE }
                    } else if (screen == Screen.SETUP) {
                        SetupScreen(app, this@MainActivity, onOpenModels = { screen = Screen.MODELS }) { screen = Screen.FACE }
                    } else if (screen == Screen.ABOUT) {
                        AboutScreen { screen = Screen.FACE }
                    } else if (!overlayOpen) {
                        FaceArea(snap, app, Modifier.fillMaxSize())
                    } else if (landscape) {
                        Row(Modifier.fillMaxSize()) {
                            FaceArea(snap, app, Modifier.weight(0.45f).fillMaxHeight())
                            DebugOverlay(snap, app, { overlayOpen = false }, { screen = Screen.MODELS }, { screen = Screen.PROMPT }, { screen = Screen.MEMORY }, { screen = Screen.SETUP }, { screen = Screen.ABOUT }, Modifier.weight(0.55f).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            FaceArea(snap, app, Modifier.weight(0.4f).fillMaxWidth())
                            DebugOverlay(snap, app, { overlayOpen = false }, { screen = Screen.MODELS }, { screen = Screen.PROMPT }, { screen = Screen.MEMORY }, { screen = Screen.SETUP }, { screen = Screen.ABOUT }, Modifier.weight(0.6f).fillMaxWidth())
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

                    StartupVersionLabel(
                        Modifier.align(Alignment.BottomCenter),
                        // Without a brain or ears Xolo can't talk or listen: say where to set it up.
                        hint = if (app.models.active() == null || !app.ears.modelsInstalled())
                            "Triple-tap the top-left corner to finish setting me up" else null,
                    )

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
        val app = application as XoloApp
        updatePermissions()
        app.eyes.setScreenOff(false)
        // Phase 6: the background service keeps the ears and eyes working when Xolo is not on screen.
        // Android only lets it start while Xolo is visible, so it is (re)started here.
        app.wakeUp() // loads the brain the first time
        app.ears.retryIfFailed()
        XoloService.handBack = { attachSenses() } // if the service stops while Xolo is on screen
        XoloService.start(this)
        if (!XoloService.running.value) attachSenses()
    }

    /** The screen holds the microphone, camera and sensors itself (no background service). */
    private fun attachSenses() {
        val app = application as XoloApp
        app.ears.setForeground(true)
        app.eyes.detach()
        app.eyes.attach(this, display?.rotation ?: 0)
        app.body.start()
    }

    override fun onStop() {
        val app = application as XoloApp
        XoloService.handBack = null
        if (XoloService.running.value) {
            app.eyes.setScreenOff(true) // fewer camera frames while nobody can see the face
        } else {
            app.ears.setForeground(false)
            app.eyes.detach()
            app.body.stop()
        }
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        (application as XoloApp).eyes.setDisplayRotation(display?.rotation ?: 0)
    }

    fun granted(permission: String) =
        // Before Android 13 there is no notification question: notifications are allowed unless switched off.
        if (permission == Manifest.permission.POST_NOTIFICATIONS && Build.VERSION.SDK_INT < 33) {
            NotificationManagerCompat.from(this).areNotificationsEnabled()
        } else checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun updatePermissions() {
        val app = application as XoloApp
        app.ears.setPermission(granted(Manifest.permission.RECORD_AUDIO))
        app.eyes.setPermission(granted(Manifest.permission.CAMERA))
        // A permission given just now: the background service may now have something to keep running.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) XoloService.start(this)
        app.bodyLink.permissionChanged()
    }

    /** Asks for permission to show notifications (the ringing alarm and "Xolo is awake"). */
    fun askNotificationPermission() {
        ask(listOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    /** Asks for the microphone (used by the debug overlay when the ears are switched on). */
    fun askMicPermission() {
        ask(listOf(Manifest.permission.RECORD_AUDIO))
    }

    /** Asks for the camera (used by the debug overlay when the eyes are switched on). */
    fun askCameraPermission() {
        ask(listOf(Manifest.permission.CAMERA))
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

private enum class Screen { FACE, MODELS, PROMPT, MEMORY, SETUP, ABOUT }

/**
 * The face, plus touch. A tap: wakes Xolo, stops it talking or listening, or surprises it
 * (many fast taps annoy it). Sliding a finger over it is petting (each ~150 dp = one stroke).
 */
@Composable
private fun FaceArea(snap: PetSnapshot, app: XoloApp, modifier: Modifier) {
    val behaviors = app.behaviors
    Box(
        modifier.pointerInput(Unit) {
            val strokePx = 150.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                var travel = 0f
                var strokes = 0
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    travel += (change.position - change.previousPosition).getDistance()
                    if (travel >= strokePx * (strokes + 1)) { strokes++; behaviors.onStroke() }
                    if (!change.pressed) break
                }
                if (strokes == 0) behaviors.onTap()
            }
        },
    ) {
        val voiceLevel by app.speaker.level.collectAsStateWithLifecycle()
        FaceView(snap, app.brain.faceEvents, voiceLevel = { voiceLevel }, lookAt = { app.eyes.face.value })
    }
}

/** Shows the version for 5 seconds after start, then hides it (no static UI = no burn-in). */
@Composable
private fun StartupVersionLabel(modifier: Modifier, hint: String? = null) {
    var show by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(if (hint != null) 15_000 else 5_000); show = false }
    AnimatedVisibility(visible = show, exit = fadeOut(), modifier = modifier.padding(24.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (hint != null) Text(hint, color = Color(0xFF9AA0A6), fontSize = 16.sp)
            Text("Xolo ${BuildConfig.VERSION_NAME}", color = Color(0xFF606060), fontSize = 14.sp)
        }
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
