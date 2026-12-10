package app.xolo.face

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import app.xolo.face.FaceTarget.Companion.BOUNCE
import app.xolo.face.FaceTarget.Companion.DIM
import app.xolo.face.FaceTarget.Companion.DOTS
import app.xolo.face.FaceTarget.Companion.GAZE_X
import app.xolo.face.FaceTarget.Companion.GAZE_Y
import app.xolo.face.FaceTarget.Companion.HEART
import app.xolo.face.FaceTarget.Companion.HEIGHT
import app.xolo.face.FaceTarget.Companion.LEFT_SCALE
import app.xolo.face.FaceTarget.Companion.LID_ANGLE
import app.xolo.face.FaceTarget.Companion.LID_BOTTOM
import app.xolo.face.FaceTarget.Companion.LID_TOP
import app.xolo.face.FaceTarget.Companion.OFFSET_Y
import app.xolo.face.FaceTarget.Companion.OPEN
import app.xolo.face.FaceTarget.Companion.RIGHT_SCALE
import app.xolo.face.FaceTarget.Companion.SPIRAL
import app.xolo.face.FaceTarget.Companion.SWEAT
import app.xolo.face.FaceTarget.Companion.TILT
import app.xolo.face.FaceTarget.Companion.WIDTH
import app.xolo.face.FaceTarget.Companion.WOBBLE
import app.xolo.face.FaceTarget.Companion.ZZZ
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val TWO_PI = (2 * PI).toFloat()

/** Things that change all the time, separate from the emotion shape. */
class IdleMotion(
    val blink: Float,   // 1 open .. 0 shut
    val gazeX: Float,
    val gazeY: Float,
    val driftX: Float,  // fraction of screen width
    val driftY: Float,  // fraction of screen height
    val yawn: Float,    // 0..1
    val time: Float,    // seconds, for bouncing/spinning extras
)

/**
 * Draws the whole face. Eyes are rounded shapes; eyelids and smiles are made by
 * drawing black shapes over them (the background is pure black, so that works).
 */
fun DrawScope.drawFace(p: FloatArray, color: Color, m: IdleMotion) {
    val baseW = size.minDimension * 0.26f
    val baseH = baseW * 1.25f
    val gap = baseW * 0.6f
    val t = m.time

    val bounceY = sin(t * TWO_PI * 1.6f) * p[BOUNCE] * baseH * 0.06f
    val wobbleDeg = sin(t * TWO_PI * 0.8f) * p[WOBBLE] * 7f
    val gx = (m.gazeX + p[GAZE_X]).coerceIn(-1.2f, 1.2f)
    val gy = (m.gazeY + p[GAZE_Y]).coerceIn(-1.2f, 1.2f)

    val cx = size.width / 2f + m.driftX * size.width + gx * baseW * 0.35f
    val cy = size.height / 2f + m.driftY * size.height + gy * baseH * 0.22f +
        p[OFFSET_Y] * baseH + bounceY

    val eyeColor = color.copy(alpha = (color.alpha * p[DIM]).coerceIn(0f, 1f))
    val shapeAlpha = (1f - max(p[HEART], p[SPIRAL])).coerceIn(0f, 1f)
    val spacing = gap / 2f + baseW * p[WIDTH] / 2f

    rotate(p[TILT] + wobbleDeg, pivot = Offset(cx, cy)) {
        for (side in intArrayOf(-1, 1)) {
            val s = if (side < 0) p[LEFT_SCALE] else p[RIGHT_SCALE]
            val ex = cx + side * spacing
            val w = baseW * p[WIDTH] * s * (1f + 0.12f * m.yawn)
            val fullH = baseH * p[HEIGHT] * s
            val h = max(fullH * p[OPEN] * m.blink * (1f - 0.75f * m.yawn), fullH * 0.05f)

            if (shapeAlpha > 0.01f) {
                drawRoundRect(
                    color = eyeColor.copy(alpha = eyeColor.alpha * shapeAlpha),
                    topLeft = Offset(ex - w / 2f, cy - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(min(w * 0.3f, h / 2f)),
                )
                // Top eyelid: a black block above a (tilted) lid line.
                if (p[LID_TOP] > 0.001f) {
                    val lineY = cy - h / 2f + p[LID_TOP] * h
                    rotate(-side * p[LID_ANGLE], pivot = Offset(ex, lineY)) {
                        drawRect(Color.Black, Offset(ex - w * 0.8f, lineY - h * 2f), Size(w * 1.6f, h * 2f))
                    }
                }
                // Smile: a black oval from below turns the eye into an arch.
                if (p[LID_BOTTOM] > 0.001f) {
                    val top = cy + h / 2f - p[LID_BOTTOM] * h
                    drawOval(Color.Black, Offset(ex - w * 0.75f, top), Size(w * 1.5f, h * 1.4f))
                }
            }
            if (p[HEART] > 0.01f) {
                val pulse = 1f + 0.08f * sin(t * TWO_PI * 1.3f)
                drawPath(
                    heartPath(ex, cy, baseW * 1.15f * p[HEART] * pulse * s),
                    color = eyeColor.copy(alpha = eyeColor.alpha * p[HEART]),
                )
            }
            if (p[SPIRAL] > 0.01f) {
                drawPath(
                    spiralPath(ex, cy, baseW * 0.55f * s, t * TWO_PI * 0.7f * side),
                    color = eyeColor.copy(alpha = eyeColor.alpha * p[SPIRAL]),
                    style = Stroke(width = baseW * 0.09f, cap = StrokeCap.Round),
                )
            }
        }
    }

    val rightOuter = cx + spacing + baseW * p[WIDTH] / 2f
    if (p[SWEAT] > 0.01f) drawSweat(rightOuter + baseW * 0.2f, cy - baseH * 0.6f, baseW, baseH, t, p[SWEAT] * p[DIM])
    if (p[ZZZ] > 0.01f) drawZzz(rightOuter, cy - baseH * 0.4f, baseW, baseH, t, eyeColor, p[ZZZ])
    if (p[DOTS] > 0.01f) drawDots(rightOuter + baseW * 0.15f, cy - baseH * 0.8f, baseW, t, eyeColor, p[DOTS])
}

private fun heartPath(cx: Float, cy: Float, s: Float) = Path().apply {
    moveTo(cx, cy + 0.38f * s)
    cubicTo(cx - 0.6f * s, cy - 0.02f * s, cx - 0.38f * s, cy - 0.55f * s, cx, cy - 0.2f * s)
    cubicTo(cx + 0.38f * s, cy - 0.55f * s, cx + 0.6f * s, cy - 0.02f * s, cx, cy + 0.38f * s)
    close()
}

private fun spiralPath(cx: Float, cy: Float, maxR: Float, rotation: Float) = Path().apply {
    val turns = 3f
    val steps = 120
    for (i in 0..steps) {
        val a = i / steps.toFloat() * turns * TWO_PI
        val r = maxR * i / steps
        val x = cx + r * cos(a + rotation)
        val y = cy + r * sin(a + rotation)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
}

private fun DrawScope.drawSweat(x: Float, y0: Float, baseW: Float, baseH: Float, t: Float, amount: Float) {
    val phase = (t * 0.35f) % 1f
    val y = y0 + phase * baseH * 0.7f
    val r = baseW * 0.09f
    val alpha = (amount * (1f - phase)).coerceIn(0f, 1f)
    val drop = Color(0xFF7FD4FF).copy(alpha = alpha)
    drawCircle(drop, radius = r, center = Offset(x, y))
    drawPath(Path().apply {
        moveTo(x - r * 0.95f, y - r * 0.3f)
        lineTo(x, y - r * 2.2f)
        lineTo(x + r * 0.95f, y - r * 0.3f)
        close()
    }, drop)
}

private fun DrawScope.drawZzz(x0: Float, y0: Float, baseW: Float, baseH: Float, t: Float, c: Color, amount: Float) {
    for (k in 0 until 3) {
        val phase = ((t * 0.22f) + k / 3f) % 1f
        val s = baseW * (0.14f + 0.14f * phase)
        val x = x0 + phase * baseW * 0.7f
        val y = y0 - phase * baseH * 1.1f
        val col = c.copy(alpha = c.alpha * amount * sin(phase * PI.toFloat()))
        val sw = s * 0.16f
        drawLine(col, Offset(x, y), Offset(x + s, y), sw, StrokeCap.Round)
        drawLine(col, Offset(x + s, y), Offset(x, y + s), sw, StrokeCap.Round)
        drawLine(col, Offset(x, y + s), Offset(x + s, y + s), sw, StrokeCap.Round)
    }
}

private fun DrawScope.drawDots(x0: Float, y: Float, baseW: Float, t: Float, c: Color, amount: Float) {
    val active = ((t * 2f) % 4f).toInt() // 0..3 dots lit, then repeat
    for (k in 0 until 3) {
        val lit = k < active
        drawCircle(
            c.copy(alpha = c.alpha * amount * if (lit) 1f else 0.25f),
            radius = baseW * 0.07f,
            center = Offset(x0 + k * baseW * 0.28f, y),
        )
    }
}
