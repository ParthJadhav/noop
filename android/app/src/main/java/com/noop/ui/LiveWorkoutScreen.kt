package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.HrZones
import com.noop.ble.StandardHrSource
import kotlinx.coroutines.delay

/**
 * Live workout mode (#238) — the in-exercise screen, on one screen with no scrolling: the sport and
 * elapsed time, live heart rate on the dial with its zone, the zone rail and three stat tiles, all from
 * the SAME live feed and scorers the rest of the app uses (no invented numbers). A strength workout
 * swaps the dial for the Strength Trainer's set card and adds a Log tab. Shown full-screen while a manual workout is active, entered from
 * the Start-workout control. Finish asks whether to save or discard, then dismisses.
 *
 * Live HR is the smoothed [AppViewModel.bpm]; the zone is derived from the user's HR-max via the
 * shared [HrZones] model; elapsed time ticks from the workout's start; effort is the running
 * [AppViewModel.ActiveWorkout.liveStrain] (StrainScorer over the captured window). Keeps the realtime
 * HR stream on while visible, ref-counted in the ViewModel so it hands off cleanly with Live/Health.
 */
@Composable
fun LiveWorkoutScreen(vm: AppViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val profile = remember { ProfileStore.from(context.applicationContext) }
    // Effort display scale (#268) — routes the live Effort read-out so it matches every other surface.
    val effortScale = UnitPrefs.effortScale(context)
    val bpm by vm.bpm.collectAsStateWithLifecycle()
    val activeWorkout by vm.activeWorkout.collectAsStateWithLifecycle()
    // Additive: instantaneous speed/cadence/power from a connected standard fitness sensor (RSC/CSC/CPS),
    // read ALONGSIDE HR by the SourceCoordinator's isolated StandardHrSource. Empty (all-null) when no such
    // sensor is feeding, so the readout below hides entirely — a plain HR-only workout looks unchanged. HR
    // / zone / effort above are untouched.
    val sensor by remember(context) {
        (context.applicationContext as com.noop.NoopApplication).sourceCoordinator.sensorMetrics
    }.collectAsStateWithLifecycle()

    // Keep the live HR stream on for the duration of the workout screen (ref-counted with Live/Health).
    DisposableEffect(Unit) {
        vm.requestRealtimeHr()
        onDispose { vm.releaseRealtimeHr() }
    }

    // Keep the screen awake while recording (#703). Opt-in, default off; the toggle lives in Settings.
    // Read the same pref key the iOS @AppStorage uses ("workoutKeepScreenOn") and flag the view's window
    // only while this screen is up, clearing it on the way out so normal screen-timeout resumes. Mirrors
    // iOS calling ScreenIdle.keepAwake(true) on appear and false on disappear.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val on = NoopPrefs.of(context).getBoolean("workoutKeepScreenOn", false)
        if (on) view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val w = activeWorkout
    // If the workout ended elsewhere (e.g. process restart cleared it), close out.
    LaunchedEffect(w == null) { if (w == null) onClose() }
    if (w == null) return

    val zoneSet = remember(profile.hrMax) { HrZones.zones(maxHR = profile.hrMax.toDouble()) }
    val zone = bpm?.let { zoneSet.zoneNumber(it.toDouble()) } ?: 0

    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(w.startMs) {
        while (true) { nowMs = System.currentTimeMillis(); delay(1000) }
    }
    val elapsedS = ((nowMs - w.startMs) / 1000).coerceAtLeast(0)
    var confirmFinish by remember { mutableStateOf(false) }

    // Strength sports get two tabs: the set in hand, and the log (WHOOP's Live Workout / Log split).
    val isStrength = StrengthSet.isStrength(w.sport.name)
    var showLog by remember { mutableStateOf(false) }
    // When the strength rest timer runs out (epoch ms). Held here, not in the set card, so it keeps
    // counting (and still buzzes) while the Log tab is showing.
    var restEndsMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(restEndsMs) {
        val end = restEndsMs ?: return@LaunchedEffect
        delay((end - System.currentTimeMillis()).coerceAtLeast(0))
        vm.buzz(1)   // rest over: one buzz on the wrist, so the phone can stay face down
        restEndsMs = null
    }

    Box(modifier = Modifier.fillMaxSize().background(SkinSheet)) {
        // One screen, no scrolling: the dial (or the set card) takes the height the rest leaves. This
        // replaces the scrolling stack of #845, whose fixed-height cards ran past a short screen.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = Metrics.screenPadding, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header: sport + elapsed clock.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Overline("Recording workout", color = Palette.metricRose)
                    Text(w.sport.name, style = NoopType.title1, color = Palette.textPrimary, maxLines = 1)
                }
                Text(
                    String.format("%d:%02d", elapsedS / 60, elapsedS % 60),
                    style = NoopType.number(34f), color = Palette.textPrimary,
                )
            }

            if (isStrength) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WorkoutTab("Live Workout", selected = !showLog, modifier = Modifier.weight(1f)) { showLog = false }
                    WorkoutTab("Log", selected = showLog, modifier = Modifier.weight(1f)) { showLog = true }
                }
            }

            if (isStrength && showLog) {
                StrengthLog(vm = vm, workout = w, modifier = Modifier.weight(1f))
            } else {
                if (isStrength) {
                    StrengthRunner(
                        vm = vm, workout = w, restEndsMs = restEndsMs, onRest = { restEndsMs = it },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    // Live heart rate on the dial, the zone named beneath. Effort is the tile below, not a
                    // second gauge, so the whole screen fits without scrolling.
                    HeartDial(bpm = bpm, hrMax = profile.hrMax, modifier = Modifier.weight(1f).fillMaxWidth())
                    Text(
                        if (zone >= 1) "Zone $zone · ${zoneName(zone)}" else "Below Zone 1",
                        style = NoopType.captionNumber,
                        color = if (zone >= 1) Palette.hrZoneColor(zone) else Palette.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ZoneRail(zone = zone, zoneSet = zoneSet)
                }

                // Live stats: avg / peak / effort, from the captured window. The strength screen has no
                // dial, so the live reading takes the first tile there.
                Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap), modifier = Modifier.fillMaxWidth()) {
                    if (isStrength) {
                        StatTile(modifier = Modifier.weight(1f), label = "HR", value = bpm?.toString() ?: "—",
                            accent = if (zone >= 1) Palette.hrZoneColor(zone) else Palette.textPrimary)
                    } else {
                        StatTile(modifier = Modifier.weight(1f), label = "Avg", value = if (w.avgHr > 0) "${w.avgHr}" else "—",
                            accent = if (w.avgHr > 0) Palette.metricRose else Palette.textPrimary)
                    }
                    StatTile(modifier = Modifier.weight(1f), label = "Peak", value = if (w.peakHr > 0) "${w.peakHr}" else "—",
                        accent = if (w.peakHr > 0) Palette.metricRose else Palette.textPrimary)
                    StatTile(modifier = Modifier.weight(1f), label = "Effort", value = UnitFormatter.effortDisplay(w.liveStrain, effortScale),
                        accent = Palette.strainColor(w.liveStrain))
                }

                // Additive sensor readout — only renders when a connected standard fitness sensor is feeding.
                SensorRow(sensor)
            }

            // Finish asks first: save, discard, or carry on.
            Button(
                onClick = { confirmFinish = true },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.statusCritical, contentColor = Palette.surfaceBase,
                ),
            ) { Text("Finish", style = NoopType.headline) }
        }
    }

    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Do you want to save or discard this workout?") },
            confirmButton = {
                TextButton(onClick = { vm.endWorkout(); onClose() }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmFinish = false }) { Text("Resume") }
                    TextButton(onClick = { vm.discardWorkout(); onClose() }) {
                        Text("Discard", color = Palette.statusCritical)
                    }
                }
            },
        )
    }
}

@Composable
private fun WorkoutTab(title: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) Palette.accent else Palette.surfaceRaised)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 9.dp),
    ) {
        Text(title, style = NoopType.subhead, color = if (selected) Palette.goldDeepText else Palette.textSecondary)
    }
}

/**
 * Live heart rate on the dial: the marks fill toward max heart rate, lit in the current zone's colour,
 * with the reading centred (a dash when there is none). Takes the largest square that fits the space it
 * is given, up to [maxSide], so the screens that use it can let it flex.
 */
@Composable
fun HeartDial(bpm: Int?, hrMax: Int, modifier: Modifier = Modifier, maxSide: Dp = 300.dp) {
    val zones = remember(hrMax) { HrZones.zones(maxHR = hrMax.toDouble()) }
    val zone = bpm?.let { zones.zoneNumber(it.toDouble()) } ?: 0
    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "Heart rate"
            stateDescription = bpm?.let { "$it beats per minute" } ?: "No reading"
        },
    ) {
        val side = minOf(maxWidth, maxHeight, maxSide)
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(side)) {
            SkinDial(
                fraction = bpm?.let { it.toFloat() / hrMax.coerceAtLeast(1) } ?: 0f,
                tint = if (zone >= 1) Palette.hrZoneColor(zone) else Palette.textPrimary,
                modifier = Modifier.fillMaxSize(),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (bpm != null) {
                    Text("$bpm", style = NoopType.number(side.value * 0.3f), color = Palette.textPrimary)
                } else {
                    // A thin dash: the house face draws its dash as a heavy bar at this size.
                    Text(
                        "–", fontSize = (side.value * 0.3f).sp, fontWeight = FontWeight.Light,
                        color = Palette.textTertiary,
                    )
                }
                Overline("BPM")
            }
        }
    }
}

/**
 * Additive readout for a connected standard fitness sensor (a footpod / bike speed-cadence sensor / power
 * meter) feeding RSC/CSC/CPS ALONGSIDE heart rate. Only the fields the sensor actually sent render — each
 * tile is dropped when its value is absent, and the whole row is hidden when nothing is present, so a plain
 * HR-only workout looks exactly as before. Honest units: speed km/h, cadence per-minute (steps for running
 * / rpm for cycling), power watts. Reuses the same metric tile as the HR stats grid; tinted with the Effort
 * world so it reads as part of the hero. Nothing here touches HR / zone / effort.
 */
@Composable
private fun SensorRow(sensor: StandardHrSource.SensorMetrics) {
    val speed = StandardHrSource.formatSpeedKmh(sensor.speedKmh)
    val cadence = StandardHrSource.formatCadence(sensor.cadence)
    val power = StandardHrSource.formatPowerWatts(sensor.powerWatts)
    if (speed == null && cadence == null && power == null) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Overline("Sensor")
        Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap), modifier = Modifier.fillMaxWidth()) {
            if (speed != null) {
                StatTile(modifier = Modifier.weight(1f), label = "Speed", value = "$speed km/h", accent = Palette.effortColor)
            }
            if (cadence != null) {
                StatTile(modifier = Modifier.weight(1f), label = "Cadence", value = "$cadence/min", accent = Palette.effortColor)
            }
            if (power != null) {
                StatTile(modifier = Modifier.weight(1f), label = "Power", value = "$power W", accent = Palette.effortColor)
            }
        }
    }
}

@Composable
private fun ZoneRail(zone: Int, zoneSet: com.noop.analytics.HrZoneSet) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            (1..5).forEach { z ->
                val active = z == zone
                val color = Palette.hrZoneColor(z)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(if (active) 38.dp else 30.dp)
                        .background(
                            if (active) color else color.copy(alpha = 0.18f),
                            RoundedCornerShape(8.dp),
                        )
                        .border(
                            1.dp,
                            if (active) color else Palette.hairline,
                            RoundedCornerShape(8.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Z$z",
                        style = NoopType.captionNumber,
                        color = if (active) Palette.goldDeepText else Palette.textTertiary,
                    )
                }
            }
        }
        // The bpm band of the current zone, so the rail reads as concrete, not abstract.
        val band = zoneSet.zones.firstOrNull { it.number == zone }
        Text(
            if (band != null)
                "Zone $zone: ${band.lower.toInt()} - ${band.upper.toInt()} bpm (${(band.lowerPct * 100).toInt()} - ${(band.upperPct * 100).toInt()}% max HR)"
            else "Warming up. Keep moving to climb into Zone 1.",
            style = NoopType.footnote,
            color = Palette.textTertiary,
        )
    }
}

private fun zoneName(zone: Int): String = when (zone) {
    1 -> "Recovery"
    2 -> "Fat burn"
    3 -> "Aerobic"
    4 -> "Threshold"
    5 -> "Maximum"
    else -> ""
}
