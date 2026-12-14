#if !os(watchOS)
// TrendChart is a Swift Charts view with .onContinuousHover (unavailable on watchOS); the watch
// never shows it, so the whole file is excluded there. iOS/macOS unchanged.
import SwiftUI
import Charts

// MARK: - Trend Chart (§9.4 Trends)
//
// A line/area chart whose line is gradient-stroked by value — reusable for
// recovery / HRV / RHR / strain trends. The gradient defaults to the recovery
// scale (so a recovery-over-time line travels deep-gold → pale-gold by daily
// score), but any gradient + value-range can be supplied — pass the blue sleep
// ramp for sleep, the teal HRV scale for HRV, the amber strain ramp for strain.

/// One point on a trend line.
public struct TrendPoint: Identifiable, Sendable {
    public var date: Date
    public var value: Double

    /// Stable, content-derived identity (one point per date in a series). A random
    /// `UUID()` defeats Swift Charts' diffing — every render re-identifies all marks
    /// and replays the draw animation; keying on the date lets Charts diff by data.
    public var id: Date { date }

    public init(date: Date, value: Double) {
        self.date = date
        self.value = value
    }
}

public struct TrendChart: View {

    public var points: [TrendPoint]
    /// The gradient the line/area is stroked with (defaults to the recovery scale).
    public var gradient: Gradient
    /// The value range mapped onto the gradient (0 → bottom color, max → top color).
    public var valueRange: ClosedRange<Double>
    /// Whether to draw the soft area fill below the line.
    public var showsArea: Bool
    public var height: CGFloat
    /// Whether hovering reveals a crosshair + tooltip for the nearest point.
    public var showsHover: Bool
    /// Formats a point's value for the tooltip's bold line (default: rounded int).
    public var valueFormat: (Double) -> String
    /// Formats a point's date for the tooltip's secondary line.
    public var dateFormat: (Date) -> String
    /// Optional human-readable series name for VoiceOver (e.g. "HRV trend"). When nil the
    /// element falls back to a generic "Trend" label so it's never unlabeled.
    public var accessibilityLabel: String?
    /// When set, draws a glowing "now" end-cap on the most-recent point — IN the chart's own
    /// coordinate space (via the overlay proxy), so it sits exactly on the line. nil = no cap.
    /// (#458: an earlier sibling-overlay cap guessed the plot insets and floated off the line.)
    public var nowCapColor: Color?
    /// Y-axis domain when it should differ from `valueRange` — e.g. an axis fitted to the data
    /// window (with a little headroom) while the gradient stays anchored to the metric's full
    /// scale. nil = `valueRange`. Widening the TOP of this domain is how a caller keeps a peak
    /// curve and the top axis label clear of the plot clip (see #974); done purely in data space
    /// so it needs no macOS14/iOS17 plot-dimension padding API — works on our macOS13/iOS16 floor.
    public var yDomain: ClosedRange<Double>?
    /// X-axis window when it should not be fitted to the data, e.g. "the last 30 days" with only a
    /// few readings in it. nil = fitted to the points.
    public var xDomain: ClosedRange<Date>?

    /// `.weekOfYear` or `.month` when `points` (oldest first) is long enough to be drawn as means, nil
    /// when every day is drawn. For a caption that says what one point is.
    public static func averagingUnit(for points: [TrendPoint]) -> Calendar.Component? {
        TrendShaping.unit(for: points)
    }

    /// Mean of all point values, computed once in `init` so the area fill's gradient
    /// stop doesn't run an O(n) reduce for every mark on every render.
    private let averageValue: Double

    /// One-line VoiceOver summary (count + mean + range), built once in `init`.
    private let a11ySummary: String

    public init(
        points: [TrendPoint],
        gradient: Gradient = StrandPalette.recoveryGradient,
        valueRange: ClosedRange<Double> = 0...100,
        showsArea: Bool = true,
        height: CGFloat = 220,
        showsHover: Bool = true,
        valueFormat: @escaping (Double) -> String = { String(Int($0.rounded())) },
        dateFormat: @escaping (Date) -> String = { TrendChart.defaultDateString($0) },
        accessibilityLabel: String? = nil,
        nowCapColor: Color? = nil,
        yDomain: ClosedRange<Double>? = nil,
        xDomain: ClosedRange<Date>? = nil,
        gapFactor: Double? = 2.5
    ) {
        let sorted = points.sorted { $0.date < $1.date }
        self.points = sorted
        self.gradient = gradient
        self.valueRange = valueRange
        self.showsArea = showsArea
        self.height = height
        self.showsHover = showsHover
        self.valueFormat = valueFormat
        self.dateFormat = dateFormat
        self.accessibilityLabel = accessibilityLabel
        self.nowCapColor = nowCapColor
        self.yDomain = yDomain
        self.xDomain = xDomain
        let avg = sorted.isEmpty
            ? valueRange.lowerBound
            : sorted.map(\.value).reduce(0, +) / Double(sorted.count)
        self.averageValue = avg

        // The point set handed to the marks: full resolution up to the threshold, else min/max-bucketed
        // to ~the plot pixel width (pixel-identical line, far fewer GPU vertices). Computed once here.
        // A long daily history is drawn as weekly (or monthly) means instead, so a year reads as a trend
        // rather than a barcode of single days.
        let bucketed = TrendShaping.bucketed(sorted)
        self.bucketUnit = bucketed.unit
        self.readoutPoints = bucketed.points
        let drawn = bucketed.unit != nil
            ? bucketed.points
            : ChartDownsample.minMaxBucketed(sorted, threshold: ChartDownsample.markThreshold,
                                             targetCount: ChartDownsample.targetVertices)
        // The line breaks where readings are missing; a reading with no neighbour is drawn as a dot.
        let segments = gapFactor.map { TrendShaping.segments(drawn, gapFactor: $0) } ?? Array(repeating: 0, count: drawn.count)
        let sizes = Dictionary(segments.map { ($0, 1) }, uniquingKeysWith: +)
        self.displayPoints = zip(drawn, segments).map { Plotted(point: $0, segment: $1, isolated: sizes[$1] == 1) }

        // VoiceOver one-liner: count + mean + range — formatted with the SAME valueFormat the
        // tooltip uses, so units match. Computed once here, not per render.
        if sorted.isEmpty {
            self.a11ySummary = String(localized: "No data", bundle: .module)
        } else {
            let vals = sorted.map(\.value)
            let lo = vals.min()!, hi = vals.max()!
            self.a11ySummary = String(localized: "\(sorted.count) points, mean \(valueFormat(avg)), range \(valueFormat(lo)) to \(valueFormat(hi))", bundle: .module)
        }
    }

    /// The x-position the cursor is hovering, in chart-local coordinates.
    @State private var hoverX: CGFloat? = nil

    /// PERF: a 365-day (or longer) series feeds Swift Charts hundreds of LineMark/AreaMark vertices, each
    /// catmullRom-interpolated — far more than the ~360pt plot has pixels, so most are sub-pixel and pure
    /// draw cost. `displayPoints` is the point set actually handed to the marks: full resolution up to a
    /// threshold, else min/max-per-bucket down to roughly the plot pixel width. Min/max bucketing keeps
    /// every visible peak and trough, so the rendered line is pixel-identical on a normal-width chart.
    /// Computed ONCE in `init` (not per body/hover eval), so it's memoized on `points`; hover / now-cap /
    /// accessibility stay on the full-resolution `points` so those readouts are unchanged.
    private let displayPoints: [Plotted]
    /// The points the tooltip and the "now" cap read: the weekly/monthly means when the series is
    /// bucketed (so the readout sits on the drawn line), else every point.
    private let readoutPoints: [TrendPoint]
    /// `.weekOfYear` / `.month` when the series is drawn as means, else nil.
    private let bucketUnit: Calendar.Component?

    struct Plotted: Identifiable {
        let point: TrendPoint
        let segment: Int
        let isolated: Bool
        var id: Date { point.date }
    }

    /// Dots are drawn on a short series only; past this the line carries the data.
    private static let dotLimit = 31

    private static let bucketFormatter: DateIntervalFormatter = {
        let f = DateIntervalFormatter(); f.dateStyle = .medium; f.timeStyle = .none; return f
    }()

    /// Tooltip date line: the point's day, or the week/month a mean covers.
    private func readoutLabel(_ date: Date) -> String {
        guard let unit = bucketUnit,
              let span = Calendar.current.dateInterval(of: unit, for: date) else { return dateFormat(date) }
        return Self.bucketFormatter.string(from: span.start, to: span.end.addingTimeInterval(-1))
    }

    private static let sharedDateFormatter: DateFormatter = {
        let f = DateFormatter(); f.dateFormat = "EEE d MMM"; return f
    }()

    /// Default tooltip date format ("EEE d MMM"), exposed so it can seed the
    /// `dateFormat` default argument.
    public static func defaultDateString(_ date: Date) -> String {
        sharedDateFormatter.string(from: date)
    }

    /// The point nearest a given chart-local x, using the proxy to map back.
    private func nearestPoint(toX x: CGFloat, proxy: ChartProxy, plot: CGRect) -> TrendPoint? {
        guard !readoutPoints.isEmpty else { return nil }
        // Map the cursor x (relative to the plot area) back to a Date.
        let relX = x - plot.minX
        guard let date: Date = proxy.value(atX: relX) else { return nil }
        // Find the TrendPoint whose date is closest.
        return readoutPoints.min(by: {
            abs($0.date.timeIntervalSince(date)) < abs($1.date.timeIntervalSince(date))
        })
    }

    // Map data values onto the unit interval for gradient stops.
    private func unit(_ value: Double) -> Double {
        let lo = valueRange.lowerBound, hi = valueRange.upperBound
        guard hi > lo else { return 0 }
        return min(max((value - lo) / (hi - lo), 0), 1)
    }

    // A vertical gradient keyed to the value axis so the stroke color tracks value.
    private var valueGradient: LinearGradient {
        LinearGradient(gradient: gradient, startPoint: .bottom, endPoint: .top)
    }

    /// The Y domain actually applied to the axis + plot clip: the explicit `yDomain` when a caller
    /// supplied one (e.g. a data-fitted axis with top headroom), else the gradient's `valueRange`.
    /// Exposed internally so a unit test can pin the resolution without rendering the chart.
    var resolvedYDomain: ClosedRange<Double> { yDomain ?? valueRange }

    /// The X domain applied: the caller's window, else the drawn points' extent with a little room
    /// either side so the first and last readings (and their dots) are not cut by the plot edge.
    var resolvedXDomain: ClosedRange<Date>? {
        if let xDomain { return xDomain }
        guard let first = displayPoints.first?.point.date, let last = displayPoints.last?.point.date,
              last > first else { return nil }
        let pad = last.timeIntervalSince(first) * 0.03
        return first.addingTimeInterval(-pad)...last.addingTimeInterval(pad)
    }

    public var body: some View {
        Chart {
            if showsArea {
                ForEach(displayPoints) { p in
                    AreaMark(
                        x: .value("Date", p.point.date),
                        y: .value("Value", p.point.value),
                        series: .value("Run", p.segment),
                        stacking: .unstacked
                    )
                    .interpolationMethod(.monotone)
                    .foregroundStyle(
                        LinearGradient(
                            colors: [
                                StrandPalette.sample(stops: gradient.toStops(), at: unit(averageValue)).opacity(0.28),
                                Color.clear
                            ],
                            startPoint: .top, endPoint: .bottom
                        )
                    )
                }
            }
            // The average, as a quiet dashed rule behind the line.
            if points.count >= 2 {
                RuleMark(y: .value("Average", averageValue))
                    .lineStyle(StrokeStyle(lineWidth: 1, dash: [3, 4]))
                    .foregroundStyle(StrandPalette.textTertiary.opacity(0.55))
            }
            ForEach(displayPoints) { p in
                LineMark(
                    x: .value("Date", p.point.date),
                    y: .value("Value", p.point.value),
                    series: .value("Run", p.segment)
                )
                .interpolationMethod(.monotone)
                .lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
                .foregroundStyle(valueGradient)
            }
            // Dots on a short series, and always on a reading with no neighbour (a line needs two).
            ForEach(displayPoints.filter { $0.isolated || displayPoints.count <= Self.dotLimit }) { p in
                PointMark(
                    x: .value("Date", p.point.date),
                    y: .value("Value", p.point.value)
                )
                .symbolSize(p.isolated ? 40 : 14)
                .foregroundStyle(StrandPalette.sample(stops: gradient.toStops(), at: unit(p.point.value)))
            }
        }
        // Domain drives BOTH the axis extent and the plot clip. A caller that wants a top-of-range
        // peak (and the top axis label) to clear the clip passes a `yDomain` whose upper bound sits a
        // little above the data — pure data-space headroom, so no macOS14/iOS17 plot-dimension endPadding
        // API is needed (#974). The value→color gradient still keys off `valueRange`, unchanged.
        .chartYScale(domain: resolvedYDomain)
        .chartXScaleIfPresent(resolvedXDomain)
        // Clip the plot to its own bounds: the AreaMark gradient is drawn UNCLIPPED, so without this
        // the fill can bleed down the page behind the cards below the chart.
        .chartPlotStyle { plotArea in plotArea.clipped() }
        .chartXAxis {
            AxisMarks(values: .automatic(desiredCount: 5)) { _ in
                AxisGridLine().foregroundStyle(StrandPalette.hairline.opacity(0.4))
                AxisValueLabel().foregroundStyle(StrandPalette.textTertiary)
                    .font(StrandFont.footnote)
            }
        }
        .chartYAxis {
            AxisMarks(position: .leading, values: .automatic(desiredCount: 4)) { _ in
                AxisGridLine().foregroundStyle(StrandPalette.hairline.opacity(0.4))
                AxisValueLabel().foregroundStyle(StrandPalette.textTertiary)
                    .font(StrandFont.footnote)
            }
        }
        .chartOverlay { proxy in
            GeometryReader { geo in
                let plot = proxy.plotRectCompat(in: geo)
                ZStack(alignment: .topLeading) {
                    if showsHover,
                       let hx = hoverX,
                       let p = nearestPoint(toX: hx, proxy: proxy, plot: plot),
                       let px = proxy.position(forX: p.date),
                       let py = proxy.position(forY: p.value) {
                        let cx = px + plot.minX
                        let cy = py + plot.minY
                        let color = StrandPalette.sample(stops: gradient.toStops(), at: unit(p.value))

                        // Vertical crosshair at the nearest x.
                        CrosshairRule(x: cx, height: geo.size.height)

                        // Highlighted dot on the line.
                        HighlightDot(color: color)
                            .position(x: cx, y: cy)

                        // Tooltip near the point, kept in bounds.
                        PositionedTooltip(
                            anchor: CGPoint(x: cx, y: cy),
                            container: geo.size,
                            tooltip: ChartTooltip(
                                value: valueFormat(p.value),
                                label: readoutLabel(p.date),
                                accent: color
                            )
                        )
                    }

                    // "Now" end-cap on the latest point (#458). Positioned with the SAME proxy mapping the
                    // line uses (position(forX:/forY:) + plot origin), so it lands exactly on the curve —
                    // not via a sibling overlay guessing the axis insets, which floated it left/below.
                    if let capColor = nowCapColor, let last = readoutPoints.last,
                       let px = proxy.position(forX: last.date),
                       let py = proxy.position(forY: last.value) {
                        NowCapDot(color: capColor)
                            .position(x: px + plot.minX, y: py + plot.minY)
                            .allowsHitTesting(false)
                    }
                }
                .animation(StrandMotion.fade, value: hoverX)
                .contentShape(Rectangle())
                .onContinuousHover(coordinateSpace: .local) { phase in
                    guard showsHover else { return }
                    // Update the hover position in a NON-animating transaction. Otherwise entering or
                    // leaving the chart flips hoverX inside an animated context, the body re-evaluates,
                    // and SwiftUI Charts re-runs the line's draw-on animation — flickering the curve to a
                    // flat baseline and back as the cursor crosses the plot edge (#104). The crosshair's
                    // own fade is the overlay's .animation(value: hoverX) above and is unaffected by this.
                    var tx = Transaction()
                    tx.disablesAnimations = true
                    withTransaction(tx) {
                        switch phase {
                        case .active(let location): hoverX = location.x
                        case .ended: hoverX = nil
                        }
                    }
                }
            }
        }
        .frame(height: height)
        // Belt-and-suspenders: also bound the whole chart (axes + overlay) to its frame so nothing
        // a Charts internal might draw outside the plot can reach the surrounding layout.
        .clipped()
        // Collapse the Charts marks (line/area/points) into ONE meaningful VoiceOver element instead
        // of letting VoiceOver walk raw per-mark axis values with no series context. The decorative
        // stacked under-glow copy (showsHover:false, no label) is hidden so the same series isn't
        // double-announced; the crisp interactive copy passes showsHover:true (default) and speaks.
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(accessibilityLabel ?? "Trend"))
        .accessibilityValue(Text(a11ySummary))
        .accessibilityHidden(!showsHover && accessibilityLabel == nil)
    }
}

private extension View {
    @ViewBuilder func chartXScaleIfPresent(_ domain: ClosedRange<Date>?) -> some View {
        if let domain { chartXScale(domain: domain) } else { self }
    }
}

// MARK: - Trend shaping (pure)
//
// Two decisions made before a series reaches Swift Charts: whether a long daily history is drawn as
// weekly or monthly means, and where the line breaks because readings are missing.

enum TrendShaping {
    /// A gap this many times the usual spacing breaks the line: on a daily series, two missed days.
    static let defaultGapFactor = 2.5   // TrendChart.init repeats this literal (a public default cannot name an internal)
    /// A daily series spanning more days than this is drawn as weekly means; past two years, monthly.
    static let weeklyAfterDays = 100.0
    static let monthlyAfterDays = 730.0

    /// The usual spacing between consecutive points (median), nil below two points.
    static func medianStep(_ points: [TrendPoint]) -> TimeInterval? {
        guard points.count >= 2 else { return nil }
        let steps = zip(points.dropFirst(), points).map { $0.date.timeIntervalSince($1.date) }.sorted()
        return steps[steps.count / 2]
    }

    /// `.weekOfYear` or `.month` when `points` (sorted) is a daily series long enough to be drawn as
    /// means, nil when it is drawn as is.
    static func unit(for points: [TrendPoint]) -> Calendar.Component? {
        guard let first = points.first, let last = points.last, let step = medianStep(points),
              step >= 20 * 3600 else { return nil }
        let spanDays = last.date.timeIntervalSince(first.date) / 86_400
        guard spanDays > weeklyAfterDays else { return nil }
        return spanDays > monthlyAfterDays ? .month : .weekOfYear
    }

    /// `points` (sorted) as weekly or monthly means when it is a long daily series, else unchanged.
    /// Each mean is dated at the start of its week/month.
    static func bucketed(_ points: [TrendPoint],
                         calendar: Calendar = .current) -> (points: [TrendPoint], unit: Calendar.Component?) {
        guard let unit = unit(for: points) else { return (points, nil) }
        var out: [TrendPoint] = []
        var sum = 0.0, count = 0.0
        for p in points {
            let start = calendar.dateInterval(of: unit, for: p.date)?.start ?? p.date
            if let current = out.last, current.date == start {
                sum += p.value; count += 1
                out[out.count - 1].value = sum / count
            } else {
                sum = p.value; count = 1
                out.append(TrendPoint(date: start, value: p.value))
            }
        }
        return (out, unit)
    }

    /// A run index per point: it steps up wherever the gap to the previous point is more than
    /// `gapFactor` times the usual spacing, so each run is drawn as its own line.
    static func segments(_ points: [TrendPoint], gapFactor: Double) -> [Int] {
        guard let step = medianStep(points), step > 0 else { return Array(repeating: 0, count: points.count) }
        var run = 0
        var out = [0]
        for (p, prev) in zip(points.dropFirst(), points) {
            if p.date.timeIntervalSince(prev.date) > gapFactor * step { run += 1 }
            out.append(run)
        }
        return out
    }
}

// MARK: - Chart downsampling (pure)
//
// Reduces a dense point series to roughly the plot's pixel width BEFORE it reaches Swift Charts, so the
// GPU draws ~one vertex per pixel instead of hundreds it can't resolve. Uses MIN/MAX-per-bucket: each
// bucket contributes its lowest and highest sample (in time order), so every visible peak and trough
// survives and the rendered envelope is identical at normal chart widths. First and last points are
// always kept so the line spans the full domain. Pure + deterministic — same input → same output.

enum ChartDownsample {
    /// Above this many points we downsample; at or below it the series is passed through untouched (so
    /// the common 7/30/90-day trends and the ≤60-point dotted series are byte-for-byte unchanged).
    static let markThreshold = 120
    /// Target drawn-vertex budget — a touch above a typical ~360pt plot so the line stays crisp.
    static let targetVertices = 400

    /// Min/max-bucketed copy of `points` when it exceeds `threshold`, else `points` unchanged.
    /// Assumes `points` is already sorted by date (both chart callers sort in their init).
    static func minMaxBucketed(_ points: [TrendPoint], threshold: Int, targetCount: Int) -> [TrendPoint] {
        let n = points.count
        guard n > threshold, n > 2, targetCount >= 4 else { return points }

        // Reserve the first and last; bucket the interior. Each bucket yields up to 2 vertices (min+max),
        // so aim for ~targetCount/2 buckets to land near the vertex budget.
        let first = points[0]
        let last = points[n - 1]
        let interior = n - 2
        let bucketCount = max(1, (targetCount - 2) / 2)
        guard bucketCount < interior else { return points }

        var out: [TrendPoint] = []
        out.reserveCapacity(targetCount)
        out.append(first)

        var lastEmittedDate = first.date
        for b in 0..<bucketCount {
            // Interior indices [1 ... n-2] split into `bucketCount` contiguous ranges.
            let lo = 1 + (b * interior) / bucketCount
            let hi = 1 + ((b + 1) * interior) / bucketCount // exclusive
            guard lo < hi else { continue }

            // Find the min-value and max-value samples in this bucket.
            var minIdx = lo, maxIdx = lo
            var i = lo + 1
            while i < hi {
                if points[i].value < points[minIdx].value { minIdx = i }
                if points[i].value > points[maxIdx].value { maxIdx = i }
                i += 1
            }

            // Emit the two extremes in chronological order, skipping duplicates (monotone bucket → one
            // point) and any whose date would not advance (keeps `id: Date` unique for ForEach).
            let lowFirst = minIdx <= maxIdx
            let aIdx = lowFirst ? minIdx : maxIdx
            let bIdx = lowFirst ? maxIdx : minIdx
            for idx in [aIdx, bIdx] {
                let p = points[idx]
                if p.date > lastEmittedDate {
                    out.append(p)
                    lastEmittedDate = p.date
                }
            }
        }

        if last.date > lastEmittedDate { out.append(last) }
        return out
    }
}

// MARK: - Gradient → stops bridge

extension Gradient {
    /// Reconstruct ordered stops from a Gradient. SwiftUI does not expose `.stops`
    /// directly on all paths, so we use the public `stops` mirror when present.
    func toStops() -> [Gradient.Stop] {
        // `Gradient.stops` is public on macOS 13+; expose for our sampler.
        self.stops
    }
}

#if DEBUG
private func sampleTrend(days: Int, base: Double, swing: Double) -> [TrendPoint] {
    let cal = Calendar.current
    let today = Date()
    return (0..<days).map { i in
        let date = cal.date(byAdding: .day, value: -(days - 1 - i), to: today)!
        let v = base + swing * sin(Double(i) / 3.0) + Double((i * 17) % 9) - 4
        return TrendPoint(date: date, value: max(0, v))
    }
}

#Preview("TrendChart — recovery") {
    VStack(alignment: .leading, spacing: 12) {
        Text("Recovery — 30 days").strandOverline()
        Text("Hover the line: crosshair + dot + date/value tooltip.")
            .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
        TrendChart(points: sampleTrend(days: 30, base: 62, swing: 22))
    }
    .padding(28)
    .frame(width: 720, height: 340)
    .background(StrandPalette.surfaceBase)
    .preferredColorScheme(.dark)
}

#Preview("TrendChart — HRV") {
    VStack(alignment: .leading, spacing: 12) {
        Text("HRV (ms) — 30 days").strandOverline()
        Text("Hover to read each day's HRV in ms.")
            .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
        TrendChart(
            points: sampleTrend(days: 30, base: 58, swing: 14),
            gradient: StrandPalette.recoveryGradient,
            valueRange: 20...100,
            showsArea: true,
            valueFormat: { "\(Int($0.rounded())) ms" }
        )
    }
    .padding(28)
    .frame(width: 720, height: 340)
    .background(StrandPalette.surfaceBase)
    .preferredColorScheme(.dark)
}
#endif
#endif
