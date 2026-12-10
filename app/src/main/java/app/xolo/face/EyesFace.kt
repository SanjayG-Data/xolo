package app.xolo.face

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Soft cyan, not pure white: easier on an AMOLED panel that is on all day. */
private val EyeColor = Color(0xFF4FE3F0)

/**
 * Phase 0 face: two rounded eyes on pure black that blink every 2–6 s
 * and keep drifting slightly (burn-in protection). Phase 1 replaces this
 * with the full emotion system.
 */
@Composable
fun EyesFace(modifier: Modifier = Modifier) {
    // 1f = fully open, 0.05f = closed
    val openness = remember { Animatable(1f) }
    // Gaze offset in "eye widths" (-1..1)
    val gazeX = remember { Animatable(0f) }
    val gazeY = remember { Animatable(0f) }
    // Slow whole-face drift in pixels, so nothing stays lit in one spot
    val driftX = remember { Animatable(0f) }
    val driftY = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2_000, 6_000))
            openness.animateTo(0.05f, tween(70))
            openness.animateTo(1f, tween(110))
            if (Random.nextFloat() < 0.15f) { // occasional double blink
                delay(120)
                openness.animateTo(0.05f, tween(70))
                openness.animateTo(1f, tween(110))
            }
        }
    }
    LaunchedEffect(Unit) {
        val look = spring<Float>(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow)
        while (true) {
            delay(Random.nextLong(1_500, 4_500))
            val bigLook = Random.nextFloat() < 0.2f
            val range = if (bigLook) 0.9f else 0.35f
            launch { gazeX.animateTo(Random.nextFloat() * 2 * range - range, look) }
            gazeY.animateTo((Random.nextFloat() * 2 - 1) * range * 0.5f, look)
            if (bigLook) {
                delay(900)
                launch { gazeX.animateTo(0f, look) }
                gazeY.animateTo(0f, look)
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            launch { driftX.animateTo(Random.nextFloat() * 60f - 30f, tween(20_000)) }
            driftY.animateTo(Random.nextFloat() * 40f - 20f, tween(20_000))
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val eyeW = size.minDimension * 0.28f
        val eyeH = eyeW * 1.25f
        val gap = eyeW * 0.55f
        val cx = size.width / 2f + driftX.value + gazeX.value * eyeW * 0.35f
        val cy = size.height / 2f + driftY.value + gazeY.value * eyeH * 0.25f
        val h = (eyeH * openness.value).coerceAtLeast(eyeH * 0.06f)
        for (side in listOf(-1f, 1f)) {
            val left = cx + side * (gap / 2f + eyeW / 2f) - eyeW / 2f
            drawRoundRect(
                color = EyeColor,
                topLeft = Offset(left, cy - h / 2f),
                size = Size(eyeW, h),
                cornerRadius = CornerRadius(eyeW * 0.32f, (h * 0.4f).coerceAtMost(eyeW * 0.32f)),
            )
        }
    }
}
