package com.willkez.inkwell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import kotlin.math.PI
import kotlin.math.sin

private val GlowColours = listOf(Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFFFBBC05), Color(0xFF34A853))
private const val TAU = (2 * PI).toFloat()

/** Seconds since the animation began. Read it only while drawing, so a frame redraws without recomposing anything. */
@Composable
private fun rememberClock(): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) t.floatValue += (now - last) / 1_000_000_000f
            last = now
        }
    }
    return t
}

/** A band of colour that flows sideways, looping seamlessly: the first colour is repeated at the end. [rot] starts it on another colour. */
private fun flowing(width: Float, shift: Float, rot: Int = 0): Brush {
    val colours = List(GlowColours.size) { GlowColours[(it + rot) % GlowColours.size] }
    val start = (shift % 1f) * width
    return Brush.horizontalGradient(colours + colours.first(), startX = start, endX = start + width, tileMode = TileMode.Repeated)
}

/**
 * One wave. Each of the three sines has its own spatial frequency (in cycles across the width), speed and phase, and
 * none of them divide one another, so the crest never settles into a pattern: it keeps changing shape, like water.
 */
private class Wave(
    val k1: Float, val w1: Float, val p1: Float,
    val k2: Float, val w2: Float, val p2: Float,
    val k3: Float, val w3: Float, val p3: Float,
    val base: Float,     // where the surface sits, as a fraction of the height from the top
    val amp: Float,      // how far it swings, as a fraction of the height
    val breathe: Float,  // speed at which the swing itself grows and shrinks
    val drift: Float,    // speed at which the colours slide sideways
    val alpha: Float,
    val rot: Int,
)

private val Waves = listOf(
    Wave(0.9f, 0.9f, 0.0f, 1.7f, -1.3f, 1.1f, 3.1f, 2.1f, 2.4f, 0.55f, 0.30f, 0.37f, 0.11f, 0.55f, 0),
    Wave(1.3f, -0.7f, 2.0f, 2.3f, 1.1f, 0.4f, 0.7f, -1.9f, 4.1f, 0.62f, 0.26f, 0.29f, -0.08f, 0.50f, 1),
    Wave(0.6f, 1.2f, 4.2f, 2.9f, -0.8f, 3.3f, 1.9f, 1.6f, 1.0f, 0.70f, 0.22f, 0.43f, 0.14f, 0.45f, 2),
    Wave(1.1f, -1.0f, 5.5f, 0.5f, 1.7f, 2.2f, 3.7f, -0.6f, 0.3f, 0.78f, 0.18f, 0.51f, -0.12f, 0.40f, 3),
)

private fun DrawScope.drawWaves(t: Float, waves: List<Wave>, strength: Float) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val steps = (w / 10f).toInt().coerceIn(24, 160)
    val dx = w / steps
    for (wave in waves) {
        val swing = wave.amp * h * (0.75f + 0.25f * sin(t * wave.breathe * TAU + wave.p1))
        val path = Path()
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val y = wave.base * h + swing * (
                sin(TAU * wave.k1 * u + t * wave.w1 + wave.p1) +
                    0.6f * sin(TAU * wave.k2 * u + t * wave.w2 + wave.p2) +
                    0.35f * sin(TAU * wave.k3 * u + t * wave.w3 + wave.p3)
                ) / 1.95f
            if (i == 0) path.moveTo(0f, y) else path.lineTo(i * dx, y)
        }
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        drawPath(path, flowing(w, t * wave.drift, wave.rot), alpha = (wave.alpha * strength).coerceIn(0f, 1f))
    }
}

/** Soft pools of light that wander on slow, unrelated loops, so the colour never moves the same way twice. */
private fun DrawScope.drawBlobs(t: Float, radius: Float, strength: Float) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    GlowColours.forEachIndexed { i, colour ->
        val cx = w * (0.5f + 0.48f * sin(t * (0.31f + 0.13f * i) + i * 1.7f))
        val cy = h * (0.55f + 0.40f * sin(t * (0.47f - 0.07f * i) + i * 2.3f))
        val r = radius * (0.8f + 0.25f * sin(t * (0.6f + 0.1f * i) + i))
        drawRect(
            Brush.radialGradient(listOf(colour.copy(alpha = 0.65f * strength), Color.Transparent), center = Offset(cx, cy), radius = r),
        )
    }
}

/** Fills what it is drawn behind with drifting colour and waves (the status bar, while the assistant writes). */
@Composable
fun Modifier.aiShimmer(): Modifier {
    val clock = rememberClock()
    return drawBehind {
        val t = clock.value
        drawRect(flowing(size.width, t * 0.3f), alpha = 0.55f)
        drawBlobs(t, size.height * 2.2f, 0.9f)
        drawWaves(t, Waves, 0.8f)
    }
}

/** Light that rises from the bottom edge in rolling, ever-changing waves while the assistant writes. It takes no touches. */
@Composable
fun AiGlowEdge(modifier: Modifier = Modifier) {
    val clock = rememberClock()
    Box(
        modifier.fillMaxWidth().height(132.dp)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                val t = clock.value
                // The whole glow swells and settles on its own slow rhythm.
                val surge = 0.7f + 0.3f * sin(t * 1.1f) * sin(t * 0.43f + 1f)
                drawBlobs(t, size.height * 1.4f, surge)
                drawWaves(t, Waves, surge)
                // Fade to nothing towards the top, so it reads as light spilling up from the bar.
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), blendMode = BlendMode.DstIn)
            },
    )
}

/**
 * A little row of bars that rise and fall out of step, as a live "writing" sign inside the Stop pill.
 * Each bar has its own speed and phase.
 */
@Composable
fun AiWaveDots(modifier: Modifier = Modifier) {
    val clock = rememberClock()
    Box(
        modifier
            .height(16.dp)
            .drawBehind {
                val t = clock.value
                val n = 5
                val gap = size.width / n
                val bar = gap * 0.5f
                for (i in 0 until n) {
                    val a = 0.5f + 0.5f * sin(t * (2.1f + 0.7f * i) + i * 1.9f)
                    val hh = size.height * (0.25f + 0.75f * a)
                    drawRoundRect(
                        GlowColours[i % GlowColours.size],
                        topLeft = Offset(i * gap + (gap - bar) / 2f, (size.height - hh) / 2f),
                        size = Size(bar, hh),
                        cornerRadius = CornerRadius(bar / 2f),
                    )
                }
            },
    )
}
