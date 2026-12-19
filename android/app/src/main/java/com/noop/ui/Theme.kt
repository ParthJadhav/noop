package com.noop.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noop.R

// MARK: - Palette
//
// One dark blue sheet on every screen, white type, and white data; a low score or a warning turns warm.
// The values match StrandDesign/Palette.swift. Colours that get dimmed at their call sites are solid;
// only the lines and insets that sit on a tile are translucent.

object Palette {

    // Chart style: when CLASSIC, the DATA accessors below return the throwback red→green ramps.
    // Reads ChartStylePrefs.style (snapshot state) so a flip re-colours live.
    val isClassic: Boolean get() = ChartStylePrefs.style == ChartStyle.CLASSIC

    // Surfaces.
    val surfaceBase = Color(0xFF1E222D)
    val surfaceRaised = Color(0xFF323640)
    val surfaceOverlay = Color(0xFF353942)
    val surfaceInset = Color(0x12FFFFFF)
    val hairline = Color(0x24FFFFFF)
    val hairlineStrong = Color(0x4DFFFFFF)

    // Text.
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFFCECED1)
    val textTertiary = Color(0xFFA5A7AB)

    // Accent.
    val accent = Color(0xFFFFFFFF)
    val accentHover = Color(0xFFFFFFFF)
    val accentMuted = Color(0x1FFFFFFF)
    val focusRing = Color(0xFFFFFFFF)
    const val disabledOpacity = 0.45f

    // Recovery / Charge gradient.
    val recovery000 = Color(0xFFFFC9BC)
    val recovery030 = Color(0xFFFFC9BC)
    val recovery055 = Color(0xFFFFE6E0)
    val recovery078 = Color(0xFFFFFFFF)
    val recovery100 = Color(0xFFFFFFFF)

    /** Ordered gradient stops for the recovery scale (warm to white, or Classic red→green). */
    val recoveryStops: List<Pair<Float, Color>>
        get() = if (isClassic) ClassicRamp.recovery
                else listOf(0.00f to recovery000, 0.30f to recovery030, 0.55f to recovery055, 0.78f to recovery078, 1.00f to recovery100)

    // Strain / Effort ramp.
    val strain000 = Color(0xFF9A9BA0)
    val strain033 = Color(0xFFC0C1C5)
    val strain066 = Color(0xFFDFE0E1)
    val strain100 = Color(0xFFFFFFFF)

    val strainStops: List<Pair<Float, Color>>
        get() = if (isClassic) ClassicRamp.strain
                else listOf(0.00f to strain000, 0.33f to strain033, 0.66f to strain066, 1.00f to strain100)

    // Sleep stages (Classic adds a purple REM).
    val sleepAwake get() = if (isClassic) ClassicRamp.sleepAwake else Color(0xFFFFC9BC)
    val sleepLight get() = if (isClassic) ClassicRamp.sleepLight else Color(0xFF6F7279)
    val sleepDeep get() = if (isClassic) ClassicRamp.sleepDeep else Color(0xFFFFFFFF)
    val sleepREM get() = if (isClassic) ClassicRamp.sleepREM else Color(0xFFB0B2B6)

    // HR zones (Classic = grey→green→yellow→orange→red).
    val zone1 get() = if (isClassic) ClassicRamp.zone1 else Color(0xFF62656C)
    val zone2 get() = if (isClassic) ClassicRamp.zone2 else Color(0xFF8F9196)
    val zone3 get() = if (isClassic) ClassicRamp.zone3 else Color(0xFFC0C1C5)
    val zone4 get() = if (isClassic) ClassicRamp.zone4 else Color(0xFFFFFFFF)
    val zone5 get() = if (isClassic) ClassicRamp.zone5 else Color(0xFFFFC9BC)

    /** HR zones indexed 1..5; index 0 mirrors zone1 for convenience. */
    val hrZones: List<Color> get() = listOf(zone1, zone1, zone2, zone3, zone4, zone5)

    // Status (Classic = green/amber/red).
    val statusPositive get() = if (isClassic) ClassicRamp.statusPositive else Color(0xFFFFFFFF)
    val statusWarning get() = if (isClassic) ClassicRamp.statusWarning else Color(0xFFFFC9BC)
    val statusCritical get() = if (isClassic) ClassicRamp.statusCritical else Color(0xFFFFC9BC)

    // Per-metric accents (Classic = purple HRV, red risk).
    val metricCyan get() = if (isClassic) ClassicRamp.metricCyan else Color(0xFFFFFFFF)
    val metricPurple get() = if (isClassic) ClassicRamp.metricPurple else Color(0xFFFFFFFF)
    val metricAmber get() = if (isClassic) ClassicRamp.metricAmber else Color(0xFFFFFFFF)
    val metricRose get() = if (isClassic) ClassicRamp.metricRose else Color(0xFFFFC9BC)

    /** Distinct line colours for a chart of several series. */
    val seriesColors = listOf(Color(0xFFFFFFFF), Color(0xFF8FB2FF), Color(0xFFF2B84B), Color(0xFFFF9C8A))

    // Domain "colour worlds" (Classic: Charge green, Effort blue, Rest indigo, Stress amber).
    val chargeColor get() = if (isClassic) ClassicRamp.chargeColor else Color(0xFFFFFFFF)
    val chargeDeep get() = if (isClassic) ClassicRamp.chargeDeep else Color(0xFFA5A7AB)
    val chargeBright get() = if (isClassic) ClassicRamp.chargeBright else Color(0xFFFFFFFF)

    val effortColor get() = if (isClassic) ClassicRamp.effortColor else Color(0xFFFFFFFF)
    val effortDeep get() = if (isClassic) ClassicRamp.effortDeep else Color(0xFFA5A7AB)
    val effortBright get() = if (isClassic) ClassicRamp.effortBright else Color(0xFFFFFFFF)

    val restColor get() = if (isClassic) ClassicRamp.restColor else Color(0xFFFFFFFF)
    val restDeep get() = if (isClassic) ClassicRamp.restDeep else Color(0xFFA5A7AB)
    val restBright get() = if (isClassic) ClassicRamp.restBright else Color(0xFFFFFFFF)

    val stressColor get() = if (isClassic) ClassicRamp.stressColor else Color(0xFFFFFFFF)
    val stressDeep get() = if (isClassic) ClassicRamp.stressDeep else Color(0xFF8F9196)
    val stressBright get() = if (isClassic) ClassicRamp.stressBright else Color(0xFFFFC9BC)

    /** Deep → bright accent pairs (gauge stroke + diagonal card wash) per domain. */
    val chargeGradientStops: List<Pair<Float, Color>> get() = listOf(0.0f to chargeDeep, 1.0f to chargeBright)
    val effortGradientStops: List<Pair<Float, Color>> get() = listOf(0.0f to effortDeep, 1.0f to effortBright)
    val restGradientStops: List<Pair<Float, Color>> get() = listOf(0.0f to restDeep, 1.0f to restBright)
    // Stress ramp: white to warm, or Classic green→amber→red.
    val stressGradientStops: List<Pair<Float, Color>>
        get() = if (isClassic) ClassicRamp.stress else listOf(0.0f to stressDeep, 0.5f to stressColor, 1.0f to stressBright)

    /** Ink on a white fill is [goldDeepText]. */
    val gold = Color(0xFFFFFFFF)
    val goldLight = Color(0xFFFFFFFF)
    val goldDeep = Color(0xFFFFFFFF)
    val goldDeepText = Color(0xFF090E19)
    val signalYellow = Color(0xFFFFC9BC)

    val titaniumTop = Color(0xFFFFFFFF)
    val titaniumMid = Color(0xFFE4E5E6)
    val titaniumLow = Color(0xFFC0C1C5)
    val titaniumDeep = Color(0xFF6B737B)

    /** Titanium gradient stops (top → mid → low → deep) — tiles / avatars / icon (150°). */
    val titaniumGradient: List<Pair<Float, Color>>
        get() = listOf(0.0f to titaniumTop, 0.40f to titaniumMid, 0.75f to titaniumLow, 1.0f to titaniumDeep)

    /** Sparkline-head core. */
    val tipCore = Color(0xFFFFFFFF)

    // MARK: - Sampling helpers (mirror StrandPalette.sample / recoveryColor)

    /** Linear-interpolate two colors in sRGB space (matches StrandPalette.interpolate). */
    private fun lerp(a: Color, b: Color, t: Float): Color {
        val tt = t.coerceIn(0f, 1f)
        return Color(
            red = a.red + (b.red - a.red) * tt,
            green = a.green + (b.green - a.green) * tt,
            blue = a.blue + (b.blue - a.blue) * tt,
            alpha = a.alpha + (b.alpha - a.alpha) * tt,
        )
    }

    /** Sample a set of (location, color) stops at a normalized position 0..1. */
    fun sample(stops: List<Pair<Float, Color>>, position: Float): Color {
        if (stops.isEmpty()) return Color.Transparent
        if (stops.size == 1) return stops.first().second
        val t = position.coerceIn(0f, 1f)
        var lower = stops.first()
        var upper = stops.last()
        for (i in 0 until stops.size - 1) {
            val a = stops[i]
            val b = stops[i + 1]
            if (t >= a.first && t <= b.first) {
                lower = a; upper = b; break
            }
        }
        val span = upper.first - lower.first
        val localT = if (span > 0f) (t - lower.first) / span else 0f
        return lerp(lower.second, upper.second, localT)
    }

    /** Sample the recovery gradient at a recovery score 0..100. */
    fun recoveryColor(score: Double): Color = sample(recoveryStops, (score / 100.0).toFloat())

    /** Sample the strain gradient at an Effort value on the 0..100 scale. */
    fun strainColor(strain: Double): Color = sample(strainStops, (strain / 100.0).toFloat())

    /**
     * Effort tint sampled by a 0..1 fraction (e.g. value/scaleMax), spreading the full ember→amber
     * ramp. Prefer this for gauge tips / value-tinted accents so a high Effort reads as bright amber
     * rather than ember. strainColor() stays for callers holding a 0..100 value.
     */
    fun effortTint(fraction: Double): Color = sample(strainStops, fraction.coerceIn(0.0, 1.0).toFloat())

    /** The state word for a recovery score, per spec §9.3. */
    fun recoveryState(score: Double): String = when {
        score < 25 -> "DEPLETED"
        score < 50 -> "LOW"
        score < 70 -> "MODERATE"
        score < 88 -> "PRIMED"
        else -> "PEAK"
    }

    /** HR-zone color for a 1..5 zone index (clamped). */
    fun hrZoneColor(zone: Int): Color = hrZones[zone.coerceIn(1, 5)]

    /** The signature recovery gradient as a horizontal sweep brush (for bars). */
    fun recoveryBrush(): Brush =
        Brush.horizontalGradient(*recoveryStops.toTypedArray())

    /** The strain ramp as a horizontal sweep brush. */
    fun strainBrush(): Brush =
        Brush.horizontalGradient(*strainStops.toTypedArray())
}

// MARK: - DomainTheme (per-domain colours)
//
// Maps a daily-score domain (Charge / Effort / Rest / Stress) to its accent
// "colour world": a primary colour, a deep→bright gradient for gauge strokes and
// card washes, and a glow colour for blooms / end-cap halos. Every surface
// (layered gauge, frosted card tint, scenic hero) reads its colours from here so a
// screen only has to name its domain. Mirrors StrandDesign/DomainTheme.swift.

enum class DomainTheme {
    Charge,
    Effort,
    Rest,
    Stress;

    /** The dominant accent colour for the world. */
    val color: Color
        get() = when (this) {
            Charge -> Palette.chargeColor
            Effort -> Palette.effortColor
            Rest -> Palette.restColor
            Stress -> Palette.stressColor
        }

    /** The deep (low) end of the world's accent ramp. */
    val deep: Color
        get() = when (this) {
            Charge -> Palette.chargeDeep
            Effort -> Palette.effortDeep
            Rest -> Palette.restDeep
            Stress -> Palette.stressDeep
        }

    /** The bright (high) end of the world's accent ramp. */
    val bright: Color
        get() = when (this) {
            Charge -> Palette.chargeBright
            Effort -> Palette.effortBright
            Rest -> Palette.restBright
            Stress -> Palette.stressBright
        }

    /** Deep → bright gradient stops for gauge strokes and the diagonal card wash. */
    val gradientStops: List<Pair<Float, Color>>
        get() = when (this) {
            Charge -> Palette.chargeGradientStops
            Effort -> Palette.effortGradientStops
            Rest -> Palette.restGradientStops
            Stress -> Palette.stressGradientStops
        }

    /** The data gradient the world samples values along (Charge/Rest/Stress = recovery
     *  scale, Effort = strain ramp), used by sparklines and value-tinted strokes. */
    val dataStops: List<Pair<Float, Color>>
        get() = when (this) {
            Effort -> Palette.strainStops
            else -> Palette.recoveryStops
        }

    /** A short upper-case label for the world (CHARGE / EFFORT / REST / STRESS). */
    val label: String get() = name
}

// MARK: - Motion (ported from StrandDesign/Motion.swift §9.6)
//
// Physiological motion — breathe / pulse / flow, no cartoon bounce.

object Motion {
    // Durations (ms)
    const val durationFast = 180       // hover/press feedback
    const val durationStandard = 300   // card appear, fades
    const val durationSlow = 900       // ring arc, waveform ignite
    const val breathPeriodMs = 3200    // one breath cycle for ambient pulsing

    // Easings (Compose equivalents of the SwiftUI curves)
    val easeOut: Easing = LinearOutSlowInEasing
    val easeInOut: Easing = FastOutSlowInEasing
    val drawIn: Easing = LinearOutSlowInEasing
    val interactive: Easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
}

// MARK: - Shared UI tokens (ported Android-side from the StrandDesign contract)

object StrandAlpha {
    const val subtleLine = 0.60f
    const val selectedFill = 0.12f
    const val selectedBorder = 0.55f
    const val chartFillStrong = 0.28f
    const val chartFillSoft = 0.04f
    const val chartMarker = 0.35f
    const val chartShadow = 0.28f
    const val chartLabel = 0.95f
    const val unselectedBar = 0.88f
    const val warningFill = 0.12f
    const val warningBorder = 0.40f
}

// MARK: - Metrics (ported from StrandDesign/Components.swift NoopMetrics)

object Metrics {
    val space2 = 2.dp
    val space4 = 4.dp
    val space6 = 6.dp
    val space8 = 8.dp
    val space10 = 10.dp
    val space12 = 12.dp
    val space14 = 14.dp
    val space16 = 16.dp
    val space18 = 18.dp
    val space24 = 24.dp
    val cardRadius = 18.dp   // Bevel continuous radius (18–22dp)
    val cornerXs = 2.dp
    val cornerSm = 12.dp
    val cornerBadge = 6.dp
    val cornerPill = 50.dp
    val cardPadding = 16.dp
    val gap = 12.dp           // gap between cards
    val sectionGap = 28.dp    // gap between sections
    // #765: the ONE inter-card vertical spacing for a screen's top-level scroll rows. Both ScreenScaffold
    // and LazyScreenScaffold use this for `spacedBy(...)`, so every Today/Explore card sits on the same
    // rhythm instead of a bare `20.dp` literal repeated per scaffold (and Today no longer injects ad-hoc
    // Spacer rows that broke that rhythm). One token = uniform, consistent gaps across the screens.
    val screenRowSpacing = 20.dp
    val screenPadding = 24.dp
    val tileHeight = 108.dp   // every metric tile is this tall
    val chartHeight = 220.dp
    val divider = 1.dp
    val compactChartHeight = chartHeight - 90.dp
    val selectorTopUp = sectionGap - screenRowSpacing
    val iconButton = 36.dp
    val iconSmall = 18.dp
    val selectorPadding = 10.dp
    val selectorSpacing = 8.dp
    val sparkWidthWide = 48.dp   // inline trend beside a tile value — kept compact so the value (which
                                 // shrinks to fit, #332) keeps enough room to stay legible at full size
    val sparkWidth = 58.dp
    val sparkHeight = 22.dp
    val stageStripHeight = 34.dp
    val motionStripHeight = 40.dp   // #407 — the subordinate movement/restlessness trace under the hypnogram
    val trendStripHeight = 120.dp
    val sparklineHeight = 28.dp
    val segmentBarHeight = 18.dp
    val legendSwatch = 9.dp
    val legendLineWidth = 14.dp
    val legendLineHeight = 3.dp
    val progressHeight = 10.dp
}

// MARK: - Typography (ported from StrandDesign/Typography.swift §9.2)
//
// Jost everywhere, the same three files StrandDesign ships. Numeric/live styles request TABULAR
// figures via fontFeatureSettings = "tnum" (mirroring iOS .monospacedDigit()) so live values don't reflow; Monospace is reserved for the `mono` raw/log style only.

object NoopType {
    // SemiBold text is set in the Medium file and Bold in the SemiBold one, as on iOS.
    private val sans = FontFamily(
        Font(R.font.jost_regular, FontWeight.Normal),
        Font(R.font.jost_medium, FontWeight.Medium),
        Font(R.font.jost_medium, FontWeight.SemiBold),
        Font(R.font.jost_semibold, FontWeight.Bold),
    )
    private val monoFamily = FontFamily.Monospace

    /** Display 64–80 / Bold — the recovery ring number. Tight tracking (≈ -0.04em),
     *  tabular figures so a changing value never reflows. Mirrors StrandFont.display. */
    fun display(size: Float = 72f) = TextStyle(
        fontFamily = sans, fontWeight = FontWeight.Bold, fontSize = size.sp,
        letterSpacing = displayTracking(size).sp, fontFeatureSettings = "tnum",
    )

    /** The tight tracking for big display numbers (≈ -0.04em). Already applied inside
     *  display(); exposed to mirror StrandFont.displayTracking. */
    fun displayTracking(size: Float = 72f): Float = -size * 0.04f

    val title1 = TextStyle(fontFamily = sans, fontWeight = FontWeight.Bold, fontSize = 28.sp)
    val title2 = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
    val headline = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
    val body = TextStyle(fontFamily = sans, fontWeight = FontWeight.Normal, fontSize = 15.sp)
    val subhead = TextStyle(fontFamily = sans, fontWeight = FontWeight.Normal, fontSize = 13.sp)
    val caption = TextStyle(fontFamily = sans, fontWeight = FontWeight.Normal, fontSize = 12.sp)
    val footnote = TextStyle(fontFamily = sans, fontWeight = FontWeight.Normal, fontSize = 11.sp)

    /** Overline 11 / Bold, +1.4 tracking, ALL-CAPS at use site. */
    val overline = TextStyle(
        fontFamily = sans, fontWeight = FontWeight.Bold, fontSize = 11.sp,
        letterSpacing = 1.4.sp,
    )

    /** Mono 13 — raw / log views. */
    val mono = TextStyle(fontFamily = monoFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp)

    /** A numeric style at an arbitrary size — Jost with TABULAR figures
     *  ('tnum') so live values don't reflow. Mirrors StrandFont.number. */
    fun number(size: Float, weight: FontWeight = FontWeight.SemiBold) = TextStyle(
        fontFamily = sans, fontWeight = weight, fontSize = size.sp, fontFeatureSettings = "tnum",
    )

    fun mono(size: Float, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = monoFamily, fontWeight = weight, fontSize = size.sp,
    )

    val bodyNumber = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 15.sp, fontFeatureSettings = "tnum")
    val captionNumber = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, fontFeatureSettings = "tnum")
    val metricInline = number(15f)
    val chartValue = number(18f)
    val chartValueLarge = number(22f)
    val tileValue = number(24f)
    val tileValueLarge = number(26f)

    const val overlineTracking = 1.4f
}

// MARK: - Material3 bridge

/** The Material3 colour scheme. NOOP's own surfaces read `Palette.*` directly, so this only feeds
 *  Material components (text fields, switches, menus). */
private val NoopColorScheme = darkColorScheme(
    primary = Palette.accent,
    onPrimary = Palette.goldDeepText,
    primaryContainer = Palette.accentMuted,
    onPrimaryContainer = Palette.textPrimary,
    secondary = Palette.textSecondary,
    onSecondary = Palette.goldDeepText,
    background = Palette.surfaceBase,
    onBackground = Palette.textPrimary,
    surface = Palette.surfaceRaised,
    onSurface = Palette.textPrimary,
    surfaceVariant = Palette.surfaceOverlay,
    onSurfaceVariant = Palette.textSecondary,
    surfaceContainer = Palette.surfaceOverlay,
    outline = Palette.hairlineStrong,
    outlineVariant = Palette.hairline,
    error = Palette.recovery000,
    onError = Palette.goldDeepText,
)

private val NoopMaterialTypography = Typography(
    displayLarge = NoopType.display(72f),
    titleLarge = NoopType.title1,
    titleMedium = NoopType.title2,
    titleSmall = NoopType.headline,
    bodyLarge = NoopType.body,
    bodyMedium = NoopType.subhead,
    bodySmall = NoopType.caption,
    labelLarge = NoopType.headline,
    labelMedium = NoopType.caption,
    labelSmall = NoopType.overline,
)

private val NoopShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(Metrics.cardRadius),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** The one theme: dark, whatever the phone is set to. */
@Composable
fun NoopTheme(content: @Composable () -> Unit) {
    // Light status-/nav-bar icons; edge-to-edge keeps the bars transparent over the sheet.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = NoopColorScheme,
        typography = NoopMaterialTypography,
        shapes = NoopShapes,
        content = content,
    )
}
