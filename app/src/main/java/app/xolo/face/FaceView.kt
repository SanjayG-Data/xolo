package app.xolo.face

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.xolo.brain.Emotion
import app.xolo.brain.FaceEvent
import app.xolo.brain.PetSnapshot
import app.xolo.brain.PetState
import app.xolo.senses.SeenFace
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random
import androidx.compose.animation.Animatable as ColorAnimatable

/** All the springs behind the face. */
private class FaceAnimator {
    val values = FaceTarget.NEUTRAL.toArray().map { Animatable(it) }
    val color = ColorAnimatable(FaceTarget.NEUTRAL.color)

    suspend fun animateTo(target: FaceTarget) = coroutineScope {
        val shape = spring<Float>(dampingRatio = 0.55f, stiffness = 260f)
        target.toArray().forEachIndexed { i, v -> launch { values[i].animateTo(v, shape) } }
        launch { color.animateTo(target.color, tween(450)) }
    }

    fun snapshot(): FloatArray = FloatArray(values.size) { values[it].value }
}

/**
 * The face: follows the brain's state and emotion, and adds idle life on top
 * (blinks, glances, look-arounds, yawns, slow drift against burn-in).
 *
 * Battery/heat: the canvas only redraws while something is moving. The 30 fps
 * "clock" only runs while an animated extra (hearts, Zzz, bounce...) is visible.
 */
@Composable
fun FaceView(
    snapshot: PetSnapshot,
    events: Flow<FaceEvent>,
    modifier: Modifier = Modifier,
    /** Loudness of Xolo's own voice (0..1); read only while drawing, so it doesn't recompose. */
    voiceLevel: () -> Float = { 0f },
    /** Where your face is (from the camera), or null; read a few times per second. */
    lookAt: () -> SeenFace? = { null },
) {
    val anim = remember { FaceAnimator() }
    val blink = remember { Animatable(1f) }
    val gazeX = remember { Animatable(0f) }
    val gazeY = remember { Animatable(0f) }
    val driftX = remember { Animatable(0f) }
    val driftY = remember { Animatable(0f) }
    val yawn = remember { Animatable(0f) }
    val listenPulse = remember { Animatable(0f) }
    var time by remember { mutableFloatStateOf(0f) }

    val sleeping = snapshot.state == PetState.SLEEPING
    val sleepy = snapshot.emotion == Emotion.SLEEPY && !sleeping
    val target = remember(snapshot.state, snapshot.emotion) {
        FaceTarget.forState(snapshot.state, snapshot.emotion)
    }

    // Emotion changes: spring to the new shape.
    LaunchedEffect(target) { anim.animateTo(target) }

    // Blinking every 2–6 s (slower and heavier when sleepy, never while asleep).
    LaunchedEffect(sleeping, sleepy) {
        if (sleeping) { blink.snapTo(1f); return@LaunchedEffect }
        while (isActive) {
            delay(if (sleepy) Random.nextLong(3_000, 7_000) else Random.nextLong(2_000, 6_000))
            val close = if (sleepy) 220 else 70
            val reopen = if (sleepy) 380 else 110
            blink.animateTo(0f, tween(close))
            if (sleepy) delay(250)
            blink.animateTo(1f, tween(reopen))
            if (!sleepy && Random.nextFloat() < 0.15f) { // occasional double blink
                delay(120)
                blink.animateTo(0f, tween(close))
                blink.animateTo(1f, tween(reopen))
            }
        }
    }

    // Looks at you when the camera sees you; otherwise small eye movements and look-arounds.
    LaunchedEffect(sleeping) {
        if (sleeping) { gazeX.animateTo(0f); gazeY.animateTo(0f); return@LaunchedEffect }
        val follow = spring<Float>(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)
        while (isActive) {
            val face = lookAt()
            if (face != null && SystemClock.elapsedRealtime() - face.at < 1_500) {
                launch { gazeX.animateTo(face.x * 0.85f, follow) }
                launch { gazeY.animateTo(face.y * 0.5f, follow) }
                delay(200)
                continue
            }
            delay(Random.nextLong(1_200, 4_000))
            if (lookAt() != null) continue
            if (Random.nextFloat() < 0.12f) {
                lookAround(gazeX, gazeY)
            } else {
                val look = spring<Float>(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
                val x = if (Random.nextFloat() < 0.3f) 0f else Random.nextFloat() * 0.6f - 0.3f
                val y = if (Random.nextFloat() < 0.3f) 0f else Random.nextFloat() * 0.4f - 0.2f
                launch { gazeX.animateTo(x, look) }
                gazeY.animateTo(y, look)
            }
        }
    }

    // Listening: a slow, gentle "breathing" of the eyes, so it is obvious Xolo is waiting for you.
    val listening = snapshot.state == PetState.LISTENING
    LaunchedEffect(listening) {
        if (!listening) { listenPulse.animateTo(0f, tween(250)); return@LaunchedEffect }
        while (isActive) {
            listenPulse.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
            listenPulse.animateTo(0f, tween(650, easing = FastOutSlowInEasing))
        }
    }

    // Yawning now and then while sleepy.
    LaunchedEffect(sleepy) {
        while (sleepy && isActive) {
            delay(Random.nextLong(12_000, 30_000))
            doYawn(yawn)
        }
    }

    // One-off requests (from the debug overlay, later from behaviors).
    LaunchedEffect(Unit) {
        events.collect { e ->
            when (e) {
                FaceEvent.YAWN -> launch { doYawn(yawn) }
                FaceEvent.LOOK_AROUND -> launch { lookAround(gazeX, gazeY) }
            }
        }
    }

    // Burn-in protection: every 40–90 s glide the whole face to a new spot nearby.
    LaunchedEffect(Unit) {
        val glide = tween<Float>(6_000, easing = FastOutSlowInEasing)
        while (isActive) {
            launch { driftX.animateTo(Random.nextFloat() * 0.07f - 0.035f, glide) }
            driftY.animateTo(Random.nextFloat() * 0.07f - 0.035f, glide)
            delay(Random.nextLong(40_000, 90_000))
        }
    }

    // A 30 fps clock, only while something keeps moving (saves battery).
    val needsClock by remember {
        derivedStateOf {
            val v = anim.values
            listOf(
                FaceTarget.HEART, FaceTarget.SPIRAL, FaceTarget.SWEAT, FaceTarget.ZZZ,
                FaceTarget.DOTS, FaceTarget.BOUNCE, FaceTarget.WOBBLE,
            ).any { v[it].value > 0.01f }
        }
    }
    LaunchedEffect(needsClock) {
        while (needsClock && isActive) {
            time = (SystemClock.uptimeMillis() % 3_600_000L) / 1000f
            delay(33)
        }
    }

    Canvas(modifier.fillMaxSize()) {
        drawRect(Color.Black)
        val values = anim.snapshot()
        // Talking: the eyes stretch a little with the loudness of the voice.
        val level = if (snapshot.state == PetState.SPEAKING) voiceLevel() else 0f
        values[FaceTarget.HEIGHT] *= 1f + 0.12f * level
        values[FaceTarget.WIDTH] *= 1f - 0.03f * level
        val pulse = listenPulse.value
        values[FaceTarget.HEIGHT] *= 1f + 0.07f * pulse
        values[FaceTarget.WIDTH] *= 1f + 0.05f * pulse
        drawFace(
            values,
            anim.color.value,
            IdleMotion(
                blink = blink.value,
                gazeX = gazeX.value,
                gazeY = gazeY.value,
                driftX = driftX.value,
                driftY = driftY.value,
                yawn = yawn.value,
                time = time,
            ),
        )
    }
}

private suspend fun lookAround(gazeX: Animatable<Float, AnimationVector1D>, gazeY: Animatable<Float, AnimationVector1D>) {
    val look = spring<Float>(dampingRatio = 0.65f, stiffness = Spring.StiffnessLow)
    val first = if (Random.nextBoolean()) 1f else -1f
    gazeX.animateTo(first * 0.95f, look); delay(700)
    gazeX.animateTo(-first * 0.95f, look); delay(700)
    gazeX.animateTo(0f, look)
}

private suspend fun doYawn(yawn: Animatable<Float, AnimationVector1D>) {
    yawn.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    delay(700)
    yawn.animateTo(0f, tween(1_300, easing = FastOutSlowInEasing))
}
