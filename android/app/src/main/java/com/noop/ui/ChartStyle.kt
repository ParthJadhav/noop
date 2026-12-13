package com.noop.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

// MARK: - Chart style (data-viz colour mode) + the Classic throwback ramps

enum class ChartStyle(val storageValue: String, val label: String) {
    TITANIUM("titanium", "Default"),
    CLASSIC("classic", "Classic");

    companion object {
        fun fromStorage(raw: String?): ChartStyle = entries.firstOrNull { it.storageValue == raw } ?: TITANIUM
    }
}

/** Chart-colour preference, persisted in `noop_prefs` and mirrored in snapshot state so a flip
 *  re-colours every gauge/chart live (the Palette ramp accessors read [ChartStylePrefs.style]). */
object ChartStylePrefs {
    private const val FILE = "noop_prefs"
    private const val KEY = "chart.style"
    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var style by mutableStateOf(ChartStyle.TITANIUM)
        private set

    fun load(ctx: Context) {
        style = ChartStyle.fromStorage(prefs(ctx).getString(KEY, ChartStyle.TITANIUM.storageValue))
    }

    fun set(ctx: Context, value: ChartStyle) {
        style = value
        prefs(ctx).edit().putString(KEY, value.storageValue).apply()
    }
}

/** The Classic (throwback) data ramps, picked by the Palette accessors when ChartStylePrefs.style ==
 *  CLASSIC. Surfaces/text/accent are never classic, only data encodings. */
object ClassicRamp {
    val recovery = listOf(0.0f to Color(0xFFE5483B), 0.30f to Color(0xFFEE8B3C), 0.55f to Color(0xFFF2C53D), 0.78f to Color(0xFFA6D04E), 1.0f to Color(0xFF46B45A))
    val strain = listOf(0.0f to Color(0xFF7FB2E8), 0.33f to Color(0xFF4A90E2), 0.66f to Color(0xFF2F6FCB), 1.0f to Color(0xFF1E4FA0))
    val stress = listOf(0.0f to Color(0xFF46B45A), 0.5f to Color(0xFFF2C53D), 1.0f to Color(0xFFE5483B))
    val sleepAwake = Color(0xFFC9CCD6)
    val sleepLight = Color(0xFF6FA8E8)
    val sleepDeep = Color(0xFF2A4C8F)
    val sleepREM = Color(0xFF8E6FD6)
    val zone1 = Color(0xFF9AA7B5)
    val zone2 = Color(0xFF46B45A)
    val zone3 = Color(0xFFF2C53D)
    val zone4 = Color(0xFFEE8B3C)
    val zone5 = Color(0xFFE5483B)
    val statusPositive = Color(0xFF46B45A)
    val statusWarning = Color(0xFFF2C53D)
    val statusCritical = Color(0xFFE5483B)
    val metricCyan = Color(0xFF3FA9C9)
    val metricPurple = Color(0xFF8E6FD6)
    val metricAmber = Color(0xFFF2C53D)
    val metricRose = Color(0xFFE5483B)
    val chargeColor = Color(0xFF46B45A)
    val chargeDeep = Color(0xFF2E9E4F)
    val chargeBright = Color(0xFF86D98E)
    val effortColor = Color(0xFF4A90E2)
    val effortDeep = Color(0xFF2F6FCB)
    val effortBright = Color(0xFF7FB2E8)
    val restColor = Color(0xFF6FA8E8)
    val restDeep = Color(0xFF2A4C8F)
    val restBright = Color(0xFF8E6FD6)
    val stressColor = Color(0xFFF2C53D)
    val stressDeep = Color(0xFF46B45A)
    val stressBright = Color(0xFFE5483B)
}
