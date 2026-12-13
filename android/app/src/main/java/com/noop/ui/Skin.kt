package com.noop.ui

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// The look, as in StrandDesign/Skin.swift: one dark blue sheet, lit from the top; white type in Jost; tiles
// lit the same way; gauges drawn as a ring of short marks. The flat colours live in [Palette].

/** The sheet behind every screen: #090E19 under 12% white at the top, fading evenly to 5% at the foot. */
val SkinSheet: Brush = Brush.verticalGradient(listOf(Color(0xFF272B35), Color(0xFF151A24)))

/** A tile's fill and edge, lit from the top like the sheet. */
object SkinGlass {
    val fill: Brush = Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x0DFFFFFF)))
    val edge: Brush = Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x1FFFFFFF)))
}

/** A full screen of sheet. Every top-level host (the app shell, onboarding, a full-screen dialog) sits on one. */
@Composable
fun SkinSurface(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize().background(SkinSheet),
        color = Color.Transparent,
        contentColor = Palette.textPrimary,
        content = content,
    )
}

/** How many of [count] marks a fraction lights. Anything above zero lights one, and only a full score lights
 *  them all. */
internal fun skinLitMarks(fraction: Float, count: Int): Int = when {
    fraction.isNaN() || fraction <= 0f -> 0
    fraction >= 1f -> count
    else -> (fraction * count).roundToInt().coerceIn(1, count - 1)
}

/** A gauge as a ring of marks, clockwise from the top, lit in [tint] with a soft glow. Draws in the square
 *  it is given. */
@Composable
fun SkinDial(fraction: Float, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.aspectRatio(1f)) {
        val side = min(size.width, size.height).toDp().value
        val width = max(1.6f, side / 24f)
        val count = if (side > 60f) 48 else if (side > 30f) 24 else 16
        val stroke = max(1.2f, width / 2f).dp.toPx()
        val outer = (side / 2f - width / 2f).dp.toPx()
        val inner = outer - (width * 1.8f).dp.toPx()
        val lit = skinLitMarks(fraction, count)
        // The lit marks glow in their own colour, as SkinDial's shadow does on Apple platforms. A blurred
        // stroke needs API 28 under hardware acceleration; older phones draw the marks without it.
        val glow = android.graphics.Paint().apply {
            isAntiAlias = true
            color = tint.copy(alpha = 0.7f).toArgb()
            strokeWidth = stroke
            strokeCap = android.graphics.Paint.Cap.ROUND
            maskFilter = BlurMaskFilter(width.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
        }
        for (mark in 0 until count) {
            val angle = mark.toFloat() / count * 2f * PI.toFloat() - PI.toFloat() / 2f
            val ray = Offset(cos(angle), sin(angle))
            if (mark < lit) {
                val from = center + ray * inner
                val to = center + ray * outer
                drawIntoCanvas { it.nativeCanvas.drawLine(from.x, from.y, to.x, to.y, glow) }
            }
            drawLine(
                color = if (mark < lit) tint else Color.White.copy(alpha = 0.28f),
                start = center + ray * inner,
                end = center + ray * outer,
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}
