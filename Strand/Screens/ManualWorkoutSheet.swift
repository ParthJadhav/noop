import SwiftUI
import StrandDesign
import WhoopStore

// MARK: - Manual workout sheet
//
// Add a workout you tracked elsewhere, or edit one you already logged. Five inputs — activity,
// start, duration, average HR, calories — validated by WorkoutSource.buildManualRow (the same
// honest-row rules the engine uses). On save the caller persists it under the strap source via
// Repository.saveManualWorkout. Captured-but-unexposed fields (maxHr / strain / zones) on an edited
// row are carried over by WorkoutSource.preservingCaptured so editing a live-tracked session's
// sport/duration never silently wipes its real strain.
//
// `editing` is non-nil when editing an existing row (its values pre-fill the form and it is passed
// as `replacing:` so a changed natural key deletes the old row). nil = a fresh add.

struct ManualWorkoutSheet: View {
    /// The row being edited, or nil for a new manual workout.
    let editing: WorkoutRow?
    /// Recent sport names for the top of the activity list.
    let recents: [String]
    /// Called with the validated row (and the original, when editing) once the user taps Save.
    let onSave: (_ row: WorkoutRow, _ replacing: WorkoutRow?) -> Void

    @Environment(\.dismiss) private var dismiss

    @State private var sport: String
    @State private var start: Date
    @State private var durationMin: Int
    @State private var avgHrText: String
    @State private var kcalText: String

    /// Focus for the numeric (Avg HR / Calories) fields so the keyboard Done button can resign them —
    /// the decimal pad has no return key. iOS-only effect; the enum keeps both platforms compiling.
    private enum NumberField: Hashable { case avgHr, calories }
    @FocusState private var focusedField: NumberField?

    @State private var showActivities = false
    /// The duration slider's range, fixed when the sheet opens so it doesn't move under the finger.
    private let durationRange: ClosedRange<Int>

    init(editing: WorkoutRow? = nil, recents: [String] = [],
         onSave: @escaping (_ row: WorkoutRow, _ replacing: WorkoutRow?) -> Void) {
        self.editing = editing
        self.recents = recents
        self.onSave = onSave
        // Pre-fill from the edited row (display "detected" as "Activity" so a re-label starts clean).
        let e = editing
        // Seeds the LOCALE-STABLE editable form, not the localized display: the field's content is
        // persisted verbatim on save, and a translated word would split cross-source dedup per language.
        _sport = State(initialValue: e.map { WorkoutSource.editableSport($0.sport) } ?? "")
        _start = State(initialValue: e.map { Date(timeIntervalSince1970: TimeInterval($0.startTs)) } ?? Date())
        let minutes = e.map { max(1, Int((($0.durationS ?? Double($0.endTs - $0.startTs)) / 60).rounded())) } ?? 45
        _durationMin = State(initialValue: minutes)
        durationRange = min(5, minutes)...max(240, minutes)
        _avgHrText = State(initialValue: e?.avgHr.map(String.init) ?? "")
        _kcalText = State(initialValue: e?.energyKcal.map { String(Int($0.rounded())) } ?? "")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space5) {
            header
            VStack(alignment: .leading, spacing: NoopMetrics.space4) {
                field(String(localized: "Activity")) {
                    Button { showActivities = true } label: {
                        SkinRow(value: sport.isEmpty ? String(localized: "Choose activity") : sport,
                                muted: sport.isEmpty, chevron: true)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Activity")
                    .accessibilityValue(sport)
                }
                field(String(localized: "Start")) { startPickers }
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("Duration").strandOverline()
                        Spacer()
                        Text(durationLabel)
                            .font(StrandFont.bodyNumber)
                            .foregroundStyle(StrandPalette.textPrimary)
                    }
                    SkinSlider(value: $durationMin, in: durationRange, step: 5, tint: StrandPalette.accent)
                        .accessibilityLabel("Duration in minutes")
                        .accessibilityValue(durationLabel)
                }
                HStack(spacing: 14) {
                    field(String(localized: "Avg HR")) {
                        numberInput(String(localized: "optional"), text: $avgHrText, unit: "bpm", field: .avgHr)
                            .accessibilityLabel("Average heart rate in beats per minute, optional")
                    }
                    field(String(localized: "Calories")) {
                        numberInput(String(localized: "optional"), text: $kcalText, unit: "kcal", field: .calories)
                            .accessibilityLabel("Calories in kilocalories, optional")
                    }
                }
            }
            if let validationNote { noteRow(validationNote) }
            if avgHrEditedNote { noteRow(String(localized: "Avg HR is shown as typed. The HR graph, zones and Effort stay from the recorded session.")) }
            footer
        }
        .padding(NoopMetrics.space6)
        // A fixed 420pt is right for the free-floating macOS sheet, but on iPhone it's wider than
        // the screen, so the Avg HR/Calories row, the Start DatePicker and the footer ran off the
        // right edge (#185, same fix as WhatsNewView/ScoringGuideView). iOS fills the presented
        // sheet's width and sizes to content height instead.
        #if os(macOS)
        .frame(width: 420)
        #else
        .padding(.top, NoopMetrics.space2)   // clear the grabber
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        // Full height: at .medium the form was taller than the sheet and its title slid under the grabber.
        .noopSheetPresentation(largeFirst: true)
        #endif
        .background(SkinBackdrop())
        // Lets the user dismiss the decimal pad (which has no return key) and reach Cancel/Add. No-op on macOS.
        .keyboardDoneToolbar($focusedField)
        .sheet(isPresented: $showActivities) {
            // Free text stays possible: an unlisted sport saves exactly as typed (#519).
            ActivityPicker(selected: sport, recents: recents, allowCustom: true) { sport = $0 }
        }
    }

    // MARK: - Start date and time

    @ViewBuilder private var startPickers: some View {
        #if os(iOS)
        HStack(spacing: 10) {
            whenTile(start.formatted(.dateTime.weekday(.abbreviated).month(.abbreviated).day()), .date)
                .accessibilityLabel("Start date")
            whenTile(start.formatted(date: .omitted, time: .shortened), .hourAndMinute)
                .accessibilityLabel("Start time")
        }
        #else
        DatePicker("", selection: $start, in: ...Date(), displayedComponents: [.date, .hourAndMinute])
            .labelsHidden()
            .accessibilityLabel("Start date and time")
        #endif
    }

    #if os(iOS)
    /// A date or time on one of our tiles. The system picker lies over it, invisible, and takes the tap,
    /// so choosing still opens the native calendar or time wheel.
    private func whenTile(_ text: String, _ parts: DatePickerComponents) -> some View {
        Text(verbatim: text)
            .font(StrandFont.bodyNumber)
            .foregroundStyle(StrandPalette.textPrimary)
            .padding(.horizontal, 14).padding(.vertical, 13)
            .frame(maxWidth: .infinity, alignment: .leading)
            .frostedCardSurface(cornerRadius: 14)
            .overlay {
                DatePicker("", selection: $start, in: ...Date(), displayedComponents: parts)
                    .labelsHidden()
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .colorMultiply(.clear)
            }
    }
    #endif

    // MARK: - Sections

    private var header: some View {
        HStack(alignment: .top, spacing: 12) {
            // A small Effort-world glyph so the sheet reads as part of the workouts (amber) world.
            Image(systemName: "figure.run")
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(StrandPalette.effortColor)
                .frame(width: 30, height: 30)
                .background(StrandPalette.effortColor.opacity(0.14), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(editing == nil ? "Add Workout" : "Edit Workout")
                    .font(StrandFont.title2)
                    .foregroundStyle(StrandPalette.textPrimary)
                Text(editing == nil
                     ? "Log a session you tracked elsewhere."
                     : "Adjust this session's details.")
                    .font(StrandFont.subhead)
                    .foregroundStyle(StrandPalette.textSecondary)
            }
            Spacer(minLength: 0)
        }
    }

    private var footer: some View {
        HStack(spacing: NoopMetrics.space3) {
            NoopButton("Cancel", kind: .tertiary) { dismiss() }
            Spacer()
            NoopButton(editing == nil ? "Add" : "Save", systemImage: "checkmark", kind: .primary) {
                save()
            }
            .disabled(builtRow == nil)
            .accessibilityLabel(editing == nil ? "Add workout" : "Save workout")
        }
    }

    private func field<Content: View>(_ label: String, @ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).strandOverline()
            content()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func numberInput(_ placeholder: String, text: Binding<String>, unit: String, field: NumberField) -> some View {
        HStack(spacing: 6) {
            TextField(placeholder, text: text)
                .textFieldStyle(.plain)
                .font(StrandFont.bodyNumber)
                .foregroundStyle(StrandPalette.textPrimary)
                // Numeric entry → decimal pad on iOS (digits + "."), not the QWERTY default; no-op on macOS.
                .numericKeyboard()
                .focused($focusedField, equals: field)
            Text(unit).font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
        }
        .padding(.horizontal, 14).padding(.vertical, 13)
        // Fill the field column so the Avg HR / Calories boxes share an identical width — left to
        // their intrinsic size the two boxes rendered unequal (the "bpm"/"kcal" units differ in
        // length), so the side-by-side row read as lopsided (#234).
        .frame(maxWidth: .infinity)
        .frostedCardSurface(cornerRadius: 14)
    }

    private func noteRow(_ text: String) -> some View {
        Text(text)
            .font(StrandFont.footnote)
            .foregroundStyle(StrandPalette.statusWarning)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityLabel(text)
    }

    // MARK: - Validation / build

    private var inputShape: RoundedRectangle { RoundedRectangle(cornerRadius: 10, style: .continuous) }

    private var durationLabel: String {
        let h = durationMin / 60, m = durationMin % 60
        if h > 0 && m > 0 { return "\(h)h \(m)m" }
        if h > 0 { return "\(h)h" }
        return "\(m)m"
    }

    /// Parsed avg-HR — nil for blank, an out-of-band sentinel handled by buildManualRow otherwise.
    private var avgHr: Int? { Int(avgHrText.trimmingCharacters(in: .whitespaces)) }
    private var kcal: Double? { Double(kcalText.trimmingCharacters(in: .whitespaces)) }

    /// The validated row, or nil when the inputs can't make an honest one (drives the disabled Save +
    /// the inline note). Built through the same WorkoutSource.buildManualRow the engine trusts.
    private var builtRow: WorkoutRow? {
        // A typed-but-unparseable number is invalid (e.g. "abc" in Avg HR) — guard before building.
        if !avgHrText.trimmingCharacters(in: .whitespaces).isEmpty && avgHr == nil { return nil }
        if !kcalText.trimmingCharacters(in: .whitespaces).isEmpty && kcal == nil { return nil }
        guard let base = WorkoutSource.buildManualRow(start: start, durationMin: durationMin,
                                                      sport: sport, avgHr: avgHr, energyKcal: kcal)
        else { return nil }
        // Carry over captured-but-unexposed fields when editing an existing strap session.
        return WorkoutSource.preservingCaptured(base, from: editing)
    }

    /// #18: true when this edit changes the Avg HR on a row that carries CAPTURED strain/zones from a
    /// recorded session. preservingCaptured keeps the old strain/zonesJSON verbatim, so a typed Avg HR is
    /// saved while the HR graph, zones and Effort stay from the recording. That mismatch is silent, so we
    /// surface a one-line note. We do NOT re-score from a single number (that would fabricate a strain),
    /// this is purely an honest disclosure. nil for a fresh add, or when nothing captured would go stale.
    private var avgHrEditedNote: Bool {
        guard let editing, let built = builtRow else { return false }
        let captured = editing.strain != nil || editing.zonesJSON != nil
        return captured && built.avgHr != editing.avgHr
    }

    private var validationNote: String? {
        guard builtRow == nil else { return nil }
        // No activity yet: the row already says "Choose activity" and Add is disabled, so no warning.
        if sport.trimmingCharacters(in: .whitespaces).isEmpty { return nil }
        if start > Date() { return String(localized: "Start can't be in the future.") }
        if !avgHrText.trimmingCharacters(in: .whitespaces).isEmpty, avgHr == nil || !(25...250).contains(avgHr ?? -1) {
            return String(localized: "Average HR must be 25-250 bpm.")
        }
        if !kcalText.trimmingCharacters(in: .whitespaces).isEmpty, kcal == nil || (kcal ?? -1) < 0 || (kcal ?? 0) > 20_000 {
            return String(localized: "Calories must be 0-20,000.")
        }
        return String(localized: "Check the values and try again.")
    }

    private func save() {
        guard let row = builtRow else { return }
        onSave(row, editing)
        dismiss()
    }
}

// MARK: - Live workout start picker
//
// The Apple-side entry point for LIVE tracking, mirroring Android's StartWorkoutSheet (WorkoutStart.kt):
// pick a named sport from the shared WorkoutCatalog, then begin the session. Brings the iOS/macOS live
// tracker to parity with Android, which has had a named-sport picker on Start since #115 — previously
// the Apple "Start workout" buttons called `startWorkout()` with no sport and every live session saved
// as the generic "Workout". A host presents this and forwards the chosen name to
// `AppModel.startWorkout(sport:)`. Free-text isn't offered here (a live start is a quick tap from a
// fixed list); an unusual sport can still be set afterwards via the manual edit sheet's free-text field.

struct StartWorkoutSheet: View {
    /// Called with the chosen sport name once the user taps the action button. The host wires this to
    /// `model.startWorkout(sport:)` (and presents the live workout view) by default, or (#64) to name a
    /// merged session when the title/action are overridden.
    let onStart: (_ sport: String) -> Void

    /// #64: heading + explainer + action-verb overrides so this picker doubles as the "name the merged
    /// session" prompt. Defaults keep the "Start a workout" behaviour byte-identical.
    private let heading: String
    private let explainer: String
    private let actionVerb: String

    init(title: String? = nil, subtitle: String? = nil, actionVerb: String? = nil,
         onStart: @escaping (_ sport: String) -> Void) {
        self.onStart = onStart
        self.heading = title ?? String(localized: "Start a workout")
        self.explainer = subtitle
            ?? String(localized: "Pick a sport. NOOP records HR, peak, average and effort from the live feed.")
        self.actionVerb = actionVerb ?? String(localized: "Start")
    }

    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var selected = WorkoutCatalog.defaultSportName

    private var filtered: [WorkoutCatalog.Sport] { WorkoutCatalog.matching(query) }
    private var inputShape: RoundedRectangle { RoundedRectangle(cornerRadius: 10, style: .continuous) }

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space4) {
            HStack(alignment: .top, spacing: NoopMetrics.space3) {
                Image(systemName: "figure.run")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(StrandPalette.effortColor)
                    .frame(width: 30, height: 30)
                    .background(StrandPalette.effortColor.opacity(0.14),
                                in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(heading)
                        .font(StrandFont.title2)
                        .foregroundStyle(StrandPalette.textPrimary)
                    Text(explainer)
                        .font(StrandFont.subhead)
                        .foregroundStyle(StrandPalette.textSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }

            TextField("Search sport", text: $query)
                .textFieldStyle(.plain)
                .font(StrandFont.body)
                .foregroundStyle(StrandPalette.textPrimary)
                .padding(.horizontal, 12).padding(.vertical, 9)
                .background(StrandPalette.surfaceInset, in: inputShape)
                .overlay(inputShape.strokeBorder(StrandPalette.hairline, lineWidth: 1))
                .accessibilityLabel("Search sport")

            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(filtered) { sp in
                        Button {
                            selected = sp.name
                        } label: {
                            HStack(spacing: 6) {
                                Text(sp.name)
                                    .font(StrandFont.body)
                                    .foregroundStyle(sp.name == selected
                                                     ? StrandPalette.accent : StrandPalette.textPrimary)
                                if sp.isDistanceSport {
                                    Text("· GPS")
                                        .font(StrandFont.footnote)
                                        .foregroundStyle(StrandPalette.textTertiary)
                                }
                                Spacer(minLength: 0)
                            }
                            .contentShape(Rectangle())
                            .padding(.horizontal, 12).padding(.vertical, 9)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Pick \(sp.name)")
                        .accessibilityAddTraits(sp.name == selected ? [.isSelected] : [])
                    }
                }
            }
            .frame(maxHeight: 240)
            .background(StrandPalette.surfaceInset, in: inputShape)
            .overlay(inputShape.strokeBorder(StrandPalette.hairline, lineWidth: 1))

            HStack(spacing: NoopMetrics.space3) {
                NoopButton("Cancel", kind: .tertiary) { dismiss() }
                Spacer()
                NoopButton("\(actionVerb) \(selected)", systemImage: "figure.run", kind: .primary) {
                    onStart(selected)
                    dismiss()
                }
                .accessibilityLabel("\(actionVerb) \(selected)")
            }
        }
        .padding(NoopMetrics.space6)
        #if os(macOS)
        .frame(width: 420)
        #else
        .frame(maxWidth: .infinity)
        .noopSheetPresentation(largeFirst: false)
        #endif
        .background(StrandPalette.surfaceOverlay)
    }
}

#if DEBUG
#Preview("Add") {
    ManualWorkoutSheet { _, _ in }
        .preferredColorScheme(.dark)
}

#Preview("Edit") {
    ManualWorkoutSheet(editing: WorkoutRow(
        startTs: Int(Date().timeIntervalSince1970) - 3600, endTs: Int(Date().timeIntervalSince1970),
        sport: "Running", source: "manual", durationS: 3600, energyKcal: 540,
        avgHr: 148, maxHr: 172, strain: 12.4, distanceM: nil, zonesJSON: nil, notes: nil)) { _, _ in }
        .preferredColorScheme(.dark)
}

#Preview("Start") {
    StartWorkoutSheet { _ in }
        .preferredColorScheme(.dark)
}
#endif

// MARK: - Start Activity (WHOOP-style entry: + button, pre-session screen, countdown)
//
// Shape taken from WHOOP's Android app 5.483.0 (string resources + class names, read statically): a
// floating + button that fans out START ACTIVITY / STRENGTH TRAINER / ADD ACTIVITY, a pre-session screen
// (live heart rate, selected activity, GPS), a 3-2-1 countdown, then the live screen. The structure is
// borrowed; colours, type and icons are NOOP's own.

/// What the Start Activity sheet was opened for.
struct StartActivityRequest: Identifiable {
    let id = UUID()
    /// True opens the Strength Trainer's workout library instead of the pre-session screen.
    var strengthTrainer = false
}

/// One tile row: an optional label, its value, and a chevron when the row opens something.
struct SkinRow: View {
    var label: LocalizedStringKey?
    let value: String
    var muted = false
    var chevron = false

    var body: some View {
        HStack(spacing: 8) {
            if let label {
                Text(label).font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
                Spacer(minLength: 8)
            }
            Text(verbatim: value)   // a stored sport label or a formatted value, never a UI literal
                .font(StrandFont.body)
                .foregroundStyle(muted ? StrandPalette.textTertiary : StrandPalette.textPrimary)
                .lineLimit(1)
            if label == nil { Spacer(minLength: 8) }
            if chevron {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(StrandPalette.textTertiary)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 13)
        .frostedCardSurface(cornerRadius: 14)
        .contentShape(Rectangle())
    }
}

/// Choose an activity: the recent ones first, then the whole catalogue, with search. Tapping a row picks it.
struct ActivityPicker: View {
    let selected: String
    var recents: [String] = []
    /// Offer what was typed as an activity of its own when the catalogue has no such name.
    var allowCustom = false
    let onPick: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var query = ""

    private var typed: String { query.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space4) {
            Text("Activities")
                .font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
            TextField("Search for activities", text: $query)
                .textFieldStyle(SkinFieldStyle())
                .accessibilityLabel("Search for activities")
            ScrollView {
                // Not lazy: a lazy stack dropped a catalogue row whose sport was also listed under recents.
                VStack(alignment: .leading, spacing: 0) {
                    if typed.isEmpty {
                        if !recents.isEmpty {
                            section("Most recent")
                            ForEach(recents, id: \.self) { row($0) }
                        }
                        section("All activities")
                    } else if allowCustom, WorkoutCatalog.sport(named: typed) == nil {
                        row(typed, caption: String(localized: "Use as typed"))
                    }
                    ForEach(WorkoutCatalog.matching(query)) { sport in
                        row(sport.name, caption: sport.isDistanceSport ? "GPS" : nil)
                    }
                }
            }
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

    private func section(_ title: LocalizedStringKey) -> some View {
        Text(title).strandOverline()
            .padding(.top, 14).padding(.bottom, 4)
    }

    private func row(_ name: String, caption: String? = nil) -> some View {
        Button { onPick(name); dismiss() } label: {
            HStack(spacing: 8) {
                Text(verbatim: name)
                    .font(StrandFont.body).foregroundStyle(StrandPalette.textPrimary)
                if let caption {
                    Text(verbatim: caption)
                        .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
                }
                Spacer(minLength: 0)
                if name == selected {
                    Image(systemName: "checkmark")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(StrandPalette.accent)
                }
            }
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(name == selected ? [.isSelected] : [])
    }
}

/// The floating + on Today. Its own view so Today doesn't observe `AppModel` (which publishes ~1 Hz).
struct ActivityFab: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var repo: Repository

    /// Recent sport names, newest first, for the top of the activity list.
    let recents: [String]

    @State private var open = false
    @State private var request: StartActivityRequest?
    @State private var showAdd = false

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            // Scrim and actions stay in the tree and fade: inserting them on open left the first tap on
            // an action unhandled.
            Color.black.opacity(open ? 0.6 : 0)
                .ignoresSafeArea()
                .onTapGesture { toggle() }
                .allowsHitTesting(open)
                .accessibilityHidden(true)
            VStack(alignment: .trailing, spacing: 14) {
                Group {
                    action("ADD ACTIVITY", "square.and.pencil") { showAdd = true }
                    action("STRENGTH TRAINER", "dumbbell.fill") { request = .init(strengthTrainer: true) }
                    action("START ACTIVITY", "figure.run") { request = .init() }
                }
                .opacity(open ? 1 : 0)
                .offset(y: open ? 0 : 20)
                .allowsHitTesting(open)
                .accessibilityHidden(!open)
                Button {
                    // A workout already recording: the button is the way back into it.
                    if model.activeWorkout != nil { request = .init() } else { toggle() }
                } label: {
                    Image(systemName: model.activeWorkout != nil ? "waveform.path.ecg" : "plus")
                        .font(.system(size: 24, weight: .semibold))
                        .rotationEffect(.degrees(open ? 45 : 0))
                        .foregroundStyle(StrandPalette.goldDeepText)
                        .frame(width: 56, height: 56)
                        .background(Circle().fill(StrandPalette.accent))
                        .shadow(color: .black.opacity(0.35), radius: 8, y: 4)
                }
                .buttonStyle(LiquidPressStyle())
                .accessibilityLabel(model.activeWorkout != nil ? "Open the workout in progress"
                                    : open ? "Close" : "Start or add an activity")
            }
            .padding(.trailing, 18)
            #if os(iOS)
            .padding(.bottom, 96)   // clear the floating tab bar
            #else
            .padding(.bottom, 24)
            #endif
        }
        .sheet(item: $request) { req in
            StartActivityView(strengthTrainer: req.strengthTrainer, recents: recents) { request = nil }
                #if os(iOS)
                .noopSheetPresentation(largeFirst: true)
                #else
                .frame(minWidth: 480, minHeight: 680)
                #endif
        }
        .sheet(isPresented: $showAdd) {
            ManualWorkoutSheet(recents: recents) { row, replacing in
                Task {
                    await repo.saveManualWorkout(row, replacing: replacing)
                    await model.intelligence.analyzeRecent()   // score it from the strap's HR now
                }
            }
        }
    }

    private func toggle() {
        withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { open.toggle() }
    }

    private func action(_ title: LocalizedStringKey, _ icon: String, _ run: @escaping () -> Void) -> some View {
        Button { toggle(); run() } label: {
            HStack(spacing: 12) {
                Text(title)
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textPrimary)
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(StrandPalette.textPrimary)
                    .frame(width: 40, height: 40)
                    .background(Circle().fill(StrandPalette.surfaceRaised)
                        .overlay(Circle().strokeBorder(StrandPalette.hairline, lineWidth: 1)))
            }
            .padding(.trailing, 8)
        }
        .buttonStyle(LiquidPressStyle())
    }
}

/// The Start Activity sheet: the pre-session screen (or the Strength Trainer's library), the countdown,
/// then the live workout once it starts. One sheet for the whole flow; swipe it down to leave.
struct StartActivityView: View {
    @EnvironmentObject private var model: AppModel
    let strengthTrainer: Bool
    let recents: [String]
    let onClose: () -> Void

    @State private var sport: String
    /// The Strength Trainer workout about to start (empty for every other activity).
    @State private var plan: [StrengthSet] = []
    @State private var showActivities = false
    /// 3, 2, 1 while counting down; nil otherwise.
    @State private var countdown: Int?

    private static let lastSportKey = "startActivity.lastSport"

    init(strengthTrainer: Bool, recents: [String], onClose: @escaping () -> Void) {
        self.strengthTrainer = strengthTrainer
        self.recents = recents
        self.onClose = onClose
        _sport = State(initialValue: UserDefaults.standard.string(forKey: Self.lastSportKey)
            ?? WorkoutCatalog.defaultSportName)
    }

    var body: some View {
        Group {
            if model.activeWorkout != nil {
                LiveWorkoutView(onClose: onClose)
                    .environmentObject(model.live)
            } else if strengthTrainer {
                StrengthLibraryView { sets in
                    plan = sets
                    sport = "Strength"
                    countdown = 3
                }
            } else {
                preSession
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(SkinBackdrop())
        .overlay { if let n = countdown { countdownOverlay(n) } }
        .interactiveDismissDisabled(countdown != nil)
        .task(id: countdown) {
            guard let n = countdown else { return }
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard !Task.isCancelled else { return }
            if n > 1 { countdown = n - 1 } else { begin() }
        }
    }

    private var preSession: some View {
        VStack(spacing: NoopMetrics.space4) {
            Text("START ACTIVITY")
                .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                .foregroundStyle(StrandPalette.textSecondary)
            Spacer(minLength: 0)
            HeartDial()
                .frame(maxWidth: 260, maxHeight: 260)
            Text("Waiting for heart rate. You can still start.")
                .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
                .opacity(model.bpm == nil ? 1 : 0)
            Spacer(minLength: 0)
            Button { showActivities = true } label: {
                SkinRow(label: "Activity", value: sport, chevron: true)
            }
            .buttonStyle(.plain)
            .accessibilityHint("Choose a different activity")
            // GPS follows the activity: on for route sports, off otherwise.
            SkinRow(label: "GPS",
                    value: WorkoutCatalog.sport(named: sport)?.isDistanceSport == true
                        ? String(localized: "On for this activity") : String(localized: "Off"))
                .accessibilityElement(children: .combine)
            Button { countdown = 3 } label: {
                Text("START")
                    .font(StrandFont.title2).tracking(2)
                    .foregroundStyle(StrandPalette.goldDeepText)
                    .frame(maxWidth: .infinity).frame(height: 60)
                    .background(Capsule().fill(StrandPalette.accent))
            }
            .buttonStyle(LiquidPressStyle())
            .accessibilityLabel("Start \(sport)")
        }
        .screenPadding()
        .padding(.top, NoopMetrics.space6)
        .padding(.bottom, NoopMetrics.space4)
        // Live HR on the pre-session screen needs the realtime stream armed (ref-counted in AppModel).
        .onAppear { model.startRealtimeHR() }
        .onDisappear { model.stopRealtimeHR() }
        .sheet(isPresented: $showActivities) {
            ActivityPicker(selected: sport, recents: recents) { sport = $0 }
        }
    }

    /// The 3-2-1. Tap anywhere to skip it and start now.
    private func countdownOverlay(_ n: Int) -> some View {
        ZStack {
            SkinBackdrop()
            VStack(spacing: NoopMetrics.space4) {
                Text(verbatim: "\(n)")
                    .font(StrandFont.rounded(160, weight: .semibold))
                    .foregroundStyle(StrandPalette.textPrimary)
                    .id(n)
                    .transition(.scale(scale: 1.4).combined(with: .opacity))
                Text("Tap to skip")
                    .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
            }
            .animation(.easeOut(duration: 0.25), value: n)
        }
        .contentShape(Rectangle())
        .onTapGesture { begin() }
        .accessibilityLabel("Starting in \(n). Tap to start now.")
    }

    private func begin() {
        countdown = nil
        if !strengthTrainer { UserDefaults.standard.set(sport, forKey: Self.lastSportKey) }
        model.startWorkout(sport: sport, plan: plan)   // body swaps to the live screen
    }
}
