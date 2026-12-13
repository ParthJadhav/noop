import SwiftUI
import StrandDesign
import WhoopStore

// MARK: - Manual workout sheet
//
// Add a workout you tracked elsewhere, or edit one you already logged. Five inputs — sport,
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

    /// Whether the Sport text field is being edited — drives whether the catalogue suggestions show
    /// beneath it. The list also stays hidden once the typed text exactly matches a catalogue sport
    /// (a settled choice), so the form isn't permanently half-covered.
    @FocusState private var sportFocused: Bool

    init(editing: WorkoutRow? = nil,
         onSave: @escaping (_ row: WorkoutRow, _ replacing: WorkoutRow?) -> Void) {
        self.editing = editing
        self.onSave = onSave
        // Pre-fill from the edited row (display "detected" as "Activity" so a re-label starts clean).
        let e = editing
        // Seeds the LOCALE-STABLE editable form, not the localized display: the field's content is
        // persisted verbatim on save, and a translated word would split cross-source dedup per language.
        _sport = State(initialValue: e.map { WorkoutSource.editableSport($0.sport) } ?? "")
        _start = State(initialValue: e.map { Date(timeIntervalSince1970: TimeInterval($0.startTs)) } ?? Date())
        _durationMin = State(initialValue: e.map { max(1, Int((($0.durationS ?? Double($0.endTs - $0.startTs)) / 60).rounded())) } ?? 45)
        _avgHrText = State(initialValue: e?.avgHr.map(String.init) ?? "")
        _kcalText = State(initialValue: e?.energyKcal.map { String(Int($0.rounded())) } ?? "")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: NoopMetrics.space5) {
            header
            VStack(alignment: .leading, spacing: NoopMetrics.space4) {
                field(String(localized: "Sport")) {
                    sportPicker
                }
                field(String(localized: "Start")) {
                    DatePicker("", selection: $start, in: ...Date(),
                               displayedComponents: [.date, .hourAndMinute])
                        .labelsHidden()
                        .accessibilityLabel("Start date and time")
                }
                field(String(localized: "Duration")) {
                    HStack(spacing: 12) {
                        Stepper(value: $durationMin, in: 1...(24 * 60), step: 5) {
                            Text(durationLabel)
                                .font(StrandFont.number(16))
                                .foregroundStyle(StrandPalette.effortBright)
                        }
                        .accessibilityLabel("Duration in minutes")
                    }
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
        .frame(maxWidth: .infinity)
        // A short 5-field form → open at .medium with .large a drag away; the grabber also gives the
        // top dismiss affordance the sheet otherwise lacks (only a bottom Cancel).
        .noopSheetPresentation(largeFirst: false)
        #endif
        .background(StrandPalette.surfaceOverlay)
        // Lets the user dismiss the decimal pad (which has no return key) and reach Cancel/Add. No-op on macOS.
        .keyboardDoneToolbar($focusedField)
    }

    // MARK: - Sport picker
    //
    // A searchable PICKER over the shared WorkoutCatalog (the same named-sport list the live tracker
    // uses, incl. Padel) with a free-text FALLBACK: the text field IS the value, so an unusual sport
    // NOOP doesn't enumerate still saves exactly as typed (#519). Typing filters the catalogue
    // beneath the field; tapping a match fills it; the list collapses on a settled / off-catalogue
    // entry so the short form isn't permanently covered. Mirrors Android WorkoutsScreen.SportPickerField.

    /// Suggestions for the current text — the whole catalogue while empty, else a case-insensitive
    /// name filter. Empty list ⇒ a free-typed sport with no match (keeps whatever was typed).
    private var sportSuggestions: [WorkoutCatalog.Sport] { WorkoutCatalog.matching(sport) }

    /// Show the list only while the field is focused, there are matches, and the text isn't already an
    /// exact catalogue name (a settled choice collapses it).
    private var showSportSuggestions: Bool {
        sportFocused && !sportSuggestions.isEmpty && WorkoutCatalog.sport(named: sport) == nil
    }

    private var sportPicker: some View {
        VStack(alignment: .leading, spacing: 6) {
            TextField("e.g. Running", text: $sport)
                .textFieldStyle(.plain)
                .font(StrandFont.body)
                .foregroundStyle(StrandPalette.textPrimary)
                .focused($sportFocused)
                .padding(.horizontal, 12).padding(.vertical, 9)
                .background(StrandPalette.surfaceInset, in: inputShape)
                .overlay(inputShape.strokeBorder(StrandPalette.hairline, lineWidth: 1))
                .accessibilityLabel("Sport")
            if showSportSuggestions {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        ForEach(sportSuggestions) { sp in
                            Button {
                                sport = sp.name
                                sportFocused = false
                            } label: {
                                HStack(spacing: 6) {
                                    Text(sp.name)
                                        .font(StrandFont.body)
                                        .foregroundStyle(StrandPalette.textPrimary)
                                    if sp.isDistanceSport {
                                        Text("· GPS")
                                            .font(StrandFont.footnote)
                                            .foregroundStyle(StrandPalette.textTertiary)
                                    }
                                    Spacer(minLength: 0)
                                }
                                .contentShape(Rectangle())
                                .padding(.horizontal, 12).padding(.vertical, 8)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("Pick \(sp.name)")
                        }
                    }
                }
                .frame(maxHeight: 168)
                .background(StrandPalette.surfaceInset, in: inputShape)
                .overlay(inputShape.strokeBorder(StrandPalette.hairline, lineWidth: 1))
            }
        }
    }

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
        .padding(.horizontal, 12).padding(.vertical, 9)
        // Fill the field column so the Avg HR / Calories boxes share an identical width — left to
        // their intrinsic size the two boxes rendered unequal (the "bpm"/"kcal" units differ in
        // length), so the side-by-side row read as lopsided (#234).
        .frame(maxWidth: .infinity)
        .background(StrandPalette.surfaceInset, in: inputShape)
        .overlay(inputShape.strokeBorder(StrandPalette.hairline, lineWidth: 1))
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
        if sport.trimmingCharacters(in: .whitespaces).isEmpty { return String(localized: "Enter a sport.") }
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
// (selected activity, recents, live heart rate, GPS), a 3-2-1 countdown, then the live screen. The
// structure is borrowed; colours, type and icons are NOOP's own.

/// What the Start Activity cover was opened with (nil sport = last used).
struct StartActivityRequest: Identifiable {
    let id = UUID()
    var sport: String?
}

/// The floating + on Today. Its own view so Today doesn't observe `AppModel` (which publishes ~1 Hz).
struct ActivityFab: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var repo: Repository

    /// Recent sport names, newest first, for the pre-session shortcuts.
    let recents: [String]
    /// Non-nil while Live Sessions (beta) is switched on in Settings.
    let onLiveSession: (() -> Void)?

    @State private var open = false
    @State private var request: StartActivityRequest?
    @State private var showAdd = false

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            if open {
                Color.black.opacity(0.6)
                    .ignoresSafeArea()
                    .onTapGesture { toggle() }
                    .transition(.opacity)
                    .accessibilityHidden(true)
            }
            VStack(alignment: .trailing, spacing: 14) {
                if open {
                    if let onLiveSession {
                        action("LIVE SESSION · BETA", "shield.lefthalf.filled", onLiveSession)
                    }
                    action("ADD ACTIVITY", "square.and.pencil") { showAdd = true }
                    action("STRENGTH TRAINER", "dumbbell.fill") { request = .init(sport: "Strength") }
                    action("START ACTIVITY", "figure.run") { request = .init() }
                }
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
        .startActivityCover(item: $request, recents: recents)
        .sheet(isPresented: $showAdd) {
            ManualWorkoutSheet { row, replacing in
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
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }
}

private extension View {
    /// Full screen on iOS (the workout owns the display), a sheet on macOS.
    @ViewBuilder func startActivityCover(item: Binding<StartActivityRequest?>, recents: [String]) -> some View {
        #if os(iOS)
        self.fullScreenCover(item: item) { req in
            StartActivityView(preset: req.sport, recents: recents) { item.wrappedValue = nil }
        }
        #else
        self.sheet(item: item) { req in
            StartActivityView(preset: req.sport, recents: recents) { item.wrappedValue = nil }
                .frame(minWidth: 480, minHeight: 680)
        }
        #endif
    }
}

/// Pre-session screen, then the live workout once it starts. One cover for the whole flow.
struct StartActivityView: View {
    @EnvironmentObject private var model: AppModel
    let recents: [String]
    let onClose: () -> Void

    @State private var sport: String
    @State private var showPicker = false
    /// 3, 2, 1 while counting down; nil otherwise.
    @State private var countdown: Int?

    private static let lastSportKey = "startActivity.lastSport"

    init(preset: String?, recents: [String], onClose: @escaping () -> Void) {
        self.recents = recents
        self.onClose = onClose
        _sport = State(initialValue: preset
            ?? UserDefaults.standard.string(forKey: Self.lastSportKey)
            ?? WorkoutCatalog.defaultSportName)
    }

    var body: some View {
        if model.activeWorkout != nil {
            LiveWorkoutView(onClose: onClose)
                .environmentObject(model.live)
        } else {
            preSession
        }
    }

    private var preSession: some View {
        VStack(spacing: 0) {
            HStack {
                Button(action: onClose) {
                    Image(systemName: "xmark")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(StrandPalette.textPrimary)
                        .frame(width: 40, height: 40)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
                Spacer()
                Text("Start Activity")
                    .font(StrandFont.subhead).foregroundStyle(StrandPalette.textPrimary)
                Spacer()
                Color.clear.frame(width: 40, height: 40)
            }

            VStack(spacing: NoopMetrics.space3) {
                Text("SELECTED ACTIVITY")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                Button { showPicker = true } label: {
                    HStack(spacing: 8) {
                        Text(verbatim: sport)   // stored sport label, never localised
                            .font(StrandFont.title1).foregroundStyle(StrandPalette.textPrimary)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(StrandPalette.textSecondary)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityHint("Choose a different activity")
                if !recents.isEmpty {
                    HStack(spacing: 8) {
                        ForEach(recents, id: \.self) { name in
                            Button { sport = name } label: {
                                Text(verbatim: name)
                                    .font(StrandFont.footnote)
                                    .foregroundStyle(name == sport ? StrandPalette.goldDeepText : StrandPalette.textSecondary)
                                    .lineLimit(1)
                                    .padding(.horizontal, 12).padding(.vertical, 6)
                                    .background(Capsule().fill(name == sport ? StrandPalette.accent : StrandPalette.surfaceRaised))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(.top, NoopMetrics.space8)

            Spacer()
            VStack(spacing: 2) {
                Text(verbatim: model.bpm.map { "\($0)" } ?? "--")
                    .font(StrandFont.rounded(96, weight: .semibold)).monospacedDigit()
                    .foregroundStyle(StrandPalette.textPrimary)
                Text("BPM")
                    .font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                if model.bpm == nil {
                    Text("Waiting for heart rate. Check your strap is connected and on your wrist. You can still start.")
                        .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
                        .multilineTextAlignment(.center)
                        .padding(.top, NoopMetrics.space3)
                }
            }
            .accessibilityElement(children: .combine)
            Spacer()

            HStack {
                Text("GPS").font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
                Spacer()
                // GPS follows the activity: on for route sports, off otherwise.
                Text(WorkoutCatalog.sport(named: sport)?.isDistanceSport == true ? "On for this activity" : "Off")
                    .font(StrandFont.subhead).foregroundStyle(StrandPalette.textPrimary)
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .frostedCardSurface()
            .padding(.bottom, NoopMetrics.space4)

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
        .padding(.vertical, NoopMetrics.space4)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(SkinBackdrop())
        .overlay { if let n = countdown { countdownOverlay(n) } }
        // Live HR on the pre-session screen needs the realtime stream armed (ref-counted in AppModel).
        .onAppear { model.startRealtimeHR() }
        .onDisappear { model.stopRealtimeHR() }
        .task(id: countdown) {
            guard let n = countdown else { return }
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard !Task.isCancelled else { return }
            if n > 1 { countdown = n - 1 } else { begin() }
        }
        .sheet(isPresented: $showPicker) {
            StartWorkoutSheet(title: String(localized: "Select Activity"),
                              subtitle: String(localized: "Search or pick from the list."),
                              actionVerb: String(localized: "Select")) { sport = $0 }
        }
    }

    /// The 3-2-1. Tap anywhere to skip it and start now.
    private func countdownOverlay(_ n: Int) -> some View {
        ZStack {
            StrandPalette.surfaceOverlay.ignoresSafeArea()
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
        UserDefaults.standard.set(sport, forKey: Self.lastSportKey)
        model.startWorkout(sport: sport)   // body swaps to the live screen
    }
}
