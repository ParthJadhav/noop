package com.noop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.Sport
import com.noop.analytics.WorkoutSport
import kotlinx.coroutines.delay

/**
 * The shared "Start a workout" picker — sport search + GPS toggle, then [AppViewModel.startWorkout].
 * Lives in one place so both the Live screen and the Workouts screen open the SAME sheet (#115).
 *
 * GPS needs ACCESS_FINE_LOCATION, which the BLE flow does NOT grant on Android 12+, so a GPS start
 * requests it first and falls back to a route-less workout if denied (#101). Calls [onDismiss] once
 * the workout has started (or the user cancels).
 */
@Composable
fun StartWorkoutSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Sport>(WorkoutSport.default) }
    var gpsOn by remember(selected) { mutableStateOf(selected.isDistanceSport) }
    val filtered = WorkoutSport.all.filter { it.name.contains(query, ignoreCase = true) }
    val sportScroll = rememberScrollState()
    // Live workout mode (#238): once a workout begins, the sheet transitions IN PLACE into the full
    // in-exercise screen — staying mounted so its state survives — and only tells the parent to close
    // (onDismiss) when the live workout itself is closed. Hosted HERE so BOTH entry points (Live +
    // Workouts) that use this sheet get the live workout without each screen wiring it.
    var showLiveWorkout by remember { mutableStateOf(false) }
    val startWithGps = rememberRequestLocation { granted ->
        vm.startWorkout(selected, gpsEnabled = gpsOn && granted)
        showLiveWorkout = true
    }

    if (showLiveWorkout) {
        Dialog(
            onDismissRequest = { showLiveWorkout = false; onDismiss() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            LiveWorkoutScreen(vm = vm, onClose = { showLiveWorkout = false; onDismiss() })
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start a workout") },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("Search sport") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(
                    modifier = Modifier.heightIn(max = 240.dp)
                        .simpleVerticalScrollbar(sportScroll)
                        .verticalScroll(sportScroll),
                ) {
                    filtered.forEach { sp ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { selected = sp; gpsOn = sp.isDistanceSport }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(
                                sp.name, style = NoopType.body,
                                color = if (sp == selected) Palette.accent else Palette.textPrimary,
                            )
                            if (sp.isDistanceSport) {
                                Spacer(Modifier.width(6.dp))
                                Text("· GPS", style = NoopType.footnote, color = Palette.textTertiary)
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text("Track GPS route", style = NoopType.body, color = Palette.textPrimary)
                    Spacer(Modifier.weight(1f))
                    Switch(checked = gpsOn, onCheckedChange = { gpsOn = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (gpsOn) {
                    startWithGps() // requests location, then starts + opens live workout in the callback (#101)
                } else {
                    vm.startWorkout(selected, gpsEnabled = false)
                    showLiveWorkout = true
                }
            }) {
                Text("Start ${selected.name}")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * Start-a-workout entry for the Workouts screen (#115) — mirrors the Live screen's control so a user
 * can begin a session from either place. Shows a compact "running" banner while a workout is active
 * (the rich live card stays on Live), the "Start workout" button when a strap is bonded, or nothing
 * when there's no strap to stream from (matching Live, which only offers the start when bonded).
 */
@Composable
fun WorkoutStartSection(vm: AppViewModel) {
    val live by vm.live.collectAsStateWithLifecycle()
    val activeWorkout by vm.activeWorkout.collectAsStateWithLifecycle()
    var showSportPicker by remember { mutableStateOf(false) }
    // Live workout mode (#238): the full-screen in-exercise view. StartWorkoutSheet opens it the
    // moment a workout begins; this re-entry lets the user re-open it from the compact banner after
    // dismissing. Closing just hides the overlay — the workout keeps recording in the background.
    var showLiveWorkout by remember { mutableStateOf(false) }

    val w = activeWorkout
    if (w != null) {
        var nowMs by remember { mutableStateOf(w.startMs) }
        LaunchedEffect(w.startMs) {
            while (true) { nowMs = System.currentTimeMillis(); delay(1000) }
        }
        val elapsedS = ((nowMs - w.startMs) / 1000).coerceAtLeast(0)
        NoopCard {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("● ${w.sport.name.uppercase()}", style = NoopType.overline, color = Palette.statusCritical)
                Spacer(Modifier.width(10.dp))
                Text(
                    String.format("%d:%02d", elapsedS / 60, elapsedS % 60),
                    style = NoopType.title2, color = Palette.textPrimary,
                )
                Spacer(Modifier.weight(1f))
                // Re-open the full-screen live workout view.
                OutlinedButton(
                    onClick = { showLiveWorkout = true },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.accent),
                ) { Text("Open", style = NoopType.captionNumber) }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { vm.endWorkout() },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.statusCritical, contentColor = Palette.surfaceBase,
                    ),
                ) { Text("End", style = NoopType.captionNumber) }
            }
        }
    } else if (live.bonded) {
        Button(
            onClick = { showSportPicker = true },
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Palette.accent, contentColor = Palette.surfaceBase,
            ),
        ) { Text("Start workout", style = NoopType.captionNumber) }
    }

    if (showSportPicker) {
        StartWorkoutSheet(vm = vm, onDismiss = { showSportPicker = false })
    }

    // The full-screen live workout overlay (#238). A plain full-screen Dialog so it floats over
    // whichever screen launched it. Dismiss just hides it; End (inside) stops the workout.
    if (showLiveWorkout && activeWorkout != null) {
        Dialog(
            onDismissRequest = { showLiveWorkout = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            LiveWorkoutScreen(vm = vm, onClose = { showLiveWorkout = false })
        }
    }
}

// MARK: - Start Activity (WHOOP-style entry: + button, pre-session screen, countdown)
//
// Shape taken from WHOOP's Android app 5.483.0 (string resources, read statically): a floating + that fans
// out START ACTIVITY / STRENGTH TRAINER / ADD ACTIVITY, a pre-session screen (live heart rate, selected
// activity, GPS), a 3-2-1 countdown, then the live screen. The structure is borrowed; colours, type and
// icons are NOOP's own. Mirrors iOS ActivityFab / StartActivityView / ActivityPicker.

private const val LAST_SPORT_KEY = "startActivity.lastSport"

/** Up to four distinct sports from the latest workouts ([rows] newest first), for the top of the activity list. */
internal fun recentSports(rows: List<com.noop.data.WorkoutRow>): List<String> =
    rows.asSequence().map { WorkoutEditing.displaySport(it.sport) }.distinct().take(4).toList()

/** The catalogue sport called [name], or that name as a sport of its own (typed "Other", no GPS). */
private fun sportNamed(name: String): Sport =
    WorkoutSport.all.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
        ?: WorkoutSport.default.copy(name = name.trim())

/**
 * Choose an activity: the recent ones first, then the whole catalogue, with search. Tapping a row picks it
 * and closes the sheet. With [allowCustom], what was typed is offered as an activity of its own when the
 * catalogue has no such name.
 */
@Composable
fun ActivityPicker(
    selected: String,
    recents: List<String>,
    onDismiss: () -> Unit,
    allowCustom: Boolean = false,
    onPick: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val typed = query.trim()
    val row: @Composable (String, String?) -> Unit = { name, caption ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = name == selected, role = Role.RadioButton) { onPick(name); onDismiss() }
                .padding(vertical = 12.dp),
        ) {
            Text(name, style = NoopType.body, color = Palette.textPrimary)
            if (caption != null) Text(caption, style = NoopType.footnote, color = Palette.textTertiary)
            Spacer(Modifier.weight(1f))
            if (name == selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(Metrics.iconSmall))
            }
        }
    }
    NoopSheet(onDismiss = onDismiss, fullHeight = true) {
        Text("Activities", style = NoopType.title2, color = Palette.textPrimary)
        Spacer(Modifier.height(16.dp))
        SkinField(query, { query = it }, placeholder = "Search for activities")
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (typed.isEmpty()) {
                if (recents.isNotEmpty()) {
                    Overline("Most recent", modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                    recents.forEach { row(it, null) }
                }
                Overline("All activities", modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
            } else if (allowCustom && WorkoutSport.all.none { it.name.equals(typed, ignoreCase = true) }) {
                row(typed, "Use as typed")
            }
            WorkoutSport.all.filter { it.name.contains(typed, ignoreCase = true) }.forEach {
                row(it.name, if (it.isDistanceSport) "GPS" else null)
            }
        }
    }
}

// ponytail: one global flag, because the menu lives in Today's content while the tab bar and the status
// bar strip belong to AppRoot's Scaffold. Hoist the menu into AppRoot if a second screen ever gets one.
internal var activityMenuOpen by mutableStateOf(false)

/**
 * One piece of the + menu's scrim. Today's content, the tab bar and the status bar strip are separate
 * layers, so each draws its own piece. It only takes touches while the menu is open: a disabled clickable
 * would still block what is underneath.
 */
@Composable
internal fun ActivityMenuScrim(modifier: Modifier = Modifier) {
    val t by animateFloatAsState(if (activityMenuOpen) 1f else 0f, label = "activityMenuScrim")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .graphicsLayer { alpha = t }
            .background(Color.Black.copy(alpha = 0.86f))
            .then(
                if (activityMenuOpen) {
                    Modifier.clickable(interactionSource = interaction, indication = null) { activityMenuOpen = false }
                } else {
                    Modifier
                },
            ),
    )
}

/**
 * The floating + on Today, filling its parent so the scrim can dim the screen. While a workout is recording
 * the button is the way back into it instead of a menu.
 */
@Composable
fun ActivityFab(vm: AppViewModel) {
    val recording = vm.activeWorkout.collectAsStateWithLifecycle().value != null
    val workouts by vm.workouts.collectAsStateWithLifecycle()
    val recents = remember(workouts) { recentSports(workouts) }
    var open by ::activityMenuOpen
    DisposableEffect(Unit) { onDispose { activityMenuOpen = false } }
    // The Start Activity flow, when it is up: true opens the Strength Trainer's workout library instead of
    // the pre-session screen.
    var strengthTrainer by remember { mutableStateOf<Boolean?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    val t by animateFloatAsState(if (open) 1f else 0f, label = "activityFab")
    val fabInteraction = remember { MutableInteractionSource() }
    BackHandler(enabled = open) { open = false }
    // The recent sports come from the workouts list, which nothing loads until the Workouts screen opens.
    LaunchedEffect(open) { if (open && workouts.isEmpty()) vm.loadWorkouts() }

    Box(Modifier.fillMaxSize()) {
        // Scrim and actions stay composed and fade (iOS: inserting them on open swallowed the first tap).
        ActivityMenuScrim(Modifier.fillMaxSize())
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                modifier = Modifier.graphicsLayer { alpha = t; translationY = (1f - t) * 20.dp.toPx() },
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FabAction("ADD ACTIVITY", Icons.Filled.EditNote, open) { open = false; showAdd = true }
                FabAction("STRENGTH TRAINER", Icons.Filled.FitnessCenter, open) { open = false; strengthTrainer = true }
                FabAction("START ACTIVITY", Icons.AutoMirrored.Filled.DirectionsRun, open) { open = false; strengthTrainer = false }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .liquidPress(fabInteraction)
                    .size(56.dp)
                    .shadow(8.dp, CircleShape)
                    .background(Palette.accent, CircleShape)
                    .clip(CircleShape)
                    .clickable(interactionSource = fabInteraction, indication = null, role = Role.Button) {
                        if (recording) { open = false; strengthTrainer = false } else open = !open
                    }
                    .semantics {
                        contentDescription = when {
                            recording -> "Open the workout in progress"
                            open -> "Close"
                            else -> "Start or add an activity"
                        }
                    },
            ) {
                Icon(
                    if (recording) Icons.Filled.MonitorHeart else Icons.Filled.Add,
                    contentDescription = null,
                    tint = Palette.goldDeepText,
                    modifier = Modifier.size(26.dp).graphicsLayer { rotationZ = t * 45f },
                )
            }
        }
    }

    // One full-screen Dialog for the whole flow: pre-session (or the workout library), countdown, then the
    // live workout. It closes with back; there is no close button.
    strengthTrainer?.let { trainer ->
        Dialog(
            onDismissRequest = { strengthTrainer = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            StartActivityScreen(vm = vm, strengthTrainer = trainer, recents = recents, onClose = { strengthTrainer = null })
        }
    }
    if (showAdd) {
        ManualWorkoutDialog(
            editing = null,
            recents = recents,
            onDismiss = { showAdd = false },
            onSave = { row, replacing -> vm.saveManualWorkout(row, replacing); showAdd = false },
        )
    }
}

@Composable
private fun FabAction(title: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .liquidPress(interaction)
            .then(
                if (enabled) {
                    Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                } else {
                    Modifier.clearAndSetSemantics {}
                },
            )
            .padding(end = 8.dp),
    ) {
        Text(title, style = NoopType.overline, color = Palette.textPrimary)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .background(Palette.surfaceRaised, CircleShape)
                .border(1.dp, Palette.hairline, CircleShape),
        ) {
            Icon(icon, contentDescription = null, tint = Palette.textPrimary, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * The Start Activity flow: the pre-session screen (or, with [strengthTrainer], the Strength Trainer's
 * workout library), the countdown, then the live workout once it starts. [recents] heads the activity list.
 */
@Composable
fun StartActivityScreen(vm: AppViewModel, strengthTrainer: Boolean, recents: List<String>, onClose: () -> Unit) {
    // Live HR before the start needs the realtime stream armed (ref-counted in the ViewModel). Held for
    // the whole screen so it doesn't drop for a beat when the pre-session hands over to the live workout.
    DisposableEffect(Unit) {
        vm.requestRealtimeHr()
        onDispose { vm.releaseRealtimeHr() }
    }
    val activeWorkout by vm.activeWorkout.collectAsStateWithLifecycle()
    if (activeWorkout != null) {
        LiveWorkoutScreen(vm = vm, onClose = onClose)
        return
    }

    val context = LocalContext.current
    val prefs = remember { NoopPrefs.of(context) }
    val profile = remember { ProfileStore.from(context.applicationContext) }
    var sport by remember { mutableStateOf(prefs.getString(LAST_SPORT_KEY, null)?.let(::sportNamed) ?: WorkoutSport.default) }
    // The Strength Trainer workout about to start (empty for every other activity).
    var plan by remember { mutableStateOf(listOf<StrengthSet>()) }
    val bpm by vm.bpm.collectAsStateWithLifecycle()
    var showActivities by remember { mutableStateOf(false) }
    // 3, 2, 1 while counting down; null otherwise.
    var countdown by remember { mutableStateOf<Int?>(null) }
    var gpsGranted by remember { mutableStateOf(false) }

    fun begin() {
        countdown = null
        if (!strengthTrainer) prefs.edit().putString(LAST_SPORT_KEY, sport.name).apply()
        vm.startWorkout(sport, gpsEnabled = gpsGranted, plan = plan) // the screen swaps to the live workout
    }
    LaunchedEffect(countdown) {
        val n = countdown ?: return@LaunchedEffect
        delay(1000)
        if (n > 1) countdown = n - 1 else begin()
    }
    // Back during the countdown calls it off and stays here.
    BackHandler(enabled = countdown != null) { countdown = null }
    // GPS follows the activity. Location is asked for before the countdown; denied means no route (#101).
    val startWithGps = rememberRequestLocation { granted -> gpsGranted = granted; countdown = 3 }

    Box(Modifier.fillMaxSize().background(SkinSheet)) {
        if (strengthTrainer) {
            StrengthLibrary { sets ->
                plan = sets
                sport = sportNamed("Strength")
                gpsGranted = false
                countdown = 3
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = Metrics.screenPadding)
                    .padding(top = 24.dp, bottom = 16.dp),
            ) {
                Overline("Start activity")
                HeartDial(bpm = bpm, hrMax = profile.hrMax, maxSide = 260.dp, modifier = Modifier.weight(1f).fillMaxWidth())
                Text(
                    "Waiting for heart rate. You can still start.",
                    style = NoopType.footnote, color = Palette.textTertiary,
                    modifier = Modifier.alpha(if (bpm == null) 1f else 0f).then(
                        if (bpm == null) Modifier else Modifier.clearAndSetSemantics {},
                    ),
                )
                SkinRow(
                    label = "Activity", value = sport.name, chevron = true,
                    modifier = Modifier.clickable(onClickLabel = "Choose a different activity", role = Role.Button) {
                        showActivities = true
                    },
                )
                // GPS follows the activity: on for route sports, off otherwise.
                SkinRow(
                    label = "GPS", value = if (sport.isDistanceSport) "On for this activity" else "Off",
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .clip(CircleShape)
                        .background(Palette.accent)
                        .clickable(onClickLabel = "Start ${sport.name}", role = Role.Button) {
                            if (sport.isDistanceSport) startWithGps() else { gpsGranted = false; countdown = 3 }
                        },
                ) {
                    Text("START", style = NoopType.title2.copy(letterSpacing = 2.sp), color = Palette.goldDeepText)
                }
            }
        }

        // The 3-2-1. Tap anywhere to skip it and start now.
        countdown?.let { n ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                modifier = Modifier
                    .fillMaxSize()
                    .background(SkinSheet)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { begin() }
                    .clearAndSetSemantics { contentDescription = "Starting in $n. Tap to start now." },
            ) {
                Text("$n", style = NoopType.number(160f), color = Palette.textPrimary)
                Text("Tap to skip", style = NoopType.footnote, color = Palette.textTertiary)
            }
        }
    }

    if (showActivities) {
        ActivityPicker(
            selected = sport.name, recents = recents, onDismiss = { showActivities = false },
        ) { sport = sportNamed(it) }
    }
}

/**
 * A thin scroll indicator drawn on the right edge of a vertically-scrolling container, so a capped
 * list — like the named-sport picker (~25 sports, WorkoutSport.all) — visibly reads as scrollable
 * rather than complete. Only paints when there is overflow.
 */
private fun Modifier.simpleVerticalScrollbar(state: ScrollState, width: Dp = 3.dp): Modifier =
    drawWithContent {
        drawContent()
        if (state.maxValue > 0) {
            val viewport = size.height
            val contentH = viewport + state.maxValue
            val thumbH = (viewport / contentH) * viewport
            val thumbY = (state.value.toFloat() / state.maxValue) * (viewport - thumbH)
            val w = width.toPx()
            drawRoundRect(
                color = Palette.textTertiary.copy(alpha = 0.5f),
                topLeft = Offset(size.width - w, thumbY),
                size = Size(w, thumbH),
                cornerRadius = CornerRadius(w / 2, w / 2),
            )
        }
    }
