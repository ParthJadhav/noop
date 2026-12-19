package com.noop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.ceil

// MARK: - Strength Trainer
//
// Shape taken from WHOOP's Strength Trainer (Android 5.483.0 strings, read statically): a library of saved
// workouts; a live screen that walks the workout one set at a time (Set 2 of 3, weight and reps, Log Set, a
// rest dial, Up next); and a Log tab with the whole workout as a set table. WHOOP counts reps from the
// strap's motion; NOOP doesn't, so every set is logged by hand (WHOOP's own manual path). The structure is
// borrowed; colours, type and icons are NOOP's own. Mirrors the iOS StrengthRunnerView / StrengthLogView /
// StrengthLibraryView in LiveWorkoutView.swift.

private const val REST_SECONDS_KEY = "strength.restSeconds"

/** The unit the user lifts in, and the slider bounds that go with it. */
private class LiftUnit(val label: String) {   // "kg" or "lb"
    val step: Double get() = if (label == "lb") 5.0 else 2.5
    val range: ClosedFloatingPointRange<Double> get() = 0.0..(if (label == "lb") 500.0 else 250.0)

    /** An empty barbell: where a never-lifted exercise starts. */
    val starter: Double get() = if (label == "lb") 45.0 else 20.0
}

@Composable
private fun rememberLiftUnit(): LiftUnit {
    val context = LocalContext.current
    return remember { LiftUnit(UnitFormatter.massUnit(UnitPrefs.system(context))) }
}

private fun clock(seconds: Int): String = String.format("%d:%02d", seconds / 60, seconds % 60)

/** A slider with its name on the left and its value on the right. */
@Composable
private fun SliderLine(title: String, value: String, slider: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
            Overline(title)
            Spacer(Modifier.weight(1f))
            Text(value, style = NoopType.number(22f), color = Palette.textPrimary)
        }
        slider()
    }
}

/** Weight and reps for one set, each on the mark slider. */
@Composable
private fun SetSliders(set: StrengthSet, unit: LiftUnit, onChange: (StrengthSet) -> Unit) {
    val weight = StrengthSet.weightText(set.weight)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SliderLine("Weight (${unit.label})", weight) {
            SkinSlider(
                value = set.weight, onValueChange = { onChange(set.copy(weight = it)) },
                range = unit.range, step = unit.step, label = "Weight", valueText = "$weight ${unit.label}",
            )
        }
        SliderLine("Reps", "${set.reps}") {
            SkinSlider(value = set.reps, onValueChange = { onChange(set.copy(reps = it)) }, range = 1..30, label = "Reps")
        }
    }
}

/** The set table's column headings. */
@Composable
private fun SetHeader(modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        for ((title, cell) in listOf("SET" to Modifier.width(44.dp), "REPS" to Modifier.weight(1f), "WEIGHT" to Modifier.weight(1f))) {
            Text(title, style = NoopType.overline, color = Palette.textTertiary, modifier = cell)
        }
    }
}

/** One row of the set table. */
@Composable
private fun SetRow(number: Int, set: StrengthSet, unit: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        Text("$number", style = NoopType.bodyNumber, color = color, modifier = Modifier.width(44.dp))
        Text("${set.reps}", style = NoopType.bodyNumber, color = color, modifier = Modifier.weight(1f))
        Text(
            if (set.weight > 0) "${StrengthSet.weightText(set.weight)} $unit" else "Bodyweight",
            style = NoopType.bodyNumber, color = color, modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TextLink(title: String, color: Color = Palette.textSecondary, onClick: () -> Unit) {
    Text(
        title, style = NoopType.footnote, color = color,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
    )
}

// MARK: Live Workout tab

/**
 * The Live Workout tab of a strength workout: the set to do now, then the rest before the next one.
 * [restEndsMs] is owned by the live screen so the rest keeps counting while the Log tab is showing.
 */
@Composable
internal fun StrengthRunner(
    vm: AppViewModel,
    workout: AppViewModel.ActiveWorkout,
    restEndsMs: Long?,
    onRest: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val unit = rememberLiftUnit()
    val prefs = remember { NoopPrefs.of(context) }
    var restSeconds by remember { mutableStateOf(prefs.getInt(REST_SECONDS_KEY, 90)) }
    var showPicker by remember { mutableStateOf(false) }

    val sets = workout.sets
    val plan = workout.plan
    // The planned set to do now; null once the plan is used up (or the workout started empty).
    val current = plan.getOrNull(sets.size)
    // What new sets are added to: the plan, or the log itself when it has run past the plan.
    val base = if (plan.size >= sets.size) plan else sets
    // The set on screen: the planned one, as adjusted before it is logged. A new planned set loads its own
    // numbers. An identical one keeps what was just adjusted, so a weight changed on set 1 carries into 2 and 3.
    var draft by remember(current) { mutableStateOf(current ?: StrengthSet("", 8, 0.0)) }

    val upNext: @Composable (StrengthSet) -> Unit = { next ->
        Text(
            "Up next: ${next.exercise} · ${next.label(unit.label)}",
            style = NoopType.footnote, color = Palette.textTertiary,
        )
    }

    // The card is as tall as its content; this column only scrolls on a screen too short to hold it.
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        NoopCard(tint = Palette.effortColor) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                if (restEndsMs != null) {
                    // Rest: a dial counting down, and the rest length on a slider.
                    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(250) } }
                    val left = ((restEndsMs - nowMs) / 1000.0).coerceAtLeast(0.0)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Overline("Rest", color = Palette.metricCyan)
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(150.dp)) {
                            SkinDial(
                                fraction = (left / restSeconds.coerceAtLeast(1)).coerceAtMost(1.0).toFloat(),
                                tint = Palette.metricCyan, modifier = Modifier.fillMaxSize(),
                            )
                            Text(clock(ceil(left).toInt()), style = NoopType.number(34f), color = Palette.textPrimary)
                        }
                        if (current != null) upNext(current)
                    }
                    SliderLine("Rest time", clock(restSeconds)) {
                        // Changing the rest length moves this rest too, and is remembered for the next one.
                        SkinSlider(
                            value = restSeconds,
                            onValueChange = { new ->
                                onRest(restEndsMs + (new - restSeconds) * 1000L)
                                restSeconds = new
                                prefs.edit().putInt(REST_SECONDS_KEY, new).apply()
                            },
                            range = 15..300, step = 15, tint = Palette.metricCyan,
                            label = "Rest time", valueText = "$restSeconds seconds",
                        )
                    }
                    NoopButton("Skip Rest", kind = NoopButtonKind.Tertiary, fullWidth = true) { onRest(null) }
                } else if (current != null) {
                    // The set to do.
                    StrengthSet.runs(plan).firstOrNull { sets.size in it }?.let { run ->
                        Overline("Set ${sets.size - run.first + 1} of ${run.count()}", color = Palette.effortColor)
                    }
                    Text(draft.exercise, style = NoopType.title2, color = Palette.textPrimary)
                    sets.lastOrNull { it.exercise == draft.exercise }?.let { last ->
                        Text("Last logged: ${last.label(unit.label)}", style = NoopType.footnote, color = Palette.textTertiary)
                    }
                    SetSliders(draft, unit) { draft = it }
                    NoopButton("Log Set", leadingIcon = Icons.Filled.Check, fullWidth = true) {
                        val more = sets.size + 1 < plan.size
                        vm.logSet(draft)
                        // Rest only when there is a set to rest for.
                        if (more) onRest(System.currentTimeMillis() + restSeconds * 1000L)
                    }
                    plan.getOrNull(sets.size + 1)?.let { upNext(it) }
                } else {
                    // Nothing planned (started empty), or the plan is done.
                    Text(
                        if (sets.isEmpty()) "Add your first exercise" else "All sets done",
                        style = NoopType.title2, color = Palette.textPrimary,
                    )
                    Text(
                        if (sets.isEmpty()) "Pick what you're lifting. Each exercise starts with three sets."
                        else "Add a set or an exercise, or finish the workout.",
                        style = NoopType.subhead, color = Palette.textSecondary,
                    )
                    NoopButton("Add exercise", fullWidth = true) { showPicker = true }
                    sets.lastOrNull()?.let { last ->
                        NoopButton("One more set of ${last.exercise}", kind = NoopButtonKind.Secondary, fullWidth = true) {
                            vm.setPlan(base + last)
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        ExercisePickerSheet(onDismiss = { showPicker = false }) { names ->
            vm.setPlan(base + StrengthSet.starter(names, history = base, weight = unit.starter))
        }
    }
}

// MARK: Log tab

/** The Log tab: the whole workout as a set table. Logged sets are ticked, the next one is lit, the rest wait. */
@Composable
internal fun StrengthLog(vm: AppViewModel, workout: AppViewModel.ActiveWorkout, modifier: Modifier = Modifier) {
    val unit = rememberLiftUnit()
    var showPicker by remember { mutableStateOf(false) }
    val done = workout.sets.size
    // Logged sets, then the planned ones still to do.
    val rows = workout.sets + workout.plan.drop(done)

    Column(
        verticalArrangement = Arrangement.spacedBy(Metrics.gap),
        modifier = modifier.verticalScroll(rememberScrollState()),
    ) {
        if (rows.isEmpty()) {
            Text(
                "Workout log is empty.", style = NoopType.subhead, color = Palette.textTertiary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        }
        for (run in StrengthSet.runs(rows)) {
            NoopCard(padding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(rows[run.first].exercise, style = NoopType.headline, color = Palette.textPrimary)
                    SetHeader(Modifier.fillMaxWidth().padding(end = 28.dp))
                    for (i in run) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SetRow(
                                i - run.first + 1, rows[i], unit.label,
                                color = when {
                                    i < done -> Palette.textPrimary
                                    i == done -> Palette.accent
                                    else -> Palette.textTertiary
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (i < done) {
                                Icon(
                                    Icons.Filled.Check, contentDescription = "Logged",
                                    tint = Palette.statusPositive, modifier = Modifier.size(28.dp).padding(6.dp),
                                )
                            } else {
                                Icon(
                                    Icons.Filled.DeleteOutline, contentDescription = "Remove set",
                                    tint = Palette.textTertiary,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clickable(role = Role.Button) { vm.setPlan(rows.filterIndexed { j, _ -> j != i }) }
                                        .padding(6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            NoopButton("Add exercise", kind = NoopButtonKind.Secondary, fullWidth = true, modifier = Modifier.weight(1f)) {
                showPicker = true
            }
            if (done > 0) {
                NoopButton("Undo last set", kind = NoopButtonKind.Tertiary, fullWidth = true, modifier = Modifier.weight(1f)) {
                    vm.undoLastSet()
                }
            }
        }
    }

    if (showPicker) {
        ExercisePickerSheet(onDismiss = { showPicker = false }) { names ->
            vm.setPlan(rows + StrengthSet.starter(names, history = rows, weight = unit.starter))
        }
    }
}

// MARK: Exercise picker

private val commonExercises = listOf(
    "Back Squat", "Front Squat", "Deadlift", "Romanian Deadlift", "Bench Press", "Incline Bench Press",
    "Overhead Press", "Barbell Row", "Dumbbell Row", "Pull-Up", "Chin-Up", "Lat Pulldown", "Push-Up",
    "Dip", "Bicep Curl", "Tricep Extension", "Lateral Raise", "Face Pull", "Leg Press", "Lunge",
    "Leg Curl", "Leg Extension", "Hip Thrust", "Calf Raise", "Plank", "Kettlebell Swing",
)

/**
 * Pick the exercises to add, several at once. The list is a suggestion set, not a whitelist: a name that
 * isn't on it can be added as typed.
 */
@Composable
private fun ExercisePickerSheet(onDismiss: () -> Unit, onAdd: (List<String>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(listOf<String>()) }
    val typed = query.trim()
    val matches = if (typed.isEmpty()) commonExercises else commonExercises.filter { it.contains(typed, ignoreCase = true) }
    // Picked names that aren't on the list stay visible, so they can be unpicked.
    val custom = buildList {
        val names = picked.filter { it !in commonExercises }
        if (typed.isNotEmpty() && (commonExercises + names).none { it.equals(typed, ignoreCase = true) }) add(typed)
        addAll(names)
    }

    NoopSheet(onDismiss = onDismiss, fullHeight = true) {
        Text("Add Exercises", style = NoopType.title2, color = Palette.textPrimary)
        Spacer(Modifier.size(16.dp))
        SkinField(query, { query = it }, placeholder = "Search for an exercise…")
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp).verticalScroll(rememberScrollState())) {
            for ((name, caption) in custom.map { it to "Custom" } + matches.map { it to null }) {
                val on = name in picked
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = on, role = Role.Checkbox) { picked = if (on) picked - name else picked + name }
                        .padding(vertical = 12.dp),
                ) {
                    Text(name, style = NoopType.body, color = Palette.textPrimary)
                    if (caption != null) Text(caption, style = NoopType.footnote, color = Palette.textTertiary)
                    Spacer(Modifier.weight(1f))
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(Metrics.iconSmall))
                }
            }
        }
        NoopButton(
            if (picked.isEmpty()) "Add" else "Add (${picked.size})",
            fullWidth = true, enabled = picked.isNotEmpty(),
        ) {
            onAdd(picked)
            onDismiss()
        }
    }
}

// MARK: Workout library

/**
 * Strength Trainer's first screen: the saved workouts, to start or edit, and a way to build one.
 * [onStart] gets the sets of the workout to start (empty: start with nothing planned).
 */
@Composable
internal fun StrengthLibrary(onStart: (List<StrengthSet>) -> Unit) {
    val context = LocalContext.current
    val unit = rememberLiftUnit()
    val prefs = remember { NoopPrefs.of(context) }
    var routines by remember { mutableStateOf(StrengthRoutine.decode(prefs.getString(StrengthRoutine.PREFS_KEY, null))) }
    var editing by remember { mutableStateOf<StrengthRoutine?>(null) }

    /** Save an edited workout in place; null, or one left with no sets, removes it. */
    fun keep(routine: StrengthRoutine?, id: String) {
        val all = routines.toMutableList()
        val at = all.indexOfFirst { it.id == id }
        if (routine != null && routine.sets.isNotEmpty()) {
            val named = if (routine.name.isBlank()) routine.copy(name = "Workout ${if (at >= 0) at + 1 else all.size + 1}") else routine
            if (at >= 0) all[at] = named else all.add(named)
        } else if (at >= 0) {
            all.removeAt(at)
        }
        routines = all
        prefs.edit().putString(StrengthRoutine.PREFS_KEY, StrengthRoutine.encode(all)).apply()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = Metrics.screenPadding)
            .padding(top = 24.dp, bottom = 16.dp),
    ) {
        val routine = editing
        if (routine != null) {
            RoutineEditor(
                initial = routine, unit = unit,
                isNew = routines.none { it.id == routine.id },
                onClose = { keep(it, routine.id); editing = null },
                onStart = { keep(it, routine.id); onStart(it.sets) },
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Overline("Strength Trainer")
                    Text("Workouts", style = NoopType.title1, color = Palette.textPrimary)
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                ) {
                    if (routines.isEmpty()) {
                        Text(
                            "No saved workouts yet. Build one, or start empty and add exercises as you go.",
                            style = NoopType.subhead, color = Palette.textSecondary,
                        )
                    }
                    for (saved in routines) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .frostedCardSurface(cornerRadius = 14.dp)
                                .clickable(role = Role.Button) { editing = saved }
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                                Text(saved.name, style = NoopType.headline, color = Palette.textPrimary)
                                Text(
                                    "${StrengthSet.runs(saved.sets).size} exercises · ${saved.sets.size} sets",
                                    style = NoopType.footnote, color = Palette.textTertiary,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                                tint = Palette.textTertiary, modifier = Modifier.size(Metrics.iconSmall),
                            )
                        }
                    }
                }
                NoopButton("Build a workout", fullWidth = true) { editing = StrengthRoutine(name = "", sets = emptyList()) }
                NoopButton("Start empty", kind = NoopButtonKind.Tertiary, fullWidth = true) { onStart(emptyList()) }
            }
        }
    }
}

/** One saved workout: name it, lay out its exercises and sets, start it. Going back saves it. */
@Composable
private fun RoutineEditor(
    initial: StrengthRoutine,
    unit: LiftUnit,
    isNew: Boolean,
    /** Leave: the workout to keep, or null to delete it. */
    onClose: (StrengthRoutine?) -> Unit,
    onStart: (StrengthRoutine) -> Unit,
) {
    var routine by remember { mutableStateOf(initial) }
    // The set whose sliders are open.
    var open by remember { mutableStateOf<Int?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val sets = routine.sets
    BackHandler { onClose(routine) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(min = 32.dp).clickable(role = Role.Button) { onClose(routine) },
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null,
                    tint = Palette.textSecondary, modifier = Modifier.size(Metrics.iconSmall),
                )
                Text("Workouts", style = NoopType.subhead, color = Palette.textSecondary)
            }
            Spacer(Modifier.weight(1f))
            if (!isNew) {
                Text(
                    "Delete", style = NoopType.subhead, color = Palette.statusCritical,
                    modifier = Modifier.clickable(role = Role.Button) { confirmDelete = true }.padding(vertical = 6.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Overline("Name your workout")
            SkinField(routine.name, { routine = routine.copy(name = it) }, placeholder = "e.g. Morning Routine")
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(Metrics.gap),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
            // One exercise per block: its set table, with the tapped set's sliders opening beneath it.
            for (run in StrengthSet.runs(sets)) {
                NoopCard(padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                sets[run.first].exercise, style = NoopType.headline, color = Palette.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            TextLink("Remove") { open = null; routine = routine.copy(sets = sets.filterIndexed { j, _ -> j !in run }) }
                        }
                        SetHeader(Modifier.fillMaxWidth())
                        for (i in run) {
                            SetRow(
                                i - run.first + 1, sets[i], unit.label,
                                color = if (open == i) Palette.accent else Palette.textPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClickLabel = "Edit this set", role = Role.Button) { open = if (open == i) null else i }
                                    .padding(vertical = 8.dp),
                            )
                            if (open == i) {
                                SetSliders(sets[i], unit) { new ->
                                    routine = routine.copy(sets = sets.mapIndexed { j, old -> if (j == i) new else old })
                                }
                                if (run.count() > 1) {
                                    TextLink("Remove set") { open = null; routine = routine.copy(sets = sets.filterIndexed { j, _ -> j != i }) }
                                }
                            }
                        }
                        TextLink("Add set") {
                            routine = routine.copy(sets = sets.take(run.last + 1) + sets[run.last] + sets.drop(run.last + 1))
                        }
                    }
                }
            }
            NoopButton("Add exercise", kind = NoopButtonKind.Secondary, fullWidth = true) { showPicker = true }
        }
        NoopButton("Start Workout", fullWidth = true, enabled = sets.isNotEmpty()) { onStart(routine) }
    }

    if (showPicker) {
        ExercisePickerSheet(onDismiss = { showPicker = false }) { names ->
            routine = routine.copy(sets = sets + StrengthSet.starter(names, history = sets, weight = unit.starter))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this workout?") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onClose(null) }) { Text("Delete", color = Palette.statusCritical) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
