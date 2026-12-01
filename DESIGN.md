---
name: NOOP
description: Offline-first health tracking with a clear daily readout.
colors:
  canvas: "#111315"
  canvas-top: "#191C1E"
  surface: "#202325"
  surface-control: "#34383B"
  text-primary: "#F7F8F9"
  text-secondary: "#B8BDC2"
  text-tertiary: "#9BA1A7"
  brand-accent: "#FFD43B"
  sleep: "#89A9C0"
  recovery: "#42E51C"
  effort: "#2789E8"
  stress: "#70A9DF"
  warning: "#F2A33A"
  critical: "#E5382F"
  sleep-light: "#A39BE8"
  sleep-deep: "#EE8FEE"
  sleep-rem: "#A05CE0"
typography:
  display:
    fontFamily: "Roboto, system-ui, sans-serif"
    fontWeight: 700
  body:
    fontFamily: "Roboto, system-ui, sans-serif"
    fontSize: "15sp"
    fontWeight: 400
  label:
    fontFamily: "Roboto, system-ui, sans-serif"
    fontSize: "13sp"
    fontWeight: 800
    letterSpacing: "0.09em"
rounded:
  card: "24dp"
  control: "14dp"
  pill: "999dp"
spacing:
  screen: "16dp"
  card: "20dp"
  section: "16dp"
---

# Design System: NOOP

## Overview

**Creative North Star: A clear morning readout.**

NOOP should feel like a calm, precise health dashboard someone can understand just after waking. The strongest visual reference is the supplied WHOOP app: graphite backgrounds, large score rings, vivid but purposeful score colors, confident section labels, and charts that make time and missing data easy to read. NOOP keeps its own name, wording, navigation, data sources, and calculations.

The first screen answers three questions in order: did the strap transfer data, what did the night look like, and what should I inspect next? Details and settings use the same visual language with less emphasis on the large daily scores.

**Key Characteristics:**

- Near-black canvas and charcoal surfaces, separated by tone rather than blue outlines.
- Warm yellow (#FFD43B) is NOOP's primary action and focus accent; score domains retain distinct, meaningful colors.
- White, bold numeric scores with one stable color per metric.
- Uppercase, tracked labels for compact metric headings; sentence case for screen titles and explanations.
- Charts use real time axes and visibly leave gaps where data is missing.
- Android navigation, Back behavior, accessibility, and touch targets remain native.

## Colors

The palette is dark and neutral, with one clear color per metric. Values below are the prototype target sampled or estimated from the supplied screenshots, not a claim about WHOOP source tokens.

### Primary

- **Warm yellow** (`#FFD43B`): primary actions, links, and focus.
- **Sleep blue-grey** (`#89A9C0`): sleep and rest values.
- **Recovery lime** (`#42E51C`): recovery score only when a real value is present.
- **Effort blue** (`#2789E8`): effort and heart-rate data.
- **Stress blue** (`#70A9DF`): low stress readings and stress graphs.

### Secondary

- **Warning amber** (`#F2A33A`): stale data, cautions, and elevated stress.
- **Critical red** (`#E5382F`): failed sync or genuinely critical status.
- **Light sleep lavender** (`#A39BE8`), **deep sleep pink** (`#EE8FEE`), **REM violet** (`#A05CE0`), and **awake grey** (`#C8C8C8`): stable sleep-stage colors.

### Neutral

- **Near-black canvas** (`#111315`) and **raised canvas** (`#191C1E`): app background.
- **Charcoal surface** (`#202325`): primary cards.
- **Control surface** (`#34383B`): selected controls and nested rows.
- **Primary text** (`#F7F8F9`), **secondary** (`#B8BDC2`), and **tertiary** (`#9BA1A7`).

### Named Rules

**The Metric Color Rule.** One metric keeps one color across rings, labels, charts, and trends. Color never substitutes for a word or value.

**The No Blue Outline Rule.** Cards and controls are separated with tonal surfaces. Hairline borders are reserved for real dividers and focus indicators.

## Typography

**Display Font:** Roboto on Android, with the native system sans-serif fallback.
**Body Font:** Roboto / Android system sans-serif.
**Label/Mono Font:** no decorative mono face; use tabular numerals for measurements.

**Character:** high contrast and direct. Large scores use a heavy weight; metric labels use uppercase and moderate tracking; explanations stay sentence case and comfortably readable.

### Hierarchy

- **Display** (700, 36 to 44sp): headline scores and sleep durations.
- **Headline** (700, 26 to 30sp): screen title and primary result.
- **Title** (600, 18 to 22sp): card and section title.
- **Body** (400, 15sp): explanation and actionable status.
- **Label** (800, 12 to 14sp, tracked, uppercase): metric names and section labels.

### Named Rules

**The Number First Rule.** When a user needs a score or time, show the value before provenance details, then keep provenance available directly below it.

## Layout

The daily home uses a single scrolling column with a compact date and device header. Sync status precedes the three score rings. Health and stress are paired when the text still fits; activity and the 24-hour heart-rate chart follow. The sleep screen starts with last night's summary and opens into a time-based heart-rate chart, stage breakdown, and trends.

The prototype canvas targets 360 to 430 CSS pixels. Android implementation uses responsive Compose layouts, 16dp screen gutters, 48dp minimum touch targets, safe system insets, and a single-column fallback for large text. The persistent Android tabs remain Today, Trends, Sleep, and More.

## Elevation & Depth

The system is flat by default. Tonal contrast distinguishes cards from the canvas. Shadows do not carry information and are omitted from application surfaces; dialogs may use the platform's native elevation.

## Shapes

Primary cards use a generous 24dp radius. Buttons and nested controls use 14dp corners. Small status chips use a compact rounded shape and semantic fill. Progress rings are reserved for the three headline scores, not used as generic decoration.

## Components

- **Sync status:** show transfer completion time separately from latest sample time and detected-night time. Do not call the night complete from a transfer timestamp alone.
- **Score rings:** Sleep, Recovery, Effort. A real zero, missing value, carried value, loading, and calibration each have distinct labels and appearances.
- **Metric cards:** one main value, a short comparison or source, then a path to details.
- **Charts:** preserve timestamps, label the time axis, and leave unmeasured periods visibly empty.
- **Navigation:** retain Android tabs and system Back; child screens have a clear close/back action.

## Do's and Don'ts

- Do keep the actual data source, freshness, and uncertainty visible.
- Do use the supplied WHOOP screenshots as visual references for composition and contrast.
- Do keep NOOP's brand, labels, existing calculations, and local-first behavior.
- Do not copy WHOOP's wordmark, subscription prompts, proprietary claims, or exact branded assets.
- Do not make every information group a bordered card or put charts inside unnecessary nested panels.
- Do not use a warning color for decorative emphasis.
