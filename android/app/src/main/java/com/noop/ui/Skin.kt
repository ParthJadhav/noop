package com.noop.ui

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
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

// MARK: - The slider

/** [raw] snapped to the nearest [step] from the bottom of [range], and held inside it. */
internal fun skinSliderSnap(raw: Double, range: ClosedFloatingPointRange<Double>, step: Double): Double {
    val snapped = if (step > 0) range.start + ((raw - range.start) / step).roundToInt() * step else raw
    return snapped.coerceIn(range.start, range.endInclusive)
}

/**
 * A slider drawn like the dial: a row of marks, lit up to the value and glowing in [tint], with a taller
 * mark at the value. Tap to jump; drag to fine-tune. A drag never moves faster than one step per 4dp, so a
 * long range (pounds, max heart rate) still lands on the exact value. Only sideways drags are taken, so a
 * list still scrolls from on top of it. TalkBack sees an ordinary slider named [label], reading [valueText].
 * Mirrors StrandDesign's SkinSlider.
 */
@Composable
fun SkinSlider(
    value: Double,
    onValueChange: (Double) -> Unit,
    range: ClosedFloatingPointRange<Double>,
    modifier: Modifier = Modifier,
    step: Double = 1.0,
    tint: Color = Palette.accent,
    label: String = "",
    valueText: String? = null,
) {
    val span = range.endInclusive - range.start
    val track = Palette.textPrimary.copy(alpha = 0.28f)
    val dark = isSystemInDarkTheme()
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    fun set(raw: Double) {
        val next = skinSliderSnap(raw, range, step)
        if (next != current) change(next)
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics {
                if (label.isNotEmpty()) contentDescription = label
                if (valueText != null) stateDescription = valueText
                progressBarRangeInfo = ProgressBarRangeInfo(
                    value.toFloat(), range.start.toFloat()..range.endInclusive.toFloat(),
                    if (step > 0) (span / step).roundToInt() - 1 else 0,
                )
                setProgress { target -> set(target.toDouble()); true }
            }
            .pointerInput(range, step) {
                detectTapGestures { at -> set(range.start + span * (at.x / size.width)) }
            }
            .pointerInput(range, step) {
                var origin = 0.0
                var moved = 0f
                detectHorizontalDragGestures(onDragStart = { origin = current; moved = 0f }) { input, dx ->
                    input.consume()
                    moved += dx
                    set(origin + moved * min(span / size.width, step / 4.dp.toPx()))
                }
            },
    ) {
        val count = max(2, (size.width.toDp().value / 8f).toInt())
        val thumb = if (span > 0) (((value - range.start) / span) * (count - 1)).roundToInt().coerceIn(0, count - 1) else 0
        val inset = 2.dp.toPx()
        val gap = (size.width - inset * 2) / (count - 1)
        val stroke = 2.dp.toPx()
        val glow = android.graphics.Paint().apply {
            isAntiAlias = true
            color = tint.copy(alpha = 0.7f).toArgb()
            strokeWidth = stroke
            strokeCap = android.graphics.Paint.Cap.ROUND
            maskFilter = BlurMaskFilter(3.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
        }
        for (mark in 0 until count) {
            val x = inset + mark * gap
            val half = size.height * (if (mark == thumb) 0.5f else 0.24f) - stroke / 2f
            val lit = mark <= thumb
            if (lit && dark) drawIntoCanvas { it.nativeCanvas.drawLine(x, center.y - half, x, center.y + half, glow) }   // glow on a dark sheet only
            drawLine(
                color = if (lit) tint else track,
                start = Offset(x, center.y - half),
                end = Offset(x, center.y + half),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** [SkinSlider] over whole numbers. */
@Composable
fun SkinSlider(
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange,
    modifier: Modifier = Modifier,
    step: Int = 1,
    tint: Color = Palette.accent,
    label: String = "",
    valueText: String? = value.toString(),
) = SkinSlider(
    value = value.toDouble(),
    onValueChange = { onValueChange(it.roundToInt()) },
    range = range.first.toDouble()..range.last.toDouble(),
    modifier = modifier, step = step.toDouble(), tint = tint, label = label, valueText = valueText,
)

// MARK: - Rows, fields and sheets

/** One tile row: an optional [label], its [value], and a chevron when the row opens something. */
@Composable
fun SkinRow(
    value: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    muted: Boolean = false,
    chevron: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .frostedCardSurface(cornerRadius = 14.dp)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        if (label != null) {
            Text(label, style = NoopType.subhead, color = Palette.textSecondary)
            Spacer(Modifier.weight(1f))
        }
        Text(
            value, style = NoopType.body, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (muted) Palette.textTertiary else Palette.textPrimary,
            modifier = if (label == null) Modifier.weight(1f) else Modifier,
        )
        if (chevron) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                tint = Palette.textTertiary, modifier = Modifier.size(Metrics.iconSmall),
            )
        }
    }
}

/** A text field on a tile: inset by default, or on the frosted card surface with [frosted]. */
@Composable
fun SkinField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    unit: String? = null,
    frosted: Boolean = false,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = NoopType.body.copy(color = Palette.textPrimary),
        cursorBrush = SolidColor(Palette.accent),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { field ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = (if (frosted) Modifier.frostedCardSurface(cornerRadius = 14.dp)
                else Modifier.background(Palette.surfaceInset, RoundedCornerShape(12.dp)))
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = NoopType.body, color = Palette.textTertiary, maxLines = 1)
                    field()
                }
                if (unit != null) Text(unit, style = NoopType.footnote, color = Palette.textTertiary)
            }
        },
    )
}

/** A bottom sheet on the house surface. It closes by swipe or back; there is no close button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoopSheet(
    onDismiss: () -> Unit,
    fullHeight: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.surfaceOverlay,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fullHeight) Modifier.fillMaxHeight(0.92f) else Modifier)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = Metrics.screenPadding)
                .padding(bottom = 24.dp),
        ) { content() }
    }
}
