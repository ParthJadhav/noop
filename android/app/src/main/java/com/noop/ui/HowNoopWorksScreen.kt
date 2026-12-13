package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

// MARK: - HowNoopWorksScreen ("How NOOP works" primer)
//
// COMPONENT 5 of the sleep-guidance / explainability layer
// (docs/superpowers/specs/2026-06-20-sleep-guidance-explainability.md): a short,
// skimmable, plain-English primer reachable from a "?" in Settings → About. It
// answers the four questions the explainability layer raises across the app —
// how sleep gets sorted, how the scores + calibration work, what "recording"
// means, and where each number comes from (the provenance badges).
//
// Presented as a full-screen sheet, mirroring ScoringGuideScreen / WhatsNewSheet:
// a fixed header with a close button, a scrollable column of cards, and a
// "Got it" footer. The four section bodies are the single approved source of truth,
// shared VERBATIM across macOS / iOS / Android — do not paraphrase or re-wrap the
// wording; keep it identical to the Swift HowNoopWorks primer. Honest per the
// explainability spec: nothing here promises a number NOOP won't show. No em-dashes.

/**
 * The four primer sections, in render order. Each carries its own glyph + accent so a
 * glance maps a card to the part of the app it explains (sleep purple, scores gold,
 * recording sensor-blue, provenance verified-cyan). Mirror the macOS/iOS section order
 * exactly so the three platforms stay in lockstep.
 */
private enum class PrimerSection(
    val title: String,
    val body: String,
    val icon: ImageVector,
) {
    SLEEP(
        title = "How your sleep is sorted",
        body = "Your main sleep is your longest block nearest your usual sleep time, and everything else " +
            "that day is a nap. You can always edit bed and wake times.",
        icon = Icons.Filled.Bedtime,
    ),
    SCORES(
        title = "How your scores work",
        body = "Charge, Effort and Rest are scored on your device from your strap data. Charge shows " +
            "\"Calibrating\" for about four nights while it learns your baseline, and a WHOOP 5 or MG can " +
            "take longer.",
        icon = Icons.Filled.Insights,
    ),
    SCORE_RECIPE(
        title = "How your scores are computed",
        body = "Charge weighs five signals against your own baseline: overnight HRV first, then resting " +
            "heart rate, sleep, breathing rate and skin temperature. A missing signal is dropped and the " +
            "rest reweighted, and \"What shaped it\" under the Charge ring shows each one's points.",
        icon = Icons.Filled.Calculate,
    ),
    RECORDING(
        title = "What \"recording\" means",
        body = "\"Last synced\" tells you how fresh your data is. If it says \"Not recording\", reconnect " +
            "your strap.",
        icon = Icons.Filled.Sensors,
    ),
    PROVENANCE(
        title = "Where your numbers come from",
        body = "A badge shows whether a number was scored on-device by NOOP, or imported " +
            "from Whoop or Apple Health.",
        icon = Icons.Filled.Verified,
    );

    /** The accent each section uses — matched to the surface it explains for continuity. */
    val accent: Color
        get() = when (this) {
            SLEEP -> Palette.metricPurple        // sleep world
            SCORES -> Palette.accent             // the daily scores' gold
            SCORE_RECIPE -> Palette.chargeColor  // the Charge world the recipe explains
            RECORDING -> Palette.metricCyan      // live / sensor signal
            PROVENANCE -> Palette.metricCyan     // the By-Day provenance badge tint
        }
}

/**
 * The "How NOOP works" primer sheet. [onClose] dismisses. Pure presentation — it reads
 * nothing and writes nothing; every line is static approved copy.
 */
@Composable
fun HowNoopWorksScreen(onClose: () -> Unit) {
    val scroll = rememberScrollState()

    SkinSurface {
        Column(modifier = Modifier.fillMaxSize()) {
            Header(onClose = onClose)
            Hairline()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(Metrics.sectionGap),
            ) {
                IntroCard()
                PrimerSection.values().forEach { section ->
                    PrimerCard(section)
                }
                FooterNote()
            }

            Hairline()
            Footer(onClose = onClose)
        }
    }
}

// MARK: - Header ("How NOOP works" + tagline + close X)

@Composable
private fun Header(onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Overline("The basics", color = Palette.textTertiary)
            Text("How NOOP works", style = NoopType.display(26f), color = Palette.textPrimary)
            Text(
                "Sleep · scores · recording · where your numbers come from",
                style = NoopType.caption,
                color = Palette.textSecondary,
            )
        }
        IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "Close",
                tint = Palette.textTertiary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

// MARK: - Intro card (the one-line frame + accent legend)

@Composable
private fun IntroCard() {
    NoopCard(padding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Overline("The one rule")
            Text(
                "NOOP never shows a number it had to make up. If a score isn't ready, it tells you why and " +
                    "what to do next.",
                style = NoopType.subhead,
                color = Palette.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PrimerSection.values().forEach { LegendDot(it) }
            }
        }
    }
}

@Composable
private fun LegendDot(section: PrimerSection) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(section.accent),
    )
}

// MARK: - Primer card (tinted glyph/headline + body)

@Composable
private fun PrimerCard(section: PrimerSection) {
    NoopCard(padding = 20.dp, tint = section.accent) {
        Column(
            modifier = Modifier.semantics {
                contentDescription = "${section.title}. ${section.body}"
            },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    section.icon,
                    contentDescription = null,
                    tint = section.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(section.title, style = NoopType.headline, color = Palette.textPrimary)
            }
            Text(section.body, style = NoopType.subhead, color = Palette.textSecondary)
        }
    }
}

// MARK: - Footer note (muted honesty line) + footer bar ("Got it")

@Composable
private fun FooterNote() {
    Text(
        "NOOP never makes up a number. When it can't compute one honestly it tells you " +
            "what's missing and what to do, rather than showing a fake value.",
        style = NoopType.footnote,
        color = Palette.textTertiary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
    )
}

@Composable
private fun Footer(onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(
                containerColor = Palette.accent,
                contentColor = Palette.surfaceBase,
            ),
        ) {
            Text("Got it", style = NoopType.captionNumber)
        }
    }
}

// MARK: - Hairline divider (mirrors ScoringGuideScreen's Hairline)

@Composable
private fun Hairline() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Palette.hairline),
    )
}
