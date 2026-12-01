# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

The primary user is a person wearing a WHOOP-compatible strap who checks NOOP on waking and during the day to understand what was recorded, how their sleep and recovery went, and what to do next.

## Product Purpose

NOOP helps people track sleep, recovery, effort, heart health, activity, and longer-term trends from wearable and imported health data. Daily success means quickly confirming that the previous night synced, seeing when it synced, understanding the night's sleep and the day's main health signals, and planning tonight's sleep and wake time.

## Positioning

NOOP is an offline-first health companion that can connect directly to supported wearables and keeps health records on the device. It aims to make a broad history of personal metrics understandable without requiring a cloud account.

## Operating Context

- The main daily check happens after waking: confirm sync status and time, then review sleep, recovery, and effort.
- The user wants to inspect heart-rate data from the last 24 hours, daily activity, stress, health metrics, and longer-term trends.
- Before bed, the user wants a suggested bedtime and wake time calculated from a selected sleep goal, plus a simple way to enable or disable a wearable alarm and schedule recurring sleep and wake times.
- The user chose the "Improve my sleep" goal to start with about one extra hour in bed beyond the calculated sleep need. Keep it distinct from the measured need and make the suggested calculation transparent.
- The user also checks the app's health dashboard and device/profile settings.

## Capabilities and Constraints

- The Android app is Kotlin and Jetpack Compose. Android is the priority for this redesign; Apple platforms and desktop are deferred.
- The Android app stores health records locally and does not require an account or NOOP-operated server. Android declares `INTERNET` for user-initiated GitHub release checks/downloads and the optional, user-configured AI Coach. Preserve this limited, explicit network use; the core tracker must keep working offline, and health data must not be sent without a clear user action and consent.
- Existing data, calculations, wearable controls, alarm behavior, permissions, and storage must remain intact unless a confirmed defect requires a narrowly scoped change.
- Some values may be absent, still calibrating, imported, computed on-device, or stale. The interface must distinguish these honestly and show source/freshness when known.
- The user reports confusing Rest, Effort, calibration, heart-rate chart, missing-data, navigation, and sleep-time displays. Their causes are not assumed; verify each against code and available records.
- No algorithm, sensor value, source, or health-age result may be presented as verified when its origin or calculation has not been established.

## Brand Commitments

- The user wants a strong visual and usability inspiration from the existing WHOOP screenshots, without copying WHOOP completely.
- Keep NOOP's own identity and terminology where useful, while making labels, navigation, metrics, and actions immediately understandable.

## Evidence on Hand

- 34 WHOOP screenshots are inventoried under `docs/reference/whoop-screenshots/`, covering overview, sleep, sleep trends, sleep planner, recovery/stress, healthspan, and device settings. They show reference layouts, not every interaction.
- The same directory documents missing activity/workout and detailed recovery screens. Do not block design on those gaps unless a specific decision depends on them.
- Android UI and data behavior are implemented in `android/app/src/main/java/com/noop/`; the current navigation and screens are the source of truth for what NOOP can actually do.

## Product Principles

1. Answer sync and overnight status at a glance.
2. Make a real value, zero, missing data, stale data, and calibration look and read differently.
3. Let a person move from a short daily summary to the underlying metric and its history without hunting.
4. Make bedtime and wearable alarm planning clear, adjustable, and honest about what will be sent to the device.
5. Keep health data private on the device and explain metric source and freshness when known.
