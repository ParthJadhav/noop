package com.noop.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.noop.R
import com.noop.ui.MainActivity
import androidx.glance.color.ColorProvider as DayNight
import androidx.compose.ui.graphics.Color
import java.text.DateFormat
import java.util.Date

/**
 * Home-screen widget: today's three top scores (Rest · Charge · Effort, Charge centred), with live HR
 * and strap battery at a glance (#516). Renders purely from the [WidgetSnapshotStore] SharedPreferences
 * snapshot — no BLE, no DB — so it costs nothing and survives process death. Tapping anywhere opens the
 * app. Each score is honest-null ("—") until NOOP has scored it; it never fabricates a number.
 *
 * Colours come from [com.noop.ui.Palette]. Glance composes outside our theme and draws no gradients, so the
 * widget stands on the sheet's flat mid-tone.
 */
class NoopGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // A corrupt pref must degrade to the empty-state widget, not throw mid-provide.
        val snap = runCatching { WidgetSnapshotStore.load(context) }.getOrDefault(WidgetSnapshot())
        provideContent { WidgetContent(snap) }
    }

    /** Defence-in-depth, NOT a crash fix: Glance 1.1.0's default already contains composition errors
     *  (it renders its built-in error layout; verified in bytecode while investigating #82 — which we
     *  could not reproduce). This override only swaps that generic layout for our own friendlier one.
     *  The widget heals on the next successful push. */
    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable,
    ) {
        runCatching {
            val rv = android.widget.RemoteViews(context.packageName, R.layout.noop_widget_error)
            android.appwidget.AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, rv)
        }
    }
}

// Palette's light and dark values, as day/night pairs: the widget draws outside the app, so it follows the
// launcher's mode rather than the app's.
private val textPrimary = DayNight(day = Color(0xFF1D1B18), night = Color(0xFFF4F2EE))
private val textSecondary = DayNight(day = Color(0xFF57524B), night = Color(0xFFC9C4BC))
private val sheet = DayNight(day = Color(0xFFF4F2EE), night = Color(0xFF141312))
private val warm = DayNight(day = Color(0xFFC95E26), night = Color(0xFFF6B48A))

/** Charge and Rest read in ink, and warm under the app-wide 34 cut (RecoveryScorer.band). */
private fun bandColor(score: Int): ColorProvider = if (score >= 34) textPrimary else warm

@Composable
private fun WidgetContent(snap: WidgetSnapshot) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(sheet)
            .cornerRadius(16.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The three top scores in one row, Charge centred + enlarged (the app's hero order Rest · Charge ·
        // Effort). Each cell is honest-null until that score exists — never a fabricated number. (#516)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.Bottom,
        ) {
            ScoreCell(
                label = "REST",
                pct = snap.restPct,
                color = snap.restPct?.let { bandColor(it) } ?: textSecondary,
                valueSize = 22.sp,
                modifier = GlanceModifier.defaultWeight(),
            )
            ScoreCell(
                label = "CHARGE",
                pct = snap.recoveryPct,
                color = snap.recoveryPct?.let { bandColor(it) } ?: textSecondary,
                valueSize = 30.sp,
                modifier = GlanceModifier.defaultWeight(),
            )
            ScoreCell(
                label = "EFFORT",
                pct = snap.effortPct,
                color = if (snap.effortPct != null) textPrimary else textSecondary,
                valueSize = 22.sp,
                modifier = GlanceModifier.defaultWeight(),
            )
        }
        Spacer(modifier = GlanceModifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = snap.heartRate?.let { "♥ $it" } ?: "♥ - ",
                style = TextStyle(color = textPrimary, fontSize = 13.sp),
            )
            Spacer(modifier = GlanceModifier.width(10.dp))
            Text(
                text = snap.batteryPct?.let { "⚡ $it%" } ?: "⚡ - ",
                style = TextStyle(color = textPrimary, fontSize = 13.sp),
            )
        }
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = when {
                snap.connected -> "Connected"
                snap.updatedAtMs > 0L ->
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(snap.updatedAtMs))
                else -> "Open NOOP to connect"
            },
            style = TextStyle(color = textSecondary, fontSize = 11.sp),
        )
    }
}

/** One score column in the 2x2 widget: a small overline label over a big band-coloured "N%" (or a calm
 *  "—" in the secondary colour while that score is still null, so an unscored cell reads honestly rather
 *  than as a broken zero). (#516) */
@Composable
private fun ScoreCell(
    label: String,
    pct: Int?,
    color: ColorProvider,
    valueSize: androidx.compose.ui.unit.TextUnit,
    modifier: GlanceModifier = GlanceModifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = TextStyle(color = textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium),
        )
        Text(
            text = pct?.let { "$it%" } ?: "—",
            style = TextStyle(color = color, fontSize = valueSize, fontWeight = FontWeight.Bold),
        )
    }
}
