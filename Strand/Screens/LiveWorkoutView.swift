import SwiftUI
import StrandDesign
import StrandAnalytics
import WhoopStore

/// Live workout mode (#238) — the in-exercise screen: a big live heart rate, the current HR zone,
/// elapsed time, and live effort building, all from the SAME live feed and scorers the rest of the
/// app uses (no invented numbers). Presented while a manual workout is active, entered from the
/// Start-workout control on Live. End stops the workout and dismisses.
///
/// Live HR is the smoothed `AppModel.bpm`; the zone is derived from the user's HR-max via the shared
/// `HRZones` model; elapsed time ticks from the workout's start (a TimelineView, no manual Timer);
/// effort is the running `ActiveWorkout.liveStrain` (StrainScorer over the captured window).
struct LiveWorkoutView: View {
    @EnvironmentObject private var model: AppModel
    // PERF (scroll/recompose): this screen deliberately does NOT observe `LiveState` directly. A connected
    // strap publishes `LiveState` ~1 Hz (HR + each R-R packet, plus sensor frames), and an
    // `@EnvironmentObject live` here would invalidate the WHOLE body on every tick — the HR hero, effort
    // gauge, zone rail and stats grid all re-evaluate even though they read from `model` (smoothed bpm +
    // scorers), not `live`. The only region that genuinely needs `live` is the additive sensor readout
    // (speed / cadence / power), so it's extracted into the small `SensorRowIfPresent` leaf below that
    // owns its OWN `@EnvironmentObject live`. A sensor/R-R packet now re-renders just that row, not the
    // hero. (`model.live` is its own ObservableObject, so the leaf's `live` is the one that sees the
    // @Published changes — exactly as the parent's direct observation did before.)
    let onClose: () -> Void

    /// Effort display scale (#268) — routes the live Effort read-out through the shared helper so it
    /// matches every other surface. Display-only; the captured value stays stored 0–100.
    @AppStorage(UnitPrefs.effortScaleKey) private var effortScaleRaw = EffortScale.hundred.rawValue
    private var effortScale: EffortScale { UnitPrefs.resolveEffortScale(effortScaleRaw) }

    /// Keep the screen awake while recording (#703). Opt-in, default off; the toggle lives in Settings.
    /// Read here so we can hold the idle timer off only while this in-exercise screen is up and release it
    /// the moment it leaves, which is exactly the bounded usage Apple asks for. iOS-only (no-op on Mac).
    @AppStorage("workoutKeepScreenOn") private var keepScreenOn = false

    /// Strength sports get a second tab: the set log (WHOOP's Live Workout / Log split).
    @State private var showLog = false
    @State private var confirmFinish = false
    private var isStrength: Bool { WorkoutCatalog.isStrength(model.activeWorkout?.sport ?? "") }

    private var zoneSet: HRZoneSet { HRZones.zones(maxHR: Double(model.profile.hrMax)) }
    private var zone: Int { model.bpm.map { zoneSet.zoneNumber(forBPM: Double($0)) } ?? 0 }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: NoopMetrics.sectionSpacing) {
                header
                if isStrength {
                    Picker("View", selection: $showLog) {
                        Text("Live Workout").tag(false)
                        Text("Log").tag(true)
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                }
                if isStrength && showLog {
                    StrengthLogView()
                } else {
                    let cards: [AnyView] = [
                        AnyView(heroHeartRate),
                        AnyView(effortGauge),
                        AnyView(zoneRail),
                        AnyView(statsGrid),
                    ]
                    ForEach(Array(cards.enumerated()), id: \.offset) { index, card in
                        card.staggeredAppear(index: index + 1)
                    }
                    // Live-observing leaf: renders the sensor row (and its entrance stagger) only when a
                    // standard fitness sensor is feeding metrics, refreshing on its own packets without
                    // re-rendering the HR hero / effort gauge above (scroll-stutter isolation).
                    SensorRowIfPresent()
                }
                Spacer(minLength: NoopMetrics.space3)
                endButton
            }
            .screenPadding()
            .padding(.vertical, NoopMetrics.space6)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        // A scenic Effort-tinted backdrop behind the whole in-exercise screen, fading to the base — the
        // live workout reads as an Effort-world hero, not a flat panel.
        .background {
            ScenicHeroBackground(domain: .effort)
                .ignoresSafeArea()
        }
        // If the workout ended elsewhere (process restart cleared it), close the screen.
        .onChangeCompat(of: model.activeWorkout == nil) { gone in if gone { onClose() } }
        // Arm the realtime HR stream while the in-exercise screen is up (#681). On a WHOOP 5/MG live HR
        // only flows while the puffin realtime stream is armed; previously only the Live tab armed it, so
        // starting a manual workout straight from Workouts (Live never opened) left `model.bpm == nil` —
        // captureWorkoutSample bailed on every sample and endWorkout silently discarded the empty
        // session. Ref-counted in AppModel, so when this sheet sits over an already-armed Live tab the
        // two balance and neither disarms the other (mirrors Android LiveWorkoutScreen's DisposableEffect
        // requestRealtimeHr/releaseRealtimeHr). Balanced: one start on appear, one stop on disappear.
        .onAppear {
            model.startRealtimeHR()
            // Hold the display awake for the session only if the user opted in (#703).
            if keepScreenOn { ScreenIdle.keepAwake(true) }
        }
        .onDisappear {
            model.stopRealtimeHR()
            // Always release on the way out so the system idle timer resumes. Even if the toggle was
            // flipped off mid-workout, this clears any hold we placed.
            ScreenIdle.keepAwake(false)
        }
    }

    private var header: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 2) {
                Text("RECORDING WORKOUT")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.metricRose)
                // The sport label is stored data, never localised.
                Text(verbatim: model.activeWorkout?.sport ?? "Workout")
                    .font(StrandFont.title1).foregroundStyle(StrandPalette.textPrimary)
            }
            Spacer()
            if let start = model.activeWorkout?.start {
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    Text(Self.elapsed(since: start))
                        .font(StrandFont.number(34)).monospacedDigit()
                        .foregroundStyle(StrandPalette.textPrimary)
                }
            }
        }
    }

    private var heroHeartRate: some View {
        let tint = zone >= 1 ? StrandPalette.hrZoneColor(zone) : StrandPalette.effortColor
        return NoopCard(padding: NoopMetrics.space6, tint: StrandPalette.effortColor) {
            VStack(spacing: NoopMetrics.space2) {
                Text("HEART RATE")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                // The big live HR ticks up to its new reading on each beat — crisp, flat, no halo.
                if let bpm = model.bpm {
                    CountUpText(value: Double(bpm),
                                format: { "\(Int($0.rounded()))" },
                                font: StrandFont.rounded(80, weight: .semibold),
                                color: tint)
                } else {
                    Text("—")
                        .font(StrandFont.rounded(80, weight: .semibold))
                        .foregroundStyle(tint)
                }
                Text("bpm").font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
                Text(zone >= 1 ? "Zone \(zone) · \(Self.zoneName(zone))" : "Below Zone 1")
                    .font(StrandFont.captionNumber)
                    .foregroundStyle(tint)
            }
            .frame(maxWidth: .infinity)
        }
    }

    /// The accumulating Effort, on the same layered StrainGauge the rest of the app uses — the live
    /// `liveStrain` is on NOOP's 0–100 Effort axis. The gauge renders on the user's selected Effort
    /// scale (#313): 0–100 native, or rescaled to WHOOP's 0–21, matching the rest of the app's
    /// read-outs (mirrors TodayView's effort hero). Display-only — the captured value stays 0–100.
    private var effortGauge: some View {
        let strain = model.activeWorkout?.liveStrain ?? 0
        return NoopCard(padding: NoopMetrics.cardInnerPadding, tint: StrandPalette.effortColor) {
            VStack(spacing: NoopMetrics.rowSpacing) {
                Text("EFFORT BUILDING")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.effortColor)
                StrainGauge(
                    strain: UnitFormatter.effortValue(strain, scale: effortScale),
                    outOf: effortScale == .whoop ? 21 : 100,
                    diameter: 150, lineWidth: 14, showsHover: false,
                    valueFormat: { _ in UnitFormatter.effortDisplay(strain, scale: effortScale) }
                )
                .frame(maxWidth: .infinity)
            }
            .frame(maxWidth: .infinity)
        }
    }

    private var zoneRail: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("HR ZONE")
                .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                .foregroundStyle(StrandPalette.textSecondary)
            HStack(spacing: 6) {
                ForEach(1...5, id: \.self) { z in
                    let active = z == zone
                    let color = StrandPalette.hrZoneColor(z)
                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                        .fill(active ? color : color.opacity(0.18))
                        .frame(height: active ? 44 : 34)
                        .overlay(
                            RoundedRectangle(cornerRadius: 8, style: .continuous)
                                .strokeBorder(active ? color : StrandPalette.hairline, lineWidth: 1)
                        )
                        .overlay(
                            Text("Z\(z)")
                                .font(StrandFont.captionNumber)
                                .foregroundStyle(active ? StrandPalette.goldDeepText : StrandPalette.textTertiary)
                        )
                }
            }
            if let band = zoneSet.zones.first(where: { $0.number == zone }) {
                Text("Zone \(zone): \(Int(band.lower))-\(Int(band.upper)) bpm (\(Int(band.lowerPct * 100))-\(Int(band.upperPct * 100))% max HR)")
                    .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
            } else {
                Text("Warming up. Keep moving to climb into Zone 1.")
                    .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
            }
        }
    }

    private var statsGrid: some View {
        let w = model.activeWorkout
        return HStack(spacing: NoopMetrics.gap) {
            stat(String(localized: "AVG"), (w?.avgHr ?? 0) > 0 ? "\(w!.avgHr)" : "—",
                 tint: (w?.avgHr ?? 0) > 0 ? StrandPalette.metricRose : StrandPalette.textPrimary)
            stat(String(localized: "PEAK"), (w?.peakHr ?? 0) > 0 ? "\(w!.peakHr)" : "—",
                 tint: (w?.peakHr ?? 0) > 0 ? StrandPalette.metricRose : StrandPalette.textPrimary)
            stat(String(localized: "EFFORT"), UnitFormatter.effortDisplay(w?.liveStrain ?? 0, scale: effortScale),
                 tint: StrandPalette.strainColor(w?.liveStrain ?? 0))
        }
    }

    private func stat(_ title: String, _ value: String, tint: Color = StrandPalette.textPrimary) -> some View {
        NoopCard(padding: 14, tint: tint) {
            VStack(alignment: .leading, spacing: 6) {
                Text(title)
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                Text(value)
                    .font(StrandFont.number(26))
                    .foregroundStyle(tint)
                    .lineLimit(1).minimumScaleFactor(0.6)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private var endButton: some View {
        // Finish asks first: save, discard, or carry on.
        NoopButton("Finish", systemImage: "stop.fill", kind: .destructive, fullWidth: true) {
            confirmFinish = true
        }
        .confirmationDialog("Do you want to save or discard this workout?",
                            isPresented: $confirmFinish, titleVisibility: .visible) {
            Button("Save") { model.endWorkout(); onClose() }
            Button("Discard", role: .destructive) { model.discardWorkout(); onClose() }
            Button("Resume", role: .cancel) {}
        }
    }

    // MARK: - Helpers

    private static func elapsed(since start: Date) -> String {
        let s = max(0, Int(Date().timeIntervalSince(start)))
        return String(format: "%d:%02d", s / 60, s % 60)
    }

    private static func zoneName(_ zone: Int) -> String {
        switch zone {
        case 1: return String(localized: "Recovery")
        case 2: return String(localized: "Fat burn")
        case 3: return String(localized: "Aerobic")
        case 4: return String(localized: "Threshold")
        case 5: return String(localized: "Maximum")
        default: return ""
        }
    }
}

// MARK: - Live-observing leaf (scroll-stutter isolation)

/// Additive readout for a connected standard fitness sensor (a footpod / bike speed-cadence sensor /
/// power meter) feeding RSC/CSC/CPS ALONGSIDE heart rate. Only the fields the sensor actually sent
/// render — each tile is dropped when its value is absent, and the WHOLE block (row + entrance stagger)
/// is hidden when nothing is present (`live.hasSensorMetrics`), so a plain HR-only workout looks exactly
/// as before. Honest units: speed km/h, cadence per-minute (steps for running / rpm for cycling), power
/// watts. Tinted with the Effort world so it reads as part of the hero, not a competing accent. Nothing
/// here touches HR / zone / effort.
///
/// This is a standalone leaf that owns its OWN `@EnvironmentObject live` (the parent `LiveWorkoutView`
/// no longer observes `LiveState`), so an incoming sensor / R-R packet re-renders only this row, not the
/// HR hero / effort gauge / zone rail above. The gate, layout and `staggeredAppear(index: 5)` are
/// preserved verbatim, so the rendered output is byte-for-byte the previous inline code.
private struct SensorRowIfPresent: View {
    @EnvironmentObject private var live: LiveState

    var body: some View {
        if live.hasSensorMetrics {
            let speed = LiveState.formatSpeedKmh(live.sensorSpeedKmh)
            let cadence = LiveState.formatCadence(live.sensorCadence)
            let power = LiveState.formatPowerWatts(live.sensorPowerWatts)
            VStack(alignment: .leading, spacing: 8) {
                Text("SENSOR")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                HStack(spacing: NoopMetrics.gap) {
                    if let speed { stat(String(localized: "SPEED"), "\(speed) km/h", tint: StrandPalette.effortColor) }
                    if let cadence { stat(String(localized: "CADENCE"), "\(cadence)/min", tint: StrandPalette.effortColor) }
                    if let power { stat(String(localized: "POWER"), "\(power) W", tint: StrandPalette.effortColor) }
                }
            }
            .staggeredAppear(index: 5)
        }
    }

    /// Same metric tile as `LiveWorkoutView.stat` (the HR stats grid) — duplicated here, unchanged, so the
    /// leaf is self-contained and the rendered tile is identical.
    private func stat(_ title: String, _ value: String, tint: Color = StrandPalette.textPrimary) -> some View {
        NoopCard(padding: 14, tint: tint) {
            VStack(alignment: .leading, spacing: 6) {
                Text(title)
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                Text(value)
                    .font(StrandFont.number(26))
                    .foregroundStyle(tint)
                    .lineLimit(1).minimumScaleFactor(0.6)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

// MARK: - Strength Trainer log

/// The Log tab for a strength workout: pick an exercise, set weight and reps, Log Set, rest, repeat.
/// Sets live on `AppModel.activeWorkout`, so they survive an app kill and save with the workout.
private struct StrengthLogView: View {
    @EnvironmentObject private var model: AppModel
    @AppStorage(UnitPrefs.systemKey) private var unitRaw = UnitSystem.metric.rawValue
    @AppStorage("strength.restSeconds") private var restSeconds = 90

    @State private var exercise = ""
    @State private var reps = 8
    @State private var weight = 20.0
    @State private var restEnds: Date?
    @State private var showPicker = false

    private var unit: String { UnitFormatter.massUnit(UnitSystem(rawValue: unitRaw) ?? .metric) }
    private var weightStep: Double { unit == "lb" ? 5 : 2.5 }
    private var sets: [StrengthSet] { model.activeWorkout?.sets ?? [] }

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.sectionSpacing) {
            if let restEnds { restCard(until: restEnds) }
            entryCard
            logList
        }
        .sheet(isPresented: $showPicker) {
            ExercisePickerSheet { name in
                exercise = name
                // Start from what was last logged for this exercise.
                if let last = sets.last(where: { $0.exercise == name }) {
                    reps = last.reps; weight = last.weight
                }
            }
        }
        // Rest over: one buzz on the wrist, so the phone can stay face down.
        .task(id: restEnds) {
            guard let end = restEnds else { return }
            try? await Task.sleep(nanoseconds: UInt64(max(0, end.timeIntervalSinceNow) * 1_000_000_000))
            guard !Task.isCancelled else { return }
            model.buzz(loops: 1)
            restEnds = nil
        }
    }

    // MARK: Set entry

    private var entryCard: some View {
        NoopCard(padding: NoopMetrics.cardInnerPadding, tint: StrandPalette.effortColor) {
            VStack(alignment: .leading, spacing: NoopMetrics.rowSpacing) {
                Button { showPicker = true } label: {
                    HStack {
                        Text(verbatim: exercise.isEmpty ? String(localized: "Add exercise") : exercise)
                            .font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(StrandPalette.textSecondary)
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                if let last = sets.last(where: { $0.exercise == exercise }) {
                    Text("Last logged: \(last.label(unit: unit))")
                        .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
                }
                HStack(spacing: NoopMetrics.gap) {
                    stepper(String(localized: "WEIGHT (\(unit))"),
                            value: weight.formatted(.number.precision(.fractionLength(0...1))),
                            minus: { weight = max(0, weight - weightStep) },
                            plus: { weight += weightStep })
                    stepper(String(localized: "REPS"), value: "\(reps)",
                            minus: { reps = max(1, reps - 1) },
                            plus: { reps += 1 })
                }
                NoopButton("Log Set", systemImage: "checkmark", kind: .primary, fullWidth: true) {
                    model.logSet(StrengthSet(exercise: exercise, reps: reps, weight: weight))
                    restEnds = Date().addingTimeInterval(Double(restSeconds))
                }
                .disabled(exercise.isEmpty)
                .opacity(exercise.isEmpty ? 0.45 : 1)
            }
        }
    }

    private func stepper(_ title: String, value: String,
                         minus: @escaping () -> Void, plus: @escaping () -> Void) -> some View {
        VStack(spacing: 6) {
            Text(title)
                .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                .foregroundStyle(StrandPalette.textSecondary)
            HStack(spacing: 0) {
                stepButton("minus", action: minus)
                Text(value)
                    .font(StrandFont.number(26)).monospacedDigit()
                    .foregroundStyle(StrandPalette.textPrimary)
                    .frame(maxWidth: .infinity)
                    .lineLimit(1).minimumScaleFactor(0.6)
                stepButton("plus", action: plus)
            }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .contain)
    }

    private func stepButton(_ icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(StrandPalette.textPrimary)
                .frame(width: 40, height: 40)
                .background(Circle().fill(StrandPalette.surfaceInset))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(icon == "plus" ? "Increase" : "Decrease")
    }

    // MARK: Rest timer

    private func restCard(until end: Date) -> some View {
        NoopCard(padding: NoopMetrics.cardInnerPadding, tint: StrandPalette.metricCyan) {
            HStack(spacing: NoopMetrics.space4) {
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    let left = max(0, end.timeIntervalSinceNow)
                    ZStack {
                        Circle().stroke(StrandPalette.hairline, lineWidth: 6)
                        Circle()
                            .trim(from: 0, to: min(1, left / Double(max(restSeconds, 1))))
                            .stroke(StrandPalette.metricCyan, style: StrokeStyle(lineWidth: 6, lineCap: .round))
                            .rotationEffect(.degrees(-90))
                        Text(String(format: "%d:%02d", Int(left.rounded(.up)) / 60, Int(left.rounded(.up)) % 60))
                            .font(StrandFont.number(20)).monospacedDigit()
                            .foregroundStyle(StrandPalette.textPrimary)
                    }
                    .frame(width: 76, height: 76)
                }
                VStack(alignment: .leading, spacing: 6) {
                    Text("REST")
                        .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                        .foregroundStyle(StrandPalette.metricCyan)
                    HStack(spacing: NoopMetrics.space2) {
                        NoopButton("−15s", kind: .secondary) { adjustRest(-15, end: end) }
                        NoopButton("+15s", kind: .secondary) { adjustRest(15, end: end) }
                    }
                    NoopButton("Skip Rest", kind: .tertiary) { restEnds = nil }
                }
                Spacer(minLength: 0)
            }
        }
    }

    /// ±15 s moves this rest and becomes the default for the next one.
    private func adjustRest(_ delta: Int, end: Date) {
        restSeconds = min(600, max(15, restSeconds + delta))
        restEnds = end.addingTimeInterval(Double(delta))
    }

    // MARK: Logged sets

    @ViewBuilder private var logList: some View {
        if sets.isEmpty {
            Text("Workout log is empty.")
                .font(StrandFont.subhead).foregroundStyle(StrandPalette.textTertiary)
                .frame(maxWidth: .infinity, alignment: .center)
        } else {
            // Group by exercise in first-logged order, keeping each set's index for delete.
            let indexed = Array(sets.enumerated())
            let names = indexed.reduce(into: [String]()) { if !$0.contains($1.element.exercise) { $0.append($1.element.exercise) } }
            ForEach(names, id: \.self) { name in
                NoopCard(padding: 14) {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(verbatim: name)
                            .font(StrandFont.subhead).foregroundStyle(StrandPalette.textPrimary)
                        let rows = indexed.filter { $0.element.exercise == name }
                        ForEach(Array(rows.enumerated()), id: \.offset) { n, row in
                            HStack {
                                Text("Set \(n + 1)")
                                    .font(StrandFont.footnote).foregroundStyle(StrandPalette.textSecondary)
                                Spacer()
                                Text(verbatim: row.element.label(unit: unit))
                                    .font(StrandFont.captionNumber).foregroundStyle(StrandPalette.textPrimary)
                                Button { model.removeSet(at: row.offset) } label: {
                                    Image(systemName: "xmark")
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(StrandPalette.textTertiary)
                                        .frame(width: 28, height: 28)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("Delete set")
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
        }
    }
}

/// Pick or type an exercise for the strength log. The list is a suggestion set, not a whitelist.
private struct ExercisePickerSheet: View {
    let onPick: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""

    private static let common = [
        "Back Squat", "Front Squat", "Deadlift", "Romanian Deadlift", "Bench Press", "Incline Bench Press",
        "Overhead Press", "Barbell Row", "Dumbbell Row", "Pull-Up", "Chin-Up", "Lat Pulldown", "Push-Up",
        "Dip", "Bicep Curl", "Tricep Extension", "Lateral Raise", "Face Pull", "Leg Press", "Lunge",
        "Leg Curl", "Leg Extension", "Hip Thrust", "Calf Raise", "Plank", "Kettlebell Swing",
    ]
    private var typed: String { query.trimmingCharacters(in: .whitespaces) }
    private var matches: [String] {
        typed.isEmpty ? Self.common : Self.common.filter { $0.range(of: typed, options: .caseInsensitive) != nil }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space4) {
            Text("Add Exercises")
                .font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
            TextField("Search for an exercise…", text: $query)
                .textFieldStyle(.plain)
                .font(StrandFont.body).foregroundStyle(StrandPalette.textPrimary)
                .padding(.horizontal, 12).padding(.vertical, 9)
                .background(StrandPalette.surfaceInset, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if !typed.isEmpty && !Self.common.contains(where: { $0.caseInsensitiveCompare(typed) == .orderedSame }) {
                        row(typed, caption: String(localized: "Custom"))
                    }
                    ForEach(matches, id: \.self) { row($0, caption: nil) }
                }
            }
        }
        .padding(NoopMetrics.space6)
        #if os(macOS)
        .frame(width: 420, height: 480)
        #else
        .frame(maxWidth: .infinity)
        .noopSheetPresentation(largeFirst: false)
        #endif
        .background(StrandPalette.surfaceOverlay)
    }

    private func row(_ name: String, caption: String?) -> some View {
        Button { onPick(name); dismiss() } label: {
            HStack {
                Text(verbatim: name).font(StrandFont.body).foregroundStyle(StrandPalette.textPrimary)
                if let caption {
                    Text(verbatim: "· \(caption)").font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
                }
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
            .padding(.vertical, 10)
        }
        .buttonStyle(.plain)
    }
}
