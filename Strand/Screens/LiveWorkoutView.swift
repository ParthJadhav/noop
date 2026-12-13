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

    /// Strength sports get two tabs: the set in hand, and the log (WHOOP's Live Workout / Log split).
    @State private var showLog = false
    @State private var confirmFinish = false
    /// When the strength rest timer runs out. Held here, not in the set card, so it keeps counting (and
    /// still buzzes) while the Log tab is showing.
    @State private var restEnds: Date?
    private var isStrength: Bool { WorkoutCatalog.isStrength(model.activeWorkout?.sport ?? "") }

    private var zoneSet: HRZoneSet { HRZones.zones(maxHR: Double(model.profile.hrMax)) }
    private var zone: Int { model.bpm.map { zoneSet.zoneNumber(forBPM: Double($0)) } ?? 0 }

    var body: some View {
        // One screen, no scrolling: the dial (or the set card) takes the height the rest leaves.
        VStack(alignment: .leading, spacing: NoopMetrics.space4) {
            header
            if isStrength { tabs }
            if isStrength && showLog {
                StrengthLogView()
            } else {
                if isStrength {
                    StrengthRunnerView(restEnds: $restEnds)
                    Spacer(minLength: 0)
                } else {
                    hero.staggeredAppear(index: 1)
                    zoneRail.staggeredAppear(index: 2)
                }
                statsGrid.staggeredAppear(index: 3)
                // Live-observing leaf: renders the sensor row only when a standard fitness sensor is
                // feeding metrics, refreshing on its own packets without re-rendering the rest.
                SensorRowIfPresent()
            }
            endButton
        }
        .screenPadding()
        .padding(.vertical, NoopMetrics.space6)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        // A scenic Effort-tinted backdrop behind the whole in-exercise screen, fading to the base — the
        // live workout reads as an Effort-world hero, not a flat panel.
        .background {
            ScenicHeroBackground(domain: .effort)
                .ignoresSafeArea()
        }
        // Rest over: one buzz on the wrist, so the phone can stay face down.
        .task(id: restEnds) {
            guard let end = restEnds else { return }
            try? await Task.sleep(nanoseconds: UInt64(max(0, end.timeIntervalSinceNow) * 1_000_000_000))
            guard !Task.isCancelled else { return }
            model.buzz(loops: 1)
            restEnds = nil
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

    /// Strength workouts split in two, as WHOOP's do: the set in hand, and the whole log.
    private var tabs: some View {
        HStack(spacing: 8) {
            tab("Live Workout", selected: !showLog) { showLog = false }
            tab("Log", selected: showLog) { showLog = true }
        }
    }

    private func tab(_ title: LocalizedStringKey, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(StrandFont.subhead)
                .foregroundStyle(selected ? StrandPalette.goldDeepText : StrandPalette.textSecondary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 9)
                .background(Capsule().fill(selected ? StrandPalette.accent : StrandPalette.surfaceRaised))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }

    /// Live heart rate on the dial, the zone named beneath. Effort is the tile below, not a second gauge,
    /// so the whole screen fits without scrolling.
    private var hero: some View {
        VStack(spacing: NoopMetrics.space2) {
            HeartDial()
                .frame(maxWidth: 300, maxHeight: 300)
            Text(zone >= 1 ? "Zone \(zone) · \(Self.zoneName(zone))" : "Below Zone 1")
                .font(StrandFont.captionNumber)
                .foregroundStyle(zone >= 1 ? StrandPalette.hrZoneColor(zone) : StrandPalette.textSecondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var zoneRail: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                ForEach(1...5, id: \.self) { z in
                    let active = z == zone
                    let color = StrandPalette.hrZoneColor(z)
                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                        .fill(active ? color : color.opacity(0.18))
                        .frame(height: active ? 38 : 30)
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
            if isStrength {
                // No dial on the strength screen, so the live reading takes the first tile.
                stat(String(localized: "HR"), model.bpm.map { "\($0)" } ?? "—",
                     tint: zone >= 1 ? StrandPalette.hrZoneColor(zone) : StrandPalette.textPrimary)
            } else {
                stat(String(localized: "AVG"), (w?.avgHr ?? 0) > 0 ? "\(w!.avgHr)" : "—",
                     tint: (w?.avgHr ?? 0) > 0 ? StrandPalette.metricRose : StrandPalette.textPrimary)
            }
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

// MARK: - Heart rate dial

/// Live heart rate on the dial: the marks fill toward max heart rate, lit in the current zone's colour.
/// Fills the square it is given, so the screens that use it can let it flex.
struct HeartDial: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let zones = HRZones.zones(maxHR: Double(model.profile.hrMax))
        let zone = model.bpm.map { zones.zoneNumber(forBPM: Double($0)) } ?? 0
        GeometryReader { geo in
            let side = min(geo.size.width, geo.size.height)
            ZStack {
                SkinDial(fraction: model.bpm.map { Double($0) / Double(max(model.profile.hrMax, 1)) } ?? 0,
                         tint: zone >= 1 ? StrandPalette.hrZoneColor(zone) : StrandPalette.textPrimary)
                VStack(spacing: 0) {
                    if let bpm = model.bpm {
                        Text(verbatim: "\(bpm)")
                            .font(StrandFont.rounded(side * 0.3, weight: .semibold)).monospacedDigit()
                            .foregroundStyle(StrandPalette.textPrimary)
                            .contentTransition(.numericText())
                    } else {
                        // A thin system dash: the house face draws its dash as a heavy bar at this size.
                        Text(verbatim: "–")
                            .font(.system(size: side * 0.3, weight: .light))
                            .foregroundStyle(StrandPalette.textTertiary)
                    }
                    Text("BPM")
                        .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                        .foregroundStyle(StrandPalette.textSecondary)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Heart rate")
        .accessibilityValue(model.bpm.map { "\($0) beats per minute" } ?? String(localized: "No reading"))
    }
}

// MARK: - Strength Trainer
//
// Shape taken from WHOOP's Strength Trainer (Android 5.483.0 strings, read statically): a library of
// saved workouts; a live screen that walks the workout one set at a time (Set 2 of 3, weight and reps,
// Log Set, a rest ring, Up next); and a Log tab with the whole workout as a set table. WHOOP counts reps
// from the strap's motion; NOOP doesn't, so every set is logged by hand (WHOOP's own manual path).

/// The unit the user lifts in, and the slider bounds that go with it.
private struct LiftUnit {
    let label: String   // "kg" or "lb"
    var step: Double { label == "lb" ? 5 : 2.5 }
    var range: ClosedRange<Double> { 0...(label == "lb" ? 500 : 250) }
    /// An empty barbell: where a never-lifted exercise starts.
    var starter: Double { label == "lb" ? 45 : 20 }

    init(_ raw: String) { label = UnitFormatter.massUnit(UnitSystem(rawValue: raw) ?? .metric) }
}

private extension StrengthSet {
    /// Three sets for each newly picked exercise, copied from its latest set in `history` when there is one.
    static func starter(_ names: [String], history: [StrengthSet], weight: Double) -> [StrengthSet] {
        names.flatMap { name in
            Array(repeating: history.last { $0.exercise == name } ?? StrengthSet(exercise: name, reps: 8, weight: weight),
                  count: 3)
        }
    }
}

/// Weight and reps for one set, each on the dial-style slider.
private struct SetSliders: View {
    @Binding var set: StrengthSet
    let unit: LiftUnit

    var body: some View {
        VStack(spacing: NoopMetrics.space2) {
            line(Text("WEIGHT (\(unit.label))"), set.weight.formatted(.number.precision(.fractionLength(0...1)))) {
                SkinSlider(value: $set.weight, in: unit.range, step: unit.step, tint: StrandPalette.accent)
                    .accessibilityLabel("Weight")
            }
            line(Text("REPS"), "\(set.reps)") {
                SkinSlider(value: $set.reps, in: 1...30, tint: StrandPalette.accent)
                    .accessibilityLabel("Reps")
            }
        }
    }

    private func line<S: View>(_ title: Text, _ value: String, @ViewBuilder slider: () -> S) -> some View {
        VStack(spacing: 2) {
            HStack(alignment: .firstTextBaseline) {
                title
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                Spacer()
                Text(verbatim: value)
                    .font(StrandFont.number(22)).monospacedDigit()
                    .foregroundStyle(StrandPalette.textPrimary)
            }
            slider()
        }
    }
}

/// The set table's column headings.
private var setHeader: some View {
    HStack {
        Text("SET").frame(width: 44, alignment: .leading)
        Text("REPS").frame(maxWidth: .infinity, alignment: .leading)
        Text("WEIGHT").frame(maxWidth: .infinity, alignment: .leading)
    }
    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
    .foregroundStyle(StrandPalette.textTertiary)
}

/// One row of the set table.
private func setRow(_ number: Int, _ set: StrengthSet, unit: String, color: Color) -> some View {
    HStack {
        Text(verbatim: "\(number)").frame(width: 44, alignment: .leading)
        Text(verbatim: "\(set.reps)").frame(maxWidth: .infinity, alignment: .leading)
        Text(verbatim: set.weight > 0
             ? "\(set.weight.formatted(.number.precision(.fractionLength(0...1)))) \(unit)"
             : String(localized: "Bodyweight"))
            .frame(maxWidth: .infinity, alignment: .leading)
    }
    .font(StrandFont.bodyNumber)
    .foregroundStyle(color)
    .accessibilityElement(children: .combine)
}

/// The Live Workout tab of a strength workout: the set to do now, then the rest before the next one.
private struct StrengthRunnerView: View {
    @EnvironmentObject private var model: AppModel
    @AppStorage(UnitPrefs.systemKey) private var unitRaw = UnitSystem.metric.rawValue
    @AppStorage("strength.restSeconds") private var restSeconds = 90

    /// The set on screen: the planned one, as adjusted before it is logged.
    @State private var draft = StrengthSet(exercise: "", reps: 8, weight: 0)
    @Binding var restEnds: Date?
    @State private var showPicker = false

    private var unit: LiftUnit { LiftUnit(unitRaw) }
    private var sets: [StrengthSet] { model.activeWorkout?.sets ?? [] }
    private var plan: [StrengthSet] { model.activeWorkout?.plan ?? [] }
    /// The planned set to do now; nil once the plan is used up (or the workout started empty).
    private var current: StrengthSet? { plan.indices.contains(sets.count) ? plan[sets.count] : nil }
    /// What new sets are added to: the plan, or the log itself when it has run past the plan.
    private var base: [StrengthSet] { plan.count >= sets.count ? plan : sets }

    var body: some View {
        NoopCard(padding: NoopMetrics.cardInnerPadding, tint: StrandPalette.effortColor) {
            Group {
                if let restEnds {
                    rest(until: restEnds)
                } else if current != nil {
                    setCard
                } else {
                    empty
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .onAppear { if let current { draft = current } }
        // A new planned set loads its own numbers. An identical one keeps what was just adjusted, so a
        // weight changed on set 1 carries into sets 2 and 3.
        .onChangeCompat(of: current) { if let next = $0 { draft = next } }
        .sheet(isPresented: $showPicker) {
            ExercisePickerSheet { names in
                model.setPlan(base + StrengthSet.starter(names, history: base, weight: unit.starter))
            }
        }
    }

    // MARK: The set to do

    private var setCard: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.rowSpacing) {
            if let run = StrengthSet.runs(plan).first(where: { $0.contains(sets.count) }) {
                Text("SET \(sets.count - run.lowerBound + 1) OF \(run.count)")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.effortColor)
            }
            Text(verbatim: draft.exercise)
                .font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
            if let last = sets.last(where: { $0.exercise == draft.exercise }) {
                Text("Last logged: \(last.label(unit: unit.label))")
                    .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
            }
            SetSliders(set: $draft, unit: unit)
            NoopButton("Log Set", systemImage: "checkmark", kind: .primary, fullWidth: true) {
                let more = plan.indices.contains(sets.count + 1)
                model.logSet(draft)
                // Rest only when there is a set to rest for.
                if more { restEnds = Date().addingTimeInterval(Double(restSeconds)) }
            }
            if plan.indices.contains(sets.count + 1) { upNext(plan[sets.count + 1]) }
        }
    }

    private func upNext(_ next: StrengthSet) -> some View {
        Text("Up next: \(next.exercise) · \(next.label(unit: unit.label))")
            .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
    }

    // MARK: Rest

    private func rest(until end: Date) -> some View {
        VStack(spacing: NoopMetrics.rowSpacing) {
            Text("REST")
                .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                .foregroundStyle(StrandPalette.metricCyan)
            TimelineView(.periodic(from: .now, by: 1)) { _ in
                let left = max(0, end.timeIntervalSinceNow)
                let seconds = Int(left.rounded(.up))
                ZStack {
                    SkinDial(fraction: min(1, left / Double(max(restSeconds, 1))), tint: StrandPalette.metricCyan)
                    Text(String(format: "%d:%02d", seconds / 60, seconds % 60))
                        .font(StrandFont.number(34)).monospacedDigit()
                        .foregroundStyle(StrandPalette.textPrimary)
                }
                .frame(width: 150, height: 150)
            }
            if let current { upNext(current) }
            VStack(spacing: 2) {
                HStack(alignment: .firstTextBaseline) {
                    Text("REST TIME")
                        .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                        .foregroundStyle(StrandPalette.textSecondary)
                    Spacer()
                    Text(String(format: "%d:%02d", restSeconds / 60, restSeconds % 60))
                        .font(StrandFont.number(22)).monospacedDigit()
                        .foregroundStyle(StrandPalette.textPrimary)
                }
                SkinSlider(value: restLength, in: 15...300, step: 15, tint: StrandPalette.metricCyan)
                    .accessibilityLabel("Rest time")
            }
            NoopButton("Skip Rest", kind: .tertiary, fullWidth: true) { restEnds = nil }
        }
        .frame(maxWidth: .infinity)
    }

    /// Changing the rest length moves this rest too, and is remembered for the next one.
    private var restLength: Binding<Int> {
        Binding(get: { restSeconds }, set: { new in
            restEnds = restEnds?.addingTimeInterval(Double(new - restSeconds))
            restSeconds = new
        })
    }

    // MARK: Nothing planned

    private var empty: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.rowSpacing) {
            if sets.isEmpty {
                Text("Add your first exercise")
                    .font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
                Text("Pick what you're lifting. Each exercise starts with three sets.")
                    .font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
            } else {
                Text("All sets done")
                    .font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
                Text("Add a set or an exercise, or finish the workout.")
                    .font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
            }
            NoopButton("Add exercise", kind: .primary, fullWidth: true) { showPicker = true }
            if let last = sets.last {
                NoopButton("One more set of \(last.exercise)", kind: .secondary, fullWidth: true) {
                    model.setPlan(base + [last])
                }
            }
        }
    }
}

/// The Log tab: the whole workout as a set table. Logged sets are ticked, the next one is lit, the rest wait.
private struct StrengthLogView: View {
    @EnvironmentObject private var model: AppModel
    @AppStorage(UnitPrefs.systemKey) private var unitRaw = UnitSystem.metric.rawValue
    @State private var showPicker = false

    private var unit: LiftUnit { LiftUnit(unitRaw) }
    private var done: Int { model.activeWorkout?.sets.count ?? 0 }
    /// Logged sets, then the planned ones still to do.
    private var rows: [StrengthSet] {
        let sets = model.activeWorkout?.sets ?? []
        return sets + (model.activeWorkout?.plan ?? []).dropFirst(sets.count)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: NoopMetrics.gap) {
                if rows.isEmpty {
                    Text("Workout log is empty.")
                        .font(StrandFont.subhead).foregroundStyle(StrandPalette.textTertiary)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .padding(.vertical, NoopMetrics.space4)
                }
                ForEach(StrengthSet.runs(rows), id: \.lowerBound) { run in
                    NoopCard(padding: 14) {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(verbatim: rows[run.lowerBound].exercise)
                                .font(StrandFont.headline).foregroundStyle(StrandPalette.textPrimary)
                            HStack { setHeader; Color.clear.frame(width: 28, height: 1) }
                            ForEach(Array(run), id: \.self) { i in
                                HStack {
                                    setRow(i - run.lowerBound + 1, rows[i], unit: unit.label,
                                           color: i < done ? StrandPalette.textPrimary
                                                : i == done ? StrandPalette.accent : StrandPalette.textTertiary)
                                    if i < done {
                                        Image(systemName: "checkmark")
                                            .font(.system(size: 12, weight: .semibold))
                                            .foregroundStyle(StrandPalette.statusPositive)
                                            .frame(width: 28, height: 28)
                                            .accessibilityLabel("Logged")
                                    } else {
                                        Button { model.setPlan(rows.enumerated().filter { $0.offset != i }.map(\.element)) } label: {
                                            Image(systemName: "trash")
                                                .font(.system(size: 12, weight: .semibold))
                                                .foregroundStyle(StrandPalette.textTertiary)
                                                .frame(width: 28, height: 28)
                                        }
                                        .buttonStyle(.plain)
                                        .accessibilityLabel("Remove set")
                                    }
                                }
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                HStack(spacing: NoopMetrics.space2) {
                    NoopButton("Add exercise", kind: .secondary, fullWidth: true) { showPicker = true }
                    if done > 0 {
                        NoopButton("Undo last set", kind: .tertiary, fullWidth: true) { model.undoLastSet() }
                    }
                }
            }
        }
        .frame(maxHeight: .infinity)
        .sheet(isPresented: $showPicker) {
            ExercisePickerSheet { names in
                model.setPlan(rows + StrengthSet.starter(names, history: rows, weight: unit.starter))
            }
        }
    }
}

/// Pick the exercises to add, several at once. The list is a suggestion set, not a whitelist: a name
/// that isn't on it can be added as typed.
private struct ExercisePickerSheet: View {
    let onAdd: ([String]) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var picked: [String] = []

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
    /// Picked names that aren't on the list stay visible, so they can be unpicked.
    private var custom: [String] {
        var names = picked.filter { !Self.common.contains($0) }
        let known = (Self.common + names).contains { $0.caseInsensitiveCompare(typed) == .orderedSame }
        if !typed.isEmpty && !known { names.insert(typed, at: 0) }
        return names
    }

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space4) {
            Text("Add Exercises")
                .font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
            TextField("Search for an exercise…", text: $query)
                .textFieldStyle(SkinFieldStyle())
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(custom, id: \.self) { row($0, caption: String(localized: "Custom")) }
                    ForEach(matches, id: \.self) { row($0, caption: nil) }
                }
            }
            NoopButton(picked.isEmpty ? "Add" : "Add (\(picked.count))", kind: .primary, fullWidth: true) {
                onAdd(picked)
                dismiss()
            }
            .disabled(picked.isEmpty)
            .opacity(picked.isEmpty ? 0.45 : 1)
        }
        .padding(NoopMetrics.space6)
        #if os(macOS)
        .frame(width: 420, height: 560)
        #else
        .padding(.top, NoopMetrics.space2)   // clear the grabber
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .noopSheetPresentation(largeFirst: true)
        #endif
        .background(SkinBackdrop())
    }

    private func row(_ name: String, caption: String?) -> some View {
        let on = picked.contains(name)
        return Button {
            if on { picked.removeAll { $0 == name } } else { picked.append(name) }
        } label: {
            HStack(spacing: 8) {
                Text(verbatim: name).font(StrandFont.body).foregroundStyle(StrandPalette.textPrimary)
                if let caption {
                    Text(verbatim: caption).font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
                }
                Spacer(minLength: 0)
                if on {
                    Image(systemName: "checkmark")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(StrandPalette.accent)
                }
            }
            .contentShape(Rectangle())
            .padding(.vertical, 12)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }
}

// MARK: Workout library

/// Strength Trainer's first screen: the saved workouts, to start or edit, and a way to build one.
struct StrengthLibraryView: View {
    /// Called with the sets of the workout to start (empty: start with nothing planned).
    let onStart: ([StrengthSet]) -> Void

    @AppStorage(StrengthRoutine.defaultsKey) private var stored = Data()
    @AppStorage(UnitPrefs.systemKey) private var unitRaw = UnitSystem.metric.rawValue
    @State private var editing: StrengthRoutine?

    private var routines: [StrengthRoutine] { StrengthRoutine.decode(stored) }

    var body: some View {
        Group {
            if let routine = editing {
                RoutineEditor(routine: routine, unit: LiftUnit(unitRaw),
                              isNew: !routines.contains { $0.id == routine.id },
                              onClose: { keep($0, id: routine.id); editing = nil },
                              onStart: { keep($0, id: routine.id); onStart($0.sets) })
            } else {
                list
            }
        }
        .screenPadding()
        .padding(.top, NoopMetrics.space6)
        .padding(.bottom, NoopMetrics.space4)
    }

    private var list: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space4) {
            VStack(alignment: .leading, spacing: 2) {
                Text("STRENGTH TRAINER")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                Text("Workouts")
                    .font(StrandFont.title1).foregroundStyle(StrandPalette.textPrimary)
            }
            ScrollView {
                VStack(alignment: .leading, spacing: NoopMetrics.space2) {
                    if routines.isEmpty {
                        Text("No saved workouts yet. Build one, or start empty and add exercises as you go.")
                            .font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    ForEach(routines) { routine in
                        Button { editing = routine } label: {
                            HStack(spacing: 8) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(verbatim: routine.name)
                                        .font(StrandFont.headline).foregroundStyle(StrandPalette.textPrimary)
                                    Text("\(StrengthSet.runs(routine.sets).count) exercises · \(routine.sets.count) sets")
                                        .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
                                }
                                Spacer(minLength: 8)
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(StrandPalette.textTertiary)
                            }
                            .padding(.horizontal, 14).padding(.vertical, 13)
                            .frostedCardSurface(cornerRadius: 14)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            NoopButton("Build a workout", kind: .primary, fullWidth: true) {
                editing = StrengthRoutine(name: "", sets: [])
            }
            NoopButton("Start empty", kind: .tertiary, fullWidth: true) { onStart([]) }
        }
    }

    /// Save an edited workout in place; nil, or one left with no sets, removes it.
    private func keep(_ routine: StrengthRoutine?, id: UUID) {
        var all = routines
        let at = all.firstIndex { $0.id == id }
        if var routine, !routine.sets.isEmpty {
            if routine.name.trimmingCharacters(in: .whitespaces).isEmpty {
                routine.name = String(localized: "Workout \(at.map { $0 + 1 } ?? all.count + 1)")
            }
            if let at { all[at] = routine } else { all.append(routine) }
        } else if let at {
            all.remove(at: at)
        }
        stored = StrengthRoutine.encode(all)
    }
}

/// One saved workout: name it, lay out its exercises and sets, start it. Going back saves it.
private struct RoutineEditor: View {
    @State var routine: StrengthRoutine
    let unit: LiftUnit
    let isNew: Bool
    /// Leave: the workout to keep, or nil to delete it.
    let onClose: (StrengthRoutine?) -> Void
    let onStart: (StrengthRoutine) -> Void

    /// The set whose sliders are open.
    @State private var open: Int?
    @State private var showPicker = false
    @State private var confirmDelete = false

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space4) {
            HStack {
                Button { onClose(routine) } label: {
                    Label("Workouts", systemImage: "chevron.left")
                        .font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
                        .frame(minHeight: 32)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Spacer()
                if !isNew {
                    Button { confirmDelete = true } label: {
                        Text("Delete")
                            .font(StrandFont.subhead).foregroundStyle(StrandPalette.statusCritical)
                            .frame(minHeight: 32)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .confirmationDialog("Delete this workout?", isPresented: $confirmDelete, titleVisibility: .visible) {
                        Button("Delete", role: .destructive) { onClose(nil) }
                    }
                }
            }
            VStack(alignment: .leading, spacing: 6) {
                Text("Name your workout").strandOverline()
                TextField("e.g. Morning Routine", text: $routine.name)
                    .textFieldStyle(SkinFieldStyle())
            }
            ScrollView {
                VStack(alignment: .leading, spacing: NoopMetrics.gap) {
                    ForEach(StrengthSet.runs(routine.sets), id: \.lowerBound) { block($0) }
                    NoopButton("Add exercise", kind: .secondary, fullWidth: true) { showPicker = true }
                }
            }
            NoopButton("Start Workout", kind: .primary, fullWidth: true) { onStart(routine) }
                .disabled(routine.sets.isEmpty)
                .opacity(routine.sets.isEmpty ? 0.45 : 1)
        }
        .sheet(isPresented: $showPicker) {
            ExercisePickerSheet { names in
                routine.sets += StrengthSet.starter(names, history: routine.sets, weight: unit.starter)
            }
        }
    }

    /// One exercise: its set table, with the tapped set's sliders opening beneath it.
    private func block(_ run: Range<Int>) -> some View {
        NoopCard(padding: 14) {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text(verbatim: routine.sets[run.lowerBound].exercise)
                        .font(StrandFont.headline).foregroundStyle(StrandPalette.textPrimary)
                    Spacer()
                    textButton("Remove") { open = nil; routine.sets.removeSubrange(run) }
                }
                setHeader
                ForEach(Array(run), id: \.self) { i in
                    Button { open = open == i ? nil : i } label: {
                        setRow(i - run.lowerBound + 1, routine.sets[i], unit: unit.label,
                               color: open == i ? StrandPalette.accent : StrandPalette.textPrimary)
                            .padding(.vertical, 4)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint("Edit this set")
                    if open == i {
                        SetSliders(set: set(at: i), unit: unit)
                        if run.count > 1 {
                            textButton("Remove set") { open = nil; routine.sets.remove(at: i) }
                        }
                    }
                }
                textButton("Add set") {
                    routine.sets.insert(routine.sets[run.upperBound - 1], at: run.upperBound)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    /// A binding that survives the set being removed while its sliders are still on screen.
    private func set(at i: Int) -> Binding<StrengthSet> {
        Binding(get: { routine.sets.indices.contains(i) ? routine.sets[i] : StrengthSet(exercise: "", reps: 1, weight: 0) },
                set: { if routine.sets.indices.contains(i) { routine.sets[i] = $0 } })
    }

    private func textButton(_ title: LocalizedStringKey, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(StrandFont.footnote).foregroundStyle(StrandPalette.textSecondary)
                .frame(minHeight: 28)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
