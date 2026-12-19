import SwiftUI
import StrandDesign

// MARK: - WatchGlanceView — the watch app's single primary screen
//
// The phone's light bento look on the watch's dark sheet: the three pastel score tiles (Charge / Effort /
// Rest) with their numbers in SF-Rounded, each honouring confidence (a calibrating score shows a dash plus a small
// "cal" marker, NEVER a fabricated number), a live heart-rate readout from the watch's own sensor, and a
// one-line sleep summary. When nothing has synced yet we show a friendly "open NOOP on your iPhone" state,
// and we always label the scores with the snapshot's age ("as of 2h ago") rather than implying they are live.
struct WatchGlanceView: View {
    @EnvironmentObject private var store: WatchScoreStore
    @EnvironmentObject private var liveHR: WatchLiveHR

    var body: some View {
        // The glance is page 1 of the watch app's swipeable page deck (WatchRootView): just the synced
        // scores, sized to ONE screen with no scrolling. Breathe / Workout / Intervals are their OWN pages
        // a swipe away, so the glance no longer pushes or links anywhere. The phone is the brain for the
        // SCORES here; the active features run on the watch's own sensors + haptics on their pages.
        Group {
            if let snap = store.snapshot {
                glance(snap)
            } else {
                emptyState
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(StrandPalette.surfaceBase.ignoresSafeArea())
        .onAppear { liveHR.start() }
        .onDisappear { liveHR.stop() }
    }

    // MARK: Synced state

    @ViewBuilder
    private func glance(_ snap: WatchScoreSnapshot) -> some View {
        // One staleness decision for the whole glance: when the snapshot has aged out (per the shared
        // contract) we force every ring into its empty-track + dash branch so an arbitrarily old
        // snapshot never shows live-looking numbers. The honest recency line below says how old it is.
        let stale = snap.isStale()
        VStack(spacing: 12) {
            // The three score tiles, as on the phone. Each renders a number only when the phone earned one
            // AND it is still current; a calibrating OR stale score is a dash with a small "cal" marker so
            // we never show a value we did not compute or one that is no longer current.
            HStack(spacing: 6) {
                // The labels ride a plain String property into ScoreTile, so they must be wrapped HERE;
                // a bare literal would bypass the string catalog entirely.
                ScoreTile(label: String(localized: "Charge"), value: snap.charge,
                          calibrating: snap.chargeCalibrating || stale,
                          color: StrandPalette.chargeColor,
                          fill: StrandPalette.chargeTile, ink: StrandPalette.chargeTileInk)
                ScoreTile(label: String(localized: "Effort"), value: snap.effort,
                          calibrating: snap.effortCalibrating || stale,
                          color: StrandPalette.effortColor,
                          fill: StrandPalette.effortTile, ink: StrandPalette.effortTileInk)
                ScoreTile(label: String(localized: "Rest"), value: snap.rest,
                          calibrating: snap.restCalibrating || stale,
                          color: StrandPalette.restColor,
                          fill: StrandPalette.restTile, ink: StrandPalette.restTileInk)
            }
            .frame(maxWidth: .infinity)

            heartRate
            // A stale snapshot's sleep line is also out of date, so drop it rather than imply it is today's.
            if !stale { sleepLine(snap.sleepSummary) }
            asOf(snap)
        }
        .padding(.horizontal, 4)
        .padding(.vertical, 8)
    }

    /// Live heart rate from the watch's own sensor. Honest about denial: "HR unavailable" when HealthKit
    /// access was refused, a dash until the first sample lands, then the live BPM.
    private var heartRate: some View {
        HStack(spacing: 6) {
            Image(systemName: "heart.fill")
                .font(.system(size: 13))
                .foregroundStyle(StrandPalette.statusCritical)
            if liveHR.denied {
                Text("HR unavailable")
                    .font(StrandFont.caption)
                    .foregroundStyle(StrandPalette.textTertiary)
            } else {
                Text(liveHR.bpm.map(String.init) ?? "—")
                    .font(StrandFont.rounded(20, weight: .semibold))
                    .foregroundStyle(StrandPalette.textPrimary)
                    .monospacedDigit()
                Text("bpm")
                    .font(StrandFont.caption)
                    .foregroundStyle(StrandPalette.textTertiary)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 6)
        .background(StrandPalette.surfaceRaised, in: RoundedRectangle(cornerRadius: 12))
    }

    /// One-line sleep summary straight from the phone (e.g. "7h 12m · 81% Rest"). Empty string = skip it.
    @ViewBuilder
    private func sleepLine(_ summary: String) -> some View {
        if !summary.isEmpty {
            HStack(spacing: 6) {
                Image(systemName: "bed.double.fill")
                    .font(.system(size: 11))
                    .foregroundStyle(StrandPalette.restColor)
                Text(summary)
                    .font(StrandFont.caption)
                    .foregroundStyle(StrandPalette.textSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            .frame(maxWidth: .infinity)
        }
    }

    /// The honesty line: how recent the synced scores are, straight from the shared contract so the
    /// glance and the complication phrase it identically ("Today" / "Yesterday" / "2h ago"). When the
    /// snapshot is stale the rings above are already dashes, and this line carries the recency.
    private func asOf(_ snap: WatchScoreSnapshot) -> some View {
        let fresh = snap.freshnessText()
        return Text(snap.isStale() ? String(localized: "stale · \(fresh)") : String(localized: "as of \(fresh)"))
            .font(StrandFont.footnote)
            .foregroundStyle(StrandPalette.textTertiary)
            .frame(maxWidth: .infinity)
    }

    // MARK: Empty state

    private var emptyState: some View {
        VStack(spacing: 10) {
            Image(systemName: "iphone.gen3")
                .font(.system(size: 28))
                .foregroundStyle(StrandPalette.textTertiary)
            Text("Open NOOP on your iPhone to sync")
                .font(StrandFont.subhead)
                .foregroundStyle(StrandPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity, minHeight: 140)
        .padding(.horizontal, 12)
    }

    // Snapshot recency now comes from the shared contract (`freshnessText` / `isStale` on
    // WatchScoreSnapshot) so the glance and the complication never drift apart. The old local
    // ageString helper was retired with that move.
}

// MARK: - ScoreTile — one pastel score tile scaled for the wrist
//
// The phone's Today tile in small: the label on top, the number big, a thin bar filled to the score in the
// score's colour. A calibrating score shows a dash and a small "cal" marker over an empty bar, never a
// fabricated number.
private struct ScoreTile: View {
    let label: String
    let value: Double?
    let calibrating: Bool
    let color: Color
    let fill: Color
    let ink: Color

    var body: some View {
        let earned = value.flatMap { calibrating ? nil : $0 }
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(StrandFont.overlineScaled(8))
                .tracking(0.5)
                .textCase(.uppercase)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            HStack(alignment: .firstTextBaseline, spacing: 2) {
                Text(earned.map { "\(Int($0.rounded()))" } ?? "—")
                    .font(StrandFont.rounded(22, weight: .bold))
                    .monospacedDigit()
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                if earned == nil {
                    Text("cal")
                        .font(StrandFont.overlineScaled(8))
                        .tracking(0.5)
                        .opacity(0.7)
                }
            }
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(StrandPalette.track)
                    Capsule().fill(color)
                        .frame(width: geo.size.width * min(max((earned ?? 0) / 100, 0), 1))
                }
            }
            .frame(height: 4)
        }
        .foregroundStyle(ink)
        .padding(8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(fill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .accessibilityElement(children: .combine)
    }
}
