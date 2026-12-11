package com.macedonga.visor.stage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.macedonga.visor.core.design.Visor
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The launch mark, Skynet's reticle: the brackets lock, the ring draws, a scan line passes, the eye ignites and SKYNET
 * types out; it holds, then lifts into the pair as the black goes. [armed] holds from the first frame.
 */
@Stable
class MarkIntro(armed: Boolean) {
    private var armed by mutableStateOf(armed)
    internal val lit = Animatable(if (armed) 0f else 1f)
    internal val gone = Animatable(if (armed) 0f else 1f)

    /** The mark still holds the dark. */
    val holding: Boolean get() = armed || gone.value == 0f
    val showing: Boolean get() = armed || gone.value < 1f

    /** Hold the dark from this frame on, before [play] gets to run. */
    fun arm() {
        armed = true
    }

    /** The whole opening; [onLit] runs once the mark is lit. */
    suspend fun play(onLit: () -> Unit = {}) {
        try {
            lit.snapTo(0f)
            gone.snapTo(0f)
            armed = false
            delay(DARK_MS)
            lit.animateTo(1f, tween(LIGHT_MS, easing = LinearEasing))
            onLit()
            delay(HOLD_MS)
            gone.animateTo(1f, tween(LET_GO_MS, easing = SETTLE_EASE))
        } finally {
            // Cut short, it lets go at once rather than leave the dark over the screen.
            armed = false
            if (gone.value < 1f) {
                withContext(NonCancellable) {
                    lit.snapTo(1f)
                    gone.snapTo(1f)
                }
            }
        }
    }

    /** Returns once the mark has let go of the dark; at once when it is not playing. */
    suspend fun awaitLetGo() {
        snapshotFlow { holding }.first { !it }
    }
}

/** Draws [stage]'s [MarkIntro] while it shows, and takes the touches meant for the screen it hides. */
@Composable
fun MarkOverlay(stage: StageHolder) {
    val intro = stage.intro
    val showing by remember { derivedStateOf { intro.showing } }
    if (!showing) return
    val canvas = Visor.colors.canvas
    val red = Visor.colors.accent
    val measurer = rememberTextMeasurer()
    val wordStyle = Visor.type.hud.copy(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight(700), letterSpacing = 0.5.em, color = red)
    // The word as it types out, one more letter each; the whole word places them all.
    val typed = remember(measurer, wordStyle) { (0..WORD.length).map { measurer.measure(WORD.take(it), wordStyle) } }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
    ) {
        val going = SETTLE_EASE.transform(intro.gone.value)
        val lit = intro.lit.value
        drawRect(canvas, alpha = 1f - intro.gone.value)
        val alpha = 1f - going
        // The scan line crosses the whole screen while the mark lights.
        val scan = phase(lit, 0.3f, 0.85f)
        if (scan > 0f && scan < 1f) {
            val y = size.height * EASE.transform(scan)
            val fade = alpha * minOf(1f, scan * 8f, (1f - scan) * 8f)
            val glow = 14.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, red.copy(alpha = 0.35f), Color.Transparent), y - glow, y + glow), Offset(0f, y - glow), Size(size.width, 2 * glow), alpha = fade)
            drawRect(red, Offset(0f, y - 1.dp.toPx()), Size(size.width, 2.dp.toPx()), alpha = fade)
        }
        // Where the system splash draws it, then up to the middle of the pair as it lets go.
        val centre = Offset(size.width / 2, lerp(size.height / 2, stage.onWindow(0.5f, 0.5f, size.width).y, going))
        val k = GRID.toPx() / 108f * (1f - 0.18f * going)
        fun at(x: Float, y: Float) = Offset(centre.x + (x - 54f) * k, centre.y + (y - 54f) * k)
        // The mark unlit, as the splash shows it.
        reticle(::at, k, UNLIT, alpha)
        // Glow, then the brackets locking in from outside, the ring drawing from the top, the ticks, the eye.
        val glow = phase(lit, 0.6f, 1f)
        if (glow > 0f) {
            val r = 18f * k * lerp(0.6f, 1f, EASE.transform(glow)) * (1f + 0.25f * kotlin.math.sin(glow * Math.PI.toFloat()))
            drawCircle(Brush.radialGradient(listOf(GLOW, GLOW.copy(alpha = 0f)), centre, r), r, centre, alpha = alpha * minOf(1f, glow * 2f))
        }
        for ((i, corner) in CORNERS.withIndex()) {
            val p = phase(lit, 0.05f * i, 0.3f + 0.05f * i)
            if (p <= 0f) continue
            val out = 6f * (1f - back(p))
            val path = Path().apply {
                for (j in 0..4 step 2) {
                    val point = at(corner[j] + corner[6] * out, corner[j + 1] + corner[7] * out)
                    if (j == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                }
            }
            drawPath(path, red, alpha = alpha * minOf(1f, p * 3f), style = Stroke(3f * k, cap = StrokeCap.Square))
        }
        val ring = phase(lit, 0.15f, 0.6f)
        if (ring > 0f) {
            val r = 11.5f * k
            drawArc(red, -90f, 360f * EASE.transform(ring), false, Offset(centre.x - r, centre.y - r), Size(2 * r, 2 * r), alpha = alpha, style = Stroke(2.4f * k))
        }
        val ticks = phase(lit, 0.5f, 0.65f)
        if (ticks > 0f) {
            val blink = when {
                ticks < 0.4f -> ticks / 0.4f
                ticks < 0.6f -> 0.35f
                else -> 1f
            }
            for (t in TICKS) drawLine(red, at(t[0], t[1]), at(t[2], t[3]), 2.4f * k, alpha = alpha * blink)
        }
        val eye = phase(lit, 0.55f, 0.9f)
        if (eye > 0f) {
            val grow = if (eye < 0.6f) lerp(0.4f, 1.18f, EASE.transform(eye / 0.6f)) else lerp(1.18f, 1f, (eye - 0.6f) / 0.4f)
            val r = 5.5f * k * grow
            drawCircle(Brush.radialGradient(0f to EYE[0], 0.25f to EYE[1], 0.7f to EYE[2], 1f to EYE[3], center = centre, radius = r), r, centre, alpha = alpha * minOf(1f, eye * 2.5f))
        }
        // SKYNET under the mark, a letter at a time.
        val letters = (phase(lit, 0.65f, 1f) * WORD.length).toInt().coerceIn(0, WORD.length)
        if (letters > 0) {
            val whole = typed[WORD.length]
            val top = at(54f, 54f + 31.5f)
            drawText(typed[letters], topLeft = Offset(centre.x - whole.size.width / 2f, top.y), alpha = alpha)
        }
    }
}

/** The whole mark in one [color]: brackets, ring, ticks and the eye's disc, on the 108 grid placed by [at]. */
private fun DrawScope.reticle(at: (Float, Float) -> Offset, k: Float, color: Color, alpha: Float) {
    for (corner in CORNERS) {
        val path = Path().apply {
            for (j in 0..4 step 2) {
                val point = at(corner[j], corner[j + 1])
                if (j == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
            }
        }
        drawPath(path, color, alpha = alpha, style = Stroke(3f * k, cap = StrokeCap.Square))
    }
    val centre = at(54f, 54f)
    drawCircle(color, 11.5f * k, centre, alpha = alpha, style = Stroke(2.4f * k))
    for (t in TICKS) drawLine(color, at(t[0], t[1]), at(t[2], t[3]), 2.4f * k, alpha = alpha)
    drawCircle(color, 5.5f * k, centre, alpha = alpha)
}

/** How far [v] is through [from]..[to], from 0 to 1. */
private fun phase(v: Float, from: Float, to: Float): Float = ((v - from) / (to - from)).coerceIn(0f, 1f)

/** Past the end and back: a bracket that locks. */
private fun back(t: Float): Float {
    val u = t - 1f
    return 1f + 2.70158f * u * u * u + 1.70158f * u * u
}

/**
 * The mark of res/drawable/ic_launcher_foreground.xml on its 108 grid. Each corner bracket: three points, then the
 * direction it comes in from (x, y).
 */
private val CORNERS = listOf(
    floatArrayOf(34f, 41f, 34f, 34f, 41f, 34f, -1f, -1f),
    floatArrayOf(74f, 41f, 74f, 34f, 67f, 34f, 1f, -1f),
    floatArrayOf(34f, 67f, 34f, 74f, 41f, 74f, -1f, 1f),
    floatArrayOf(74f, 67f, 74f, 74f, 67f, 74f, 1f, 1f),
)
private val TICKS = listOf(
    floatArrayOf(54f, 38.5f, 54f, 43f),
    floatArrayOf(54f, 65f, 54f, 69.5f),
    floatArrayOf(38.5f, 54f, 43f, 54f),
    floatArrayOf(65f, 54f, 69.5f, 54f),
)
private const val WORD = "SKYNET"
private val UNLIT = Color(0xFF2A1416)
private val GLOW = Color(0x8CFF2A1A)
private val EYE = listOf(Color(0xFFFFF1EC), Color(0xFFFF4B2B), Color(0xFFC40F0F), Color(0xFF5A0505))

/** The splash draws the 108 dp icon grid at 288 dp. */
private val GRID = 288.dp
private val EASE = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
/** 2.2 s in all, most of it the mark lighting. */
private const val DARK_MS = 100L
private const val LIGHT_MS = 1250
private const val HOLD_MS = 250L
private const val LET_GO_MS = 600
