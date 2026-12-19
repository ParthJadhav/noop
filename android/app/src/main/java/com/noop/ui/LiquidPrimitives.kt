package com.noop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The gauge, the bar and the heart-rate line every screen shares, drawn flat. The names come from the
// earlier liquid design, so the call sites are unchanged. Mirrors Strand/Liquid/LiquidPrimitives.swift.

/** A ring of marks. [value] is 0..1 (null = no data). [animated] lets it fill on a change of value. */
@Composable
fun LiquidVessel(
    value: Double?,
    tint: Color,
    animated: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val fraction by animateFloatAsState(
        targetValue = (value ?: 0.0).toFloat(),
        animationSpec = if (animated && !rememberReduceMotion()) {
            tween(Motion.durationSlow, easing = Motion.easeOut)
        } else {
            snap()
        },
        label = "dial",
    )
    SkinDial(fraction = fraction, tint = tint, modifier = modifier)
}

/** A horizontal bar filled to [frac] (0..1). The bar is thin; [height] is kept as the room around it. */
@Composable
fun LiquidTube(
    frac: Double,
    tint: Color,
    height: Dp = 14.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.height(height)) {
        val bar = minOf(size.height, 6.dp.toPx())
        val y = size.height / 2f
        fun line(to: Float, color: Color) =
            drawLine(color, Offset(bar / 2f, y), Offset(maxOf(bar / 2f, to - bar / 2f), y), bar, StrokeCap.Round)
        line(size.width, Palette.textPrimary.copy(alpha = 0.16f))
        if (frac > 0) line(size.width * frac.coerceAtMost(1.0).toFloat(), tint)
    }
}

/** The heart-rate line. [bpm] is the recent series, drawn once it has two values. */
@Composable
fun LiquidThread(
    bpm: List<Double>,
    tint: Color = Palette.textPrimary,
    height: Dp = 96.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.height(height)) {
        if (bpm.size < 2) return@Canvas
        val low = bpm.min()
        val span = maxOf(10.0, bpm.max() - low)
        val pad = 6.dp.toPx()
        fun point(i: Int) = Offset(
            x = pad + i * (size.width - 2 * pad) / (bpm.size - 1),
            y = size.height - pad - ((bpm[i] - low) / span).toFloat() * (size.height - 2 * pad),
        )
        val line = Path().apply {
            moveTo(point(0).x, point(0).y)
            for (i in 1 until bpm.size) lineTo(point(i).x, point(i).y)
        }
        drawPath(line, tint, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(tint, radius = 4.dp.toPx(), center = point(bpm.size - 1))
    }
}

// MARK: - Shared liquid components (cross-platform: used by the Today AND the other liquid screens)

// MARK: - liquidPress — the tappable-liquid-card press response
//
// The Compose equivalent of the iOS `LiquidPressStyle` ButtonStyle. Compose has no ButtonStyle, so the
// idiomatic form is an InteractionSource-driven Modifier: a card wires its own `clickable`
// interactionSource into `Modifier.liquidPress(interactionSource)`, and while pressed it settles inward to
// 0.975 scale + dims to 0.86 alpha over a 160ms easeOut — cheap (a graphicsLayer transform), so it's free
// on static cards and makes every tap feel physical. Same numbers as the iOS style
// (scaleEffect 0.975 / opacity 0.86 / .easeOut(duration: 0.16)).

/**
 * Apply the "this liquid card was pressed" response, driven by the caller's [interactionSource]. Pass the
 * SAME `interactionSource` you gave the element's `clickable`, e.g.:
 *
 * ```
 * val interaction = remember { MutableInteractionSource() }
 * NoopCard(
 *     modifier = Modifier
 *         .clickable(interactionSource = interaction, indication = null) { onTap() }
 *         .liquidPress(interaction),
 * ) { ... }
 * ```
 *
 * While pressed the content settles to 0.975 scale + 0.86 alpha over a 160ms easeOut; on release it springs
 * back. Cheap (a `graphicsLayer` scale/alpha), so it's free on otherwise-static cards. Mirrors the iOS
 * `LiquidPressStyle` ButtonStyle. Honours Reduce Motion (snaps to the pressed/idle state with no easing).
 */
fun Modifier.liquidPress(interactionSource: InteractionSource): Modifier = composed {
    val reduced = rememberReduceMotion()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = if (reduced) tween(0) else tween(durationMillis = 160, easing = Motion.easeOut),
        label = "liquidPressScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = if (reduced) tween(0) else tween(durationMillis = 160, easing = Motion.easeOut),
        label = "liquidPressAlpha",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
    }
}

// MARK: - CountUpNumber — a bare numeric count-up (wraps the app's CountUpText)
//
// The iOS `CountUpNumber` is a tiny Animatable value that rolls an integer to its target inside a
// `withAnimation` block. The Android app ALREADY has `CountUpText` (NoopMotion.kt) — the same count-up
// behaviour, Reduce-Motion-aware — so this is a thin wrapper over it (NOT a re-implementation), formatting
// the rolled value as a plain rounded integer with monospaced/tabular figures. Reach for `CountUpText`
// directly when you need a custom format/units; use this only when a bare integer count-up is wanted.

/**
 * A bare integer count-up — the shown number rolls smoothly to [value] whenever it changes (and on first
 * appear). A thin wrapper over the app's [CountUpText] (NoopMotion.kt); it does NOT duplicate the count-up
 * logic. Renders the rounded integer in [style] / [color] (defaults to `NoopType.number(26f)`, tabular, and
 * `Palette.textPrimary`), matching the iOS `CountUpNumber(value:font:)` monospaced-digit numeral. Honours
 * Reduce Motion (via CountUpText).
 */
@Composable
fun CountUpNumber(
    value: Double,
    modifier: Modifier = Modifier,
    style: TextStyle = NoopType.number(26f),
    color: Color = Palette.textPrimary,
) {
    CountUpText(
        value = value,
        format = { "${Math.round(it)}" },
        style = style,
        color = color,
        modifier = modifier,
    )
}
