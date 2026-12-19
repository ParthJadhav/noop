package com.noop.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min
import kotlin.math.roundToInt

// MARK: - Locked component system (ported from StrandDesign/Components.swift + StrandCard.swift)
//
// Every screen composes ONLY these. Fixed dimensions + one spacing scale guarantee
// the uniform, instrument-grade look from the reference.

// MARK: - Glass tile surface
//
// A tile is lit from the top like the sheet under it: white 12% fading to 5%, with an edge to match and no
// shadow. `Modifier.frostedCardSurface()` is the one place the look lives. [tint] is accepted and unused, as
// in StrandDesign's FrostedCardSurface, so the call sites that name a domain are unchanged.

@Suppress("UNUSED_PARAMETER")
fun Modifier.frostedCardSurface(tint: Color? = null, cornerRadius: Dp = Metrics.cardRadius): Modifier =
    background(SkinGlass.fill, RoundedCornerShape(cornerRadius))
        .border(1.dp, SkinGlass.edge, RoundedCornerShape(cornerRadius))

// MARK: - NoopCard — the one card surface

@Composable
fun NoopCard(
    modifier: Modifier = Modifier,
    padding: Dp = Metrics.cardPadding,
    tint: Color? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(Metrics.cardRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .frostedCardSurface(tint = tint, cornerRadius = Metrics.cardRadius)
            .padding(padding),
    ) {
        content()
    }
}

// MARK: - DataPendingNote — the shared "what shows now vs what needs an import" banner
//
// A NoopCard with a leading AutoGraph glyph, a bold title and a body line. Every data
// screen drops one of these in its empty/partial state so the user always knows what is
// live now and what an import will backfill. Copy is passed verbatim by the call site.

@Composable
fun DataPendingNote(title: String, body: String, modifier: Modifier = Modifier) {
    NoopCard(modifier = modifier, padding = 18.dp) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                Icons.Filled.AutoGraph,
                contentDescription = null,
                tint = Palette.accent,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = NoopType.headline, color = Palette.textPrimary)
                Text(body, style = NoopType.subhead, color = Palette.textSecondary)
            }
        }
    }
}

// MARK: - SyncingHistoryNote — pulsing "history sync in progress" line (#77)
//
// Shown above a screen's empty state while the strap's historical offload runs, so a half-loaded
// screen ("No nights here yet") reads as in-progress rather than final. Shows the honest live
// signal — chunks pulled so far — never a percent (total pending is unknowable from the protocol,
// so a determinate bar would lie).

@Composable
fun SyncingHistoryNote(chunks: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatePill("Syncing strap history…", tone = StrandTone.Accent, pulsing = true)
        if (chunks > 0) {
            Text(
                "$chunks chunks pulled",
                style = NoopType.footnote,
                color = Palette.textSecondary,
            )
        }
    }
}

// MARK: - Overline label (ALL-CAPS, semibold, +0.8 tracking, secondary)

@Composable
fun Overline(text: String, modifier: Modifier = Modifier, color: Color = Palette.textSecondary) {
    Text(
        text = text.uppercase(),
        style = NoopType.overline,
        color = color,
        modifier = modifier,
    )
}

// MARK: - Section header

@Composable
fun SectionHeader(
    title: String,
    overline: String? = null,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (overline != null) Overline(overline)
            Text(title, style = NoopType.title2, color = Palette.textPrimary)
        }
        if (trailing != null) {
            Text(trailing, style = NoopType.footnote, color = Palette.textSecondary)
        }
    }
}

// MARK: - StrandTone (ported from StrandDesign/StatePill.swift)

enum class StrandTone(val color: Color) {
    Neutral(Palette.textSecondary),
    Accent(Palette.accent),
    Positive(Palette.statusPositive),
    Warning(Palette.statusWarning),
    Critical(Palette.statusCritical),
}

// MARK: - ConnectionDot — tiny status dot with optional breathing pulse halo

@Composable
fun ConnectionDot(
    tone: StrandTone = StrandTone.Positive,
    pulsing: Boolean = false,
    size: Dp = 9.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        // PERF (#scroll-jank): only spin up the infinite breathing transition when the dot ACTUALLY pulses.
        // The transition lived unconditionally here, so every static (non-pulsing) ConnectionDot — and there
        // are several on Today (each StatePill, source pill, etc.) — kept a running animation-clock
        // subscription invalidating the frame, for a halo that wasn't even drawn. Hoisting it into a child
        // that's composed only when `pulsing` means a still dot does zero per-frame work. Identical visuals.
        if (pulsing) {
            PulsingDotHalo(tone = tone, size = size)
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(tone.color),
        )
    }
}

/** The breathing halo behind a LIVE [ConnectionDot]. Isolated so the infinite transition only exists while
 *  the dot is actually pulsing (a still dot creates no animation subscription — the scroll-jank fix). */
@Composable
private fun PulsingDotHalo(tone: StrandTone, size: Dp) {
    val transition = rememberInfiniteTransition(label = "dot")
    val scale by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 2.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(Motion.breathPeriodMs, easing = Motion.easeInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dotScale",
    )
    val haloAlpha by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(Motion.breathPeriodMs, easing = Motion.easeInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dotHalo",
    )
    Box(
        modifier = Modifier
            .size(size)
            .drawBehind {
                drawCircleScaled(tone.color, scale, haloAlpha)
            },
    )
}

private fun DrawScope.drawCircleScaled(
    color: Color,
    scale: Float,
    alpha: Float,
) {
    drawCircle(color = color, radius = (size.minDimension / 2f) * scale, alpha = alpha)
}

// MARK: - StatePill — rounded pill with optional leading dot + tinted label
//
// The status chip behind SOLID / BUILDING / CALIBRATING / LIVE. The tone owns the hue:
//   • SOLID       → StrandTone.Accent/Positive — gold dot + gold@.12 fill + gold@.32 border + gold text
//   • BUILDING    → StrandTone.Warning re-valued to blue #4A90E2 by the theme lane
//   • CALIBRATING → StrandTone.Neutral — slate #8A94A4 (textTertiary world)
//   • LIVE        → gold tone + pulsing=true → the ConnectionDot grows a breathing gold halo
// Fill .12 / border .32 / text full-strength matches the Titanium & Gold spec on every tone.

@Composable
fun StatePill(
    title: String,
    tone: StrandTone = StrandTone.Neutral,
    showsDot: Boolean = true,
    pulsing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .background(tone.color.copy(alpha = 0.12f))
            .border(1.dp, tone.color.copy(alpha = 0.32f), shape)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .semantics { contentDescription = title },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showsDot) ConnectionDot(tone = tone, pulsing = pulsing, size = 7.dp)
        Text(title, style = NoopType.overline.copy(letterSpacing = 0.4.sp), color = tone.color)
    }
}

// MARK: - SourceBadge

@Composable
fun SourceBadge(text: String, tint: Color = Palette.accent, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Text(
        text = text.uppercase(),
        style = NoopType.overline.copy(fontSize = 10.sp, letterSpacing = 0.5.sp),
        color = tint,
        modifier = modifier
            .clip(shape)
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.30f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

// MARK: - TrendChip — a small tinted delta pill with a direction arrow.
//
// A compact trend pill: an up/down/flat arrow + the delta text, tinted to [color].
// Inferred direction comes from a leading +/− in the text (else flat). Sits in the
// corner of a StatTile or beside a metric value. Mirrors StrandDesign's TrendChip.

@Composable
fun TrendChip(text: String, color: Color = Palette.textTertiary, modifier: Modifier = Modifier) {
    val t = text.trim()
    val symbol = when {
        t.startsWith("+") || t.startsWith("▲") || t.lowercase().startsWith("up") -> "▲"
        t.startsWith("-") || t.startsWith("−") || t.startsWith("▼") || t.lowercase().startsWith("down") -> "▼"
        // No sign → a plain magnitude (e.g. a workout's "874 kcal"), not a trend: show NO direction
        // glyph. Previously this fell to "–", whose leading dash read as a negative ("-874 kcal" — #41).
        else -> null
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (symbol != null) Text(symbol, style = NoopType.captionNumber.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold), color = color)
        // Ellipsize rather than overflow if a caller constrains the chip's width (e.g. the workout
        // tiles' compactDelta path) — keeps the pill inside its share of the row (#332).
        Text(text, style = NoopType.captionNumber, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// MARK: - StatTile — uniform fixed-height metric tile
//
// PUBLIC API unchanged (label, value, caption, accent, delta, deltaColor); an optional
// [tint] was ADDED (defaulted to the accent) so each tile reads as part of its colour
// world via a faint card wash. The delta now renders as a TrendChip.

// MARK: - AutoSizeValue — a single-line value that SHRINKS to fit instead of truncating
//
// Compose (BOM 2024.06) has no `TextAutoSize`, and the metric/workout tiles are narrow with a
// trailing sparkline or kcal chip — so a value like "1h 52m" or a tile number was ellipsizing to
// "1…" (#319/#332). This steps the font down (to a 0.6× floor, matching the Swift tile's
// minimumScaleFactor) until the text fits one line, then holds. Resets when the text/style changes.
@Composable
internal fun AutoSizeValue(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    minScale: Float = 0.6f,
) {
    var scale by remember(text, style) { mutableStateOf(1f) }
    Text(
        text = text,
        color = color,
        style = style,
        fontSize = style.fontSize * scale,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
        onTextLayout = { result ->
            if (result.didOverflowWidth && scale > minScale) {
                scale = maxOf(minScale, scale - 0.08f)
            }
        },
    )
}

@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    accent: Color = Palette.textPrimary,
    delta: String? = null,
    deltaColor: Color = Palette.textTertiary,
    tint: Color? = null,
    // When true, the trailing delta chip yields width to the value instead of taking its full
    // intrinsic size. Used by the workout tiles, where a wide kcal chip (e.g. "1234 kcal") was
    // starving the duration column and clipping it to "4…"/"2…" on narrow phones (#332). The
    // default keeps the sparkline key-metric tiles (Rest/Respiratory/HRV) exactly as they were.
    compactDelta: Boolean = false,
) {
    // Each tile borrows its accent as a faint card wash, so a metric reads as part of its
    // colour world while staying legible on the deep blue-black. Falls back to the accent.
    NoopCard(modifier = modifier.height(Metrics.tileHeight), padding = 14.dp, tint = tint ?: accent) {
        Column {
            Overline(label)
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Value takes priority width and SHRINKS to fit (down to 0.6×) rather than
                // truncating to "1…", matching the Swift tile's minimumScaleFactor (#319/#332).
                // The chip keeps its intrinsic size at the end.
                AutoSizeValue(
                    value,
                    style = NoopType.number(26f),
                    color = accent,
                    modifier = Modifier.weight(1f),
                )
                if (delta != null) {
                    Spacer(Modifier.width(8.dp))
                    // In compact mode the chip shares the row's remaining space (fill = false, so it
                    // never grows past its content) — this guarantees the weighted value column keeps
                    // its half and the duration reads in full beside the kcal chip (#332).
                    TrendChip(
                        text = delta,
                        color = deltaColor,
                        modifier = if (compactDelta) Modifier.weight(1f, fill = false) else Modifier,
                    )
                }
            }
            if (caption != null) {
                Text(
                    caption, style = NoopType.footnote, color = Palette.textTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

// MARK: - InsightCard
//
// PUBLIC API unchanged; an optional [tint] was ADDED (defaulted to the status colour)
// so the coaching card sits in the same colour world as the score it summarises.

@Composable
fun InsightCard(
    category: String,
    status: String,
    detail: String,
    modifier: Modifier = Modifier,
    statusColor: Color = Palette.accent,
    tint: Color? = null,
) {
    NoopCard(modifier = modifier, padding = 18.dp, tint = tint ?: statusColor) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Overline(category)
            Text(status, style = NoopType.title1, color = statusColor)
            Text(detail, style = NoopType.subhead, color = Palette.textSecondary)
        }
    }
}

// MARK: - SegmentedPillControl — the ONE segmented control

@Composable
fun <T> SegmentedPillControl(
    items: List<T>,
    selection: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    // Per-segment availability (#943): a disabled segment stays VISIBLE (dimmed, not clickable) so the
    // control can teach that an option exists before it is usable, e.g. trend ranges that unlock as
    // history builds. Defaulted so every existing call site is untouched.
    enabled: (T) -> Boolean = { true },
) {
    val outerShape = RoundedCornerShape(50)
    // The track is a fixed-height pill; the selected pill FILLS that height so its inset is EQUAL on
    // every side (container padding 4, pill horizontal padding only). The old compact pill inside a
    // taller row left more vertical margin than horizontal — it read as off-centre. Mirrors iOS's
    // SegmentedPillControl refresh (segment height 36, pill fills it for an even inset).
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(outerShape)
            .background(Palette.surfaceInset)
            .border(1.dp, Palette.hairline, outerShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val selected = item == selection
            val itemEnabled = enabled(item)
            // The selected segment is white with ink on it; unselected stays clear, disabled dims further.
            val pillShape = RoundedCornerShape(50)
            val pillBg = if (selected) Modifier.background(Palette.accent, pillShape) else Modifier
            Box(
                modifier = Modifier
                    // Fill the track height so the pill's inset is equal top/bottom/left/right.
                    .fillMaxHeight()
                    .clip(pillShape)
                    .then(pillBg)
                    .then(if (itemEnabled) Modifier.clickableNoRipple { onSelect(item) } else Modifier)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(item),
                    // Tight enough for a label that wraps to two lines to stay inside the track.
                    style = NoopType.captionNumber.copy(lineHeight = 13.sp),
                    color = when {
                        selected -> Palette.goldDeepText
                        !itemEnabled -> Palette.textTertiary.copy(alpha = 0.45f)
                        else -> Palette.textTertiary
                    },
                )
            }
        }
    }
}

// MARK: - BevelGauge — the dial with a read-out
//
// The shared instrument behind RecoveryRing and StrainGauge: a [SkinDial] with a centred number and an
// optional wordmark / caption / state word. It owns no domain logic; callers pass the fraction, the tint and
// the centre read-out strings. Mirrors StrandDesign/BevelGauge.swift.

@Composable
fun BevelGauge(
    fraction: Double,
    tipColor: Color,
    numberText: String,
    modifier: Modifier = Modifier,
    captionText: String? = null,
    stateText: String? = null,
    supporting: String? = null,
    diameter: Dp = 200.dp,
    showsLabel: Boolean = true,
    wordmark: String? = null,    // RecoveryRing: micro ALL-CAPS mark above the number
) {
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.toFloat().coerceIn(0f, 1f),
        animationSpec = tween(Motion.durationSlow, easing = Motion.drawIn),
        label = "ringFill",
    )

    Box(
        modifier = modifier.size(diameter),
        contentAlignment = Alignment.Center,
    ) {
        SkinDial(fraction = animatedFraction, tint = tipColor, modifier = Modifier.size(diameter))

        if (showsLabel) {
            // Big bold number ≈ diameter * 0.30.
            val numberSp = diameter.value * 0.30f
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Micro ALL-CAPS NOOP wordmark above the number (RecoveryRing brand glyph).
                if (wordmark != null) {
                    Text(
                        text = wordmark.uppercase(),
                        style = NoopType.overline.copy(
                            fontSize = (numberSp * 0.16f).sp,
                            letterSpacing = (numberSp * 0.055f).sp,  // ≈ .34em wordmark tracking
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Palette.textPrimary,
                        modifier = Modifier.padding(bottom = 1.dp),
                    )
                }
                Text(
                    text = numberText,
                    style = NoopType.display(numberSp).copy(fontWeight = FontWeight.Bold),
                    color = Palette.textPrimary,
                )
                if (captionText != null) {
                    // Caption scales WITH the gauge (iOS: rounded(diameter*0.085, .medium)).
                    Text(
                        text = captionText,
                        style = NoopType.footnote.copy(
                            fontSize = (diameter.value * 0.085f).sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = Palette.textTertiary,
                    )
                }
                if (stateText != null) {
                    // State word scales with the gauge so it never overflows the small three-up rings
                    // (#403): stateSize = min(11, diameter*0.085), with the overline tracking scaled to
                    // match. Pinned to the original 11pt on the large solo-hero rings (≥130dp).
                    val stateSize = minOf(11f, diameter.value * 0.085f)
                    Text(
                        text = stateText,
                        style = NoopType.overline.copy(
                            fontSize = stateSize.sp,
                            letterSpacing = (NoopType.overlineTracking * stateSize / 11f).sp,
                        ),
                        color = tipColor,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (supporting != null) {
                    Text(
                        text = supporting,
                        style = NoopType.footnote,
                        color = Palette.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

// MARK: - GlowRing — a dial whose number counts up from 0 (Compose parity with iOS StrandDesign.GlowRing)

/**
 * The centre-number text style for a ring of the given [diameter] — the house numeral at `diameter * 0.36`,
 * Bold. The ONE source of truth for a ring's centre number, shared by [GlowRing]'s live label and the
 * carried-value overlay on the Today hero so a carried Charge, a clean value and (at the headline size)
 * "No Data" read with one consistent size + weight. Mirrors iOS `GlowRing.centerFont(diameter:)`.
 */
fun glowRingCenterTextStyle(diameter: Dp, color: Color = Palette.textPrimary): TextStyle =
    NoopType.number(diameter.value * 0.36f, weight = FontWeight.Bold).copy(color = color)

@Composable
fun GlowRing(
    fraction: Float,
    value: Double,
    color: Color,
    diameter: Dp,
    modifier: Modifier = Modifier,
    showsLabel: Boolean = true,
    format: (Double) -> String = { it.toInt().toString() },
) {
    val target = fraction.coerceIn(0f, 1f)
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val animFraction by animateFloatAsState(
        targetValue = if (started) target else 0f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
        label = "glowring-fraction",
    )
    val animValue by animateFloatAsState(
        targetValue = if (started) value.toFloat() else 0f,
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "glowring-value",
    )
    Box(modifier = modifier.size(diameter), contentAlignment = Alignment.Center) {
        SkinDial(fraction = animFraction, tint = color, modifier = Modifier.fillMaxSize())
        if (showsLabel) {
            Text(
                text = format(animValue.toDouble()),
                style = glowRingCenterTextStyle(diameter),
                maxLines = 1,
            )
        }
    }
}

// MARK: - RecoveryRing — the dial with the recovery number and state word

@Composable
fun RecoveryRing(
    score: Double,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    diameter: Dp = 240.dp,
    showsLabel: Boolean = true,
    valueFormat: ((Double) -> String)? = null,
) {
    BevelGauge(
        fraction = score / 100.0,
        tipColor = Palette.recoveryColor(score),
        numberText = valueFormat?.invoke(score) ?: score.toInt().toString(),
        stateText = Palette.recoveryState(score),
        supporting = supporting,
        diameter = diameter,
        showsLabel = showsLabel,
        wordmark = "NOOP",
        modifier = modifier,
    )
}

// MARK: - StrainGauge — the Effort hero gauge
//
// The Effort sibling of RecoveryRing: a [BevelGauge]. The dial lights to
// strain/outOf, with an "of N" caption naming the scale max. `outOf` is the maximum of the scale the
// passed [strain] is ON (default 21, WHOOP's Day-Strain axis). The Effort hero passes the value already
// converted to the user's selected display scale (#313) plus its matching max (100 or 21) and an optional
// [valueText] override for the centre numeral, so the dial, number and caption all read on one scale rather
// than being hardcoded to 0–21. Stays scale-agnostic — the caller owns the conversion (EffortScale is an
// app concern). Mirrors StrandDesign's StrainGauge.

@Composable
fun StrainGauge(
    strain: Double,
    modifier: Modifier = Modifier,
    outOf: Double = 21.0,
    valueText: String? = null,
    diameter: Dp = 240.dp,
    showsLabel: Boolean = true,
) {
    val clamped = strain.coerceIn(0.0, outOf)
    val fraction = if (outOf > 0) clamped / outOf else 0.0
    BevelGauge(
        fraction = fraction,
        // Tip tint sampled by the fill FRACTION so it spans the full ember→amber ramp identically on the
        // 0–100 and 0–21 display scales (a maxed gauge reaches the bright-amber peak, not a stuck ember).
        tipColor = Palette.effortTint(fraction),
        numberText = valueText
            ?: if (clamped % 1.0 == 0.0) clamped.toInt().toString() else String.format(java.util.Locale.US, "%.1f", clamped),
        captionText = "of ${outOf.toInt()}",
        diameter = diameter,
        showsLabel = showsLabel,
        modifier = modifier,
    )
}

// MARK: - ScreenScaffold (ported from Strand/Screens/ScreenScaffold.swift)
//
// Standard scrollable screen container: a title + optional subtitle header over the
// sheet its host paints, then a left-aligned content column with 28dp screen padding.

@Composable
fun ScreenScaffold(
    title: String?,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    // Top inset above the content. Defaults to the standard 28dp screen padding; a screen that
    // supplies its own compact header (Today, title = null) can pass a smaller value to tighten the
    // gap above its first element — Compose forbids negative padding, so this is how iOS's
    // `.padding(top: -16)` tightening is expressed.
    topPadding: Dp = 28.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 28.dp, end = 28.dp, top = topPadding, bottom = 28.dp),
        // #765: one shared inter-card spacing token (was a bare `20.dp`), so the eager + lazy scaffolds
        // and every screen through them keep the SAME uniform gap between top-level cards.
        verticalArrangement = Arrangement.spacedBy(Metrics.screenRowSpacing),
    ) {
        // Compact top bar: an optional LEADING action (e.g. the Today profile avatar, mirroring iOS's
        // avatar-leading header), the screen title/subtitle, then an optional trailing action (e.g. the
        // Support heart on Today). Mirrors the iOS ScreenScaffold slots from the WHOOP redesign (#23).
        // When BOTH title and subtitle are null the large-title header block is omitted entirely, so a
        // screen can supply its own custom header in `content` (iOS Today's compact top bar) — mirroring
        // the iOS ScreenScaffold which only renders the header `if title != nil || subtitle != nil`.
        if (title != null || subtitle != null) {
            Row(verticalAlignment = Alignment.Top) {
                if (leading != null) {
                    leading()
                    Spacer(Modifier.width(12.dp))
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (title != null) {
                        Text(title, style = NoopType.title1, color = Palette.textPrimary)
                    }
                    if (subtitle != null) {
                        Text(subtitle, style = NoopType.subhead, color = Palette.textSecondary)
                    }
                }
                if (trailing != null) trailing()
            }
        }
        content()
    }
}

// MARK: - LazyScreenScaffold
//
// A lazy twin of [ScreenScaffold] for screens whose content ends in a long list. The
// eager [ScreenScaffold] above builds every child up-front; with an 800+ day imported
// history that froze the app (and tripped Android's "close unresponsive app?" prompt)
// when Intelligence "ALL" was tapped (#345). LazyColumn builds only the rows on screen.
//
// The content slot is a [LazyListScope] (item { } / items(...)) rather than a ColumnScope,
// so callers stay explicit about what is a one-off header vs the lazily-built list — and
// every existing ScreenScaffold caller is untouched. The header, 28dp screen padding and
// the shared Metrics.screenRowSpacing inter-item gap match ScreenScaffold so the two read identically.

@Composable
fun LazyScreenScaffold(
    title: String?,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    // Mirrors ScreenScaffold: a screen with its own header (Today) can tighten the gap above its first
    // row, and supply leading/trailing header actions.
    // All defaulted, so the existing flat callers (Intelligence) are byte-for-byte untouched.
    topPadding: Dp = 28.dp,
    // The inter-row vertical spacing between top-level items. Defaults to the shared `screenRowSpacing`
    // (20dp) so every existing caller is byte-for-byte untouched; the liquid Today passes a tighter value
    // to match the iOS Today's compact `VStack(spacing: 12)` section rhythm (the maintainer's "iOS is
    // tighter/slicker" note). Scoped per-scaffold so no other screen's rhythm shifts.
    rowSpacing: Dp = Metrics.screenRowSpacing,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    // The header row: optional leading action, the title/subtitle, optional trailing action. Omitted
    // entirely when both title and subtitle are null (a screen supplying its own custom header). Matches
    // ScreenScaffold's header block so the eager + lazy scaffolds read identically.
    val header: (@Composable () -> Unit)? =
        if (title != null || subtitle != null || leading != null || trailing != null) {
            {
                Row(verticalAlignment = Alignment.Top) {
                    if (leading != null) {
                        leading()
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (title != null) {
                            Text(title, style = NoopType.title1, color = Palette.textPrimary)
                        }
                        if (subtitle != null) {
                            Text(subtitle, style = NoopType.subhead, color = Palette.textSecondary)
                        }
                    }
                    if (trailing != null) trailing()
                }
            }
        } else {
            null
        }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 28.dp, top = topPadding, end = 28.dp, bottom = 28.dp),
        // #765: the shared inter-card spacing token by default (Today/Explore + the eager screens share
        // one uniform card rhythm); a caller may pass a tighter [rowSpacing] (the liquid Today does, for
        // the iOS-compact section rhythm).
        verticalArrangement = Arrangement.spacedBy(rowSpacing),
    ) {
        if (header != null) {
            item { header() }
        }
        content()
    }
}

// MARK: - Slider field (label and value over the mark slider)
//
// The one editor for a bounded number: the label on the left, the value with its unit on the right, and
// [SkinSlider] underneath. Settings, onboarding, alarms, intervals and automations all use it.

@Composable
fun SliderField(
    label: String,
    valueText: String,
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    onValueChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    step: Double = 1.0,
    tint: Color = Palette.accent,
    /** What TalkBack reads as the value. Spell the unit out ("45 minutes"). */
    spokenValue: String = valueText,
    valueColor: Color = Palette.textPrimary,
    help: String? = null,
    enabled: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else Palette.disabledOpacity),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // The slider already speaks the label and the value, so the header stays out of TalkBack's way.
        Row(modifier = Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Overline(label, modifier = Modifier.weight(1f))
            Text(valueText, style = NoopType.bodyNumber, color = valueColor)
        }
        SkinSlider(
            value = value,
            onValueChange = { if (enabled) onValueChange(it) },
            range = range,
            modifier = if (enabled) Modifier else Modifier.semantics { disabled() },
            step = step,
            tint = tint,
            label = label,
            valueText = spokenValue,
        )
        if (help != null) Text(help, style = NoopType.footnote, color = Palette.textTertiary)
    }
}

/** [SliderField] over whole numbers. */
@Composable
fun SliderField(
    label: String,
    valueText: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    step: Int = 1,
    tint: Color = Palette.accent,
    spokenValue: String = valueText,
    valueColor: Color = Palette.textPrimary,
    help: String? = null,
    enabled: Boolean = true,
) = SliderField(
    label = label, valueText = valueText,
    value = value.toDouble(),
    range = range.first.toDouble()..range.last.toDouble(),
    onValueChange = { onValueChange(it.roundToInt()) },
    modifier = modifier, step = step.toDouble(), tint = tint,
    spokenValue = spokenValue, valueColor = valueColor, help = help, enabled = enabled,
)

// MARK: - Small interaction helper (clickable without ripple, for pill segments)

@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        indication = null,
        interactionSource = remember { MutableInteractionSource() },
        onClick = onClick,
    )
