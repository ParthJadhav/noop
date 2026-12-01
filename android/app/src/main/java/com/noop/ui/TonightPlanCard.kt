package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.Role
import com.noop.ble.PuffinExperiment
import com.noop.data.DailyMetric
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Advisory bedtime plan based on the existing wake target and the best available sleep-need value.
 * Previewing or changing the goal never edits an alarm time. The existing strap alarm toggle is exposed
 * here; the full alarm screen remains the owner of wake times, phone fallback and weekly scheduling.
 */
@Composable
internal fun TonightPlanCard(vm: AppViewModel, onManageWake: () -> Unit) {
    val days by vm.recentDays.collectAsStateWithLifecycle()
    val wakeMinutes by vm.phoneAlarmTargetMinutes.collectAsStateWithLifecycle()
    val phoneAlarmEnabled by vm.phoneAlarmEnabled.collectAsStateWithLifecycle()
    val strapAlarmEnabled by vm.smartAlarmEnabled.collectAsStateWithLifecycle()
    val strapAlarmMinutes by vm.smartAlarmMinutes.collectAsStateWithLifecycle()
    val liveState by vm.live.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val experimentalOn = remember(context) { PuffinExperiment.from(context).isEnabled }
    var importedNeedMinutes by remember { mutableStateOf<Double?>(null) }
    var improveSleep by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(days, vm.activeStrapId) {
        importedNeedMinutes = runCatching {
            vm.repo.resolvedSeries(
                "sleep_need_min", "my-whoop", "0000-00-00", "9999-99-99", vm.activeStrapId,
            ).values.lastOrNull()?.second
        }.getOrNull()?.takeIf { it > 0.0 }
    }

    val fallbackNeed = remember(days) { fallbackSleepNeedMinutes(days) }
    val needMinutes = importedNeedMinutes ?: fallbackNeed
    val planMinutes = needMinutes?.let { it + if (improveSleep) 60.0 else 0.0 }
    val bedtime = planMinutes?.let { Math.floorMod(wakeMinutes - it.roundToInt(), 24 * 60) }

    NoopCard(tint = Palette.restColor) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionHeader(tr("Tonight's plan"), overline = tr("Sleep"), trailing = tr("Suggested"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TonightGoalChip(
                    title = tr("Reach my need"), selected = !improveSleep,
                    modifier = Modifier.weight(1f), onClick = { improveSleep = false },
                )
                TonightGoalChip(
                    title = tr("Improve sleep +60 min"), selected = improveSleep,
                    modifier = Modifier.weight(1f), onClick = { improveSleep = true },
                )
            }
            if (bedtime != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TonightTime(label = tr("Suggested bedtime"), time = formatClock(bedtime))
                    Spacer(Modifier.width(8.dp))
                    TonightTime(label = tr("Wake target"), time = formatClock(wakeMinutes), alignEnd = true)
                }
                Text(
                    text = when {
                        importedNeedMinutes != null && improveSleep -> tr("Based on your recorded sleep need, with 60 min more time in bed. This is a suggestion, not a guarantee.")
                        importedNeedMinutes != null -> tr("Based on your recorded sleep need. This is a suggestion, not a guarantee.")
                        fallbackNeed != null && improveSleep -> tr("Estimated from your recent sleep, with 60 min more time in bed. This is a suggestion, not a guarantee.")
                        fallbackNeed != null -> tr("Estimated from your recent sleep. This is a suggestion, not a guarantee.")
                        else -> tr("Sleep need unavailable. Add sleep history to see a bedtime suggestion.")
                    },
                    style = NoopType.footnote,
                    color = Palette.textTertiary,
                )
            } else {
                Text(
                    tr("Sleep need unavailable. Add sleep history to see a bedtime suggestion."),
                    style = NoopType.footnote,
                    color = Palette.textTertiary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("Strap wake-alarm"), style = NoopType.body, color = Palette.textPrimary)
                    Text(
                        if (strapAlarmEnabled) "${tr("Wake at")} ${formatClock(strapAlarmMinutes)}"
                        else tr("Strap wake-alarm is off"),
                        style = NoopType.caption,
                        color = Palette.textTertiary,
                    )
                }
                Switch(
                    checked = strapAlarmEnabled,
                    onCheckedChange = vm::setSmartAlarmEnabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
            if (strapAlarmEnabled) {
                val status = when {
                    liveState.whoop5Detected && !experimentalOn -> tr("Experimental mode is required for this strap alarm. It is saved but not armed on 5/MG.")
                    !liveState.bonded -> tr("Saved in NOOP. Connect the strap to send the alarm command; NOOP cannot confirm it is armed.")
                    else -> tr("Alarm command sent to the strap. NOOP cannot confirm that it is armed.")
                }
                Text(status, style = NoopType.footnote, color = Palette.textTertiary)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onManageWake)
                    .background(Palette.surfaceRaised)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("Set wake time and alarm"), style = NoopType.body, color = Palette.textPrimary)
                    Text(
                        if (phoneAlarmEnabled) tr("Phone alarm enabled") else tr("Phone alarm is off"),
                        style = NoopType.caption,
                        color = Palette.textTertiary,
                    )
                }
                Text("›", style = NoopType.number(24f, FontWeight.Medium), color = Palette.accent)
            }
        }
    }
}

@Composable
private fun TonightGoalChip(title: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text = title,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Palette.accent.copy(alpha = 0.18f) else Palette.surfaceRaised)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        style = NoopType.caption,
        color = if (selected) Palette.accent else Palette.textSecondary,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = TextAlign.Center,
        maxLines = 2,
    )
}

@Composable
private fun TonightTime(label: String, time: String, alignEnd: Boolean = false) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(label.uppercase(Locale.getDefault()), style = NoopType.overline, color = Palette.textTertiary, maxLines = 1)
        Text(time, style = NoopType.number(30f, FontWeight.Bold), color = Palette.textPrimary, maxLines = 1)
    }
}

internal fun fallbackSleepNeedMinutes(days: List<DailyMetric>): Double? {
    val values = days.asReversed().asSequence()
        .mapNotNull { it.totalSleepMin?.takeIf { minutes -> minutes > 0.0 } }
        .take(7)
        .toList()
    return values.takeIf { it.isNotEmpty() }?.average()?.coerceAtLeast(450.0)
}

private fun formatClock(minutes: Int): String {
    val value = Math.floorMod(minutes, 24 * 60)
    return String.format(Locale.getDefault(), "%02d:%02d", value / 60, value % 60)
}
