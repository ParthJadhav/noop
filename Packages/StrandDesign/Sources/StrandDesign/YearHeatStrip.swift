#if !os(watchOS)
// YearHeatStrip uses .onContinuousHover + .help() tooltips (unavailable on watchOS); the watch
// never shows the year heat strip, so the whole view is excluded there. iOS/macOS unchanged.
import SwiftUI

// MARK: - Year Heat Strip (§9.4 Trends)
//
// A GitHub-style year grid: columns = weeks, rows = weekdays. Each cell is tinted
// by that day's recovery score via the signature recovery gradient. Empty days
// (no data) render as a faint inset square. Hover shows a tooltip via SwiftUI's
// built-in help.

/// A day's recovery datum for the heat strip.
public struct RecoveryDay: Identifiable, Sendable {
    public let id = UUID()
    public var date: Date
    /// Recovery 0...100, or nil if no data for that day.
    public var score: Double?

    public init(date: Date, score: Double?) {
        self.date = date
        self.score = score
    }
}

public struct YearHeatStrip: View {

    public var days: [RecoveryDay]
    public var cellSize: CGFloat
    public var spacing: CGFloat
    public var showsMonthLabels: Bool
    /// Whether hovering a cell highlights it with a ring and shows a tooltip
    /// (date + score + recovery state word). Defaults on.
    public var showsHover: Bool
    /// Formats a day's score for the tooltip's bold line.
    public var valueFormat: (Double) -> String

    /// The week-column layout, built ONCE here in `init` from the sorted days rather than on every
    /// `body` eval. `buildWeeks()` reads `.component` for up to 365 days, and `body` re-ran on every
    /// hover (which mutates `@State hoverCell`) — so the layout was being recomputed on each pointer
    /// move. Since the struct is only re-created when `days` actually changes, computing it here
    /// memoizes the layout on `days` identity for free, with no behaviour change.
    private let weeks: [Week]

    public init(
        days: [RecoveryDay],
        cellSize: CGFloat = 12,
        spacing: CGFloat = 3,
        showsMonthLabels: Bool = true,
        showsHover: Bool = true,
        valueFormat: @escaping (Double) -> String = { "Recovery \(Int($0.rounded()))" }
    ) {
        let sorted = days.sorted { $0.date < $1.date }
        self.days = sorted
        self.cellSize = cellSize
        self.spacing = spacing
        self.showsMonthLabels = showsMonthLabels
        self.showsHover = showsHover
        self.valueFormat = valueFormat
        self.weeks = YearHeatStrip.buildWeeks(from: sorted)
    }

    // The grid layout constants used both for drawing and hover hit-testing.
    private let gutterWidth: CGFloat = 24
    private let monthLabelHeight: CGFloat = 10

    /// Hovered cell as (weekIndex, row), or nil.
    @State private var hoverCell: (week: Int, row: Int)? = nil
    /// iOS paging: the width the pages get (measured after the first layout) decides how many weeks fit
    /// on one, and `page` counts back from the newest page, so 0 opens on the latest weeks.
    @State private var width: CGFloat = 300
    @State private var page = 0
    /// Weeks on one page: as many whole columns as fit.
    private var perPage: Int { max(1, Int((width + spacing) / (cellSize + spacing))) }
    private var pageCount: Int { (weeks.count + perPage - 1) / perPage }

    // A fixed Monday-first Gregorian calendar, stored once as a constant rather than a computed
    // property. `buildWeeks()` runs on every render (including each hover, which mutates @State)
    // and reads `.component` for up to 365 days, so the old computed form allocated a fresh
    // Calendar on every one of those ~730 accesses per render.
    private static let calendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.firstWeekday = 2 // Monday-first columns read nicely
        // Day keys reach us as UTC midnights (the app-wide convention); reading them in the local zone
        // puts every day on the previous weekday west of UTC.
        c.timeZone = TimeZone(identifier: "UTC")!
        return c
    }()

    // Group days into week columns. weekday 0 = Monday ... 6 = Sunday.
    struct Week {
        var cells: [RecoveryDay?] // length 7, indexed by weekday row
        var monthLabel: String?
    }

    /// Pure: group the (already-sorted) days into Monday-first week columns. Static so it can run once
    /// from `init` (no instance state is read — only the static calendar + formatter cache).
    static func buildWeeks(from days: [RecoveryDay]) -> [Week] {
        guard let first = days.first?.date else { return [] }
        // A day's column is the number of whole weeks since the Monday of the first week, so a missing
        // day never pulls the days after it into the previous column.
        let start = calendar.startOfDay(for: first)
        let origin = calendar.date(byAdding: .day, value: -weekdayRow(first), to: start) ?? first
        // A day with no entry at all still gets an empty square, so a stretch without data reads as
        // empty days (with its month names) rather than a hole in the grid.
        let known = Dictionary(days.map { (calendar.startOfDay(for: $0.date), $0) }, uniquingKeysWith: { _, new in new })
        let span = calendar.dateComponents([.day], from: start, to: days[days.count - 1].date).day ?? 0
        let filled = (0...max(span, 0)).map { offset -> RecoveryDay in
            let date = calendar.date(byAdding: .day, value: offset, to: start) ?? first
            return known[date] ?? RecoveryDay(date: date, score: nil)
        }
        var weeks: [Week] = []
        var lastMonth = -1
        var lastLabelColumn: Int?
        for day in filled {
            let column = (calendar.dateComponents([.day], from: origin, to: day.date).day ?? 0) / 7
            while weeks.count <= column {
                weeks.append(Week(cells: Array(repeating: nil, count: 7), monthLabel: nil))
            }
            weeks[column].cells[weekdayRow(day.date)] = day
            // tag month label at the first cell of a new month
            let month = calendar.component(.month, from: day.date)
            if month != lastMonth {
                // A month that only gets one column (the tail of the first month) has no room for a name.
                if let previous = lastLabelColumn, column - previous < 2 { weeks[previous].monthLabel = nil }
                weeks[column].monthLabel = monthShort(day.date)
                lastLabelColumn = column
                lastMonth = month
            }
        }
        return weeks
    }

    private static func weekdayRow(_ date: Date) -> Int {
        // Map Calendar weekday (1=Sun...7=Sat) to Monday-first 0...6.
        let wd = calendar.component(.weekday, from: date)
        return (wd + 5) % 7
    }

    private static func monthShort(_ date: Date) -> String {
        let f = DateFormatterCache.month
        return f.string(from: date)
    }

    private let rowLabels = ["Mon", "", "Wed", "", "Fri", "", "Sun"]

    public var body: some View {
        // `weeks` is the layout built ONCE in init (see the stored property), not rebuilt per body eval.
        let stride = cellSize + spacing
        let gridHeight = gridOriginY + 7 * stride - spacing

        VStack(spacing: 10) {
            // The weekday names stay put; the weeks sit beside them.
            HStack(alignment: .top, spacing: spacing) {
                VStack(alignment: .trailing, spacing: spacing) {
                    ForEach(0..<7, id: \.self) { row in
                        label(rowLabels[row]).frame(width: gutterWidth, height: cellSize, alignment: .trailing)
                    }
                }
                .padding(.top, gridOriginY)
                #if os(iOS)
                // A year is wider than a card. On a phone it is paged, opening on the newest page, with page
                // dots: a plain sideways scroll gave no hint that older weeks were there.
                TabView(selection: $page) {
                    ForEach((0..<pageCount).reversed(), id: \.self) { fromEnd in
                        let end = weeks.count - fromEnd * perPage
                        // Every page is a full page wide, so the oldest (short) one keeps its weeks in the
                        // same columns as the rest, against the right edge.
                        grid(max(0, end - perPage)..<end, columns: perPage)
                            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                            .tag(fromEnd)
                    }
                }
                .tabViewStyle(.page(indexDisplayMode: .never))
                .frame(height: gridHeight)
                .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { width = $0 }
                // Sideways drags here turn pages; tell the tab shell where, so it does not also switch tabs.
                .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .global) }) { HorizontalDragClaim.region = $0 }
                .onAppear { HorizontalDragClaim.isOnScreen = true }
                .onDisappear { HorizontalDragClaim.isOnScreen = false }
                #else
                let all = grid(0..<weeks.count, columns: weeks.count)
                    .overlay(hoverOverlay(weeks: weeks, gridSize: CGSize(width: CGFloat(weeks.count) * stride - spacing,
                                                                         height: gridHeight)))
                    .contentShape(Rectangle())
                    .onContinuousHover(coordinateSpace: .local) { phase in
                        guard showsHover else { return }
                        switch phase {
                        case .active(let location):
                            hoverCell = cellIndex(at: location, weekCount: weeks.count)
                        case .ended:
                            hoverCell = nil
                        }
                    }
                // On a Mac the whole run scrolls sideways, opening on the latest weeks.
                let scroll = ScrollView(.horizontal, showsIndicators: false) { all }
                if #available(macOS 14.0, *) {
                    scroll.defaultScrollAnchor(.trailing)
                } else {
                    scroll
                }
                #endif
            }
            #if os(iOS)
            // Our own page dots: the system ones cannot be made smaller, and sit off-centre beside the gutter.
            if pageCount > 1 {
                HStack(spacing: 6) {
                    ForEach(0..<pageCount, id: \.self) { index in
                        Circle()
                            .fill(index == pageCount - 1 - page ? StrandPalette.textPrimary : StrandPalette.textTertiary.opacity(0.5))
                            .frame(width: 5, height: 5)
                    }
                }
            }
            #endif
        }
        // ONE collapsed VoiceOver element for the whole calendar. The 365 coloured cells are pure shapes
        // (hover is dead on touch), and emitting one a11y node PER scored day (the old `cell` did) built
        // an O(days) semantics subtree the accessibility walk re-copied on every scroll — a #707 OOM
        // contributor. `children: .ignore` collapses the grid to this single summary at O(1) node cost.
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(axSummary))
    }

    private func label(_ text: String) -> Text {
        Text(text).font(.system(size: 8)).foregroundColor(StrandPalette.textTertiary)
    }

    /// One Canvas for a run of week columns. As ~365 cell views (re-identified on every rebuild) the strip
    /// was the slowest part of Trends to build; month names also truncated in their one-cell slots.
    private func grid(_ range: Range<Int>, columns: Int) -> some View {
        let stride = cellSize + spacing
        return Canvas { context, size in
            for weekIndex in range {
                let week = weeks[weekIndex]
                let x = CGFloat(weekIndex - range.lowerBound + columns - range.count) * stride
                if showsMonthLabels, let month = week.monthLabel {
                    // A name on the last columns is wider than what is left of the run: pull it back in.
                    let name = context.resolve(label(month))
                    let nameX = min(x, size.width - name.measure(in: size).width)
                    context.draw(name, at: CGPoint(x: nameX, y: monthLabelHeight / 2), anchor: .leading)
                }
                for row in 0..<7 {
                    guard let day = week.cells[row] else { continue }
                    let shape = Path(roundedRect: CGRect(x: x, y: gridOriginY + CGFloat(row) * stride,
                                                         width: cellSize, height: cellSize), cornerRadius: 2.5)
                    if let score = day.score {
                        let dimmed = hoverCell != nil && !isHovered(weekIndex, row)
                        context.fill(shape, with: .color(StrandPalette.recoveryColor(score).opacity(dimmed ? 0.78 : 1)))
                    } else {
                        context.fill(shape, with: .color(StrandPalette.surfaceInset))
                        context.stroke(shape, with: .color(StrandPalette.hairline.opacity(0.6)), lineWidth: 0.5)
                    }
                }
            }
        }
        .frame(width: max(0, CGFloat(columns) * stride - spacing), height: gridOriginY + 7 * stride - spacing)
    }

    /// A spoken one-line summary of the whole strip for VoiceOver.
    private var axSummary: String {
        let scored = days.compactMap { $0.score }
        guard let lo = scored.min(), let hi = scored.max() else {
            return String(localized: "Recovery calendar, no data", bundle: .module)
        }
        let avg = scored.reduce(0, +) / Double(scored.count)
        return String(localized: "Recovery calendar, \(scored.count) days, average \(Int(avg.rounded())), low \(Int(lo.rounded())), high \(Int(hi.rounded()))", bundle: .module)
    }

    // MARK: Grid geometry

    /// y of the first cell row (below the optional month-label row).
    private var gridOriginY: CGFloat { showsMonthLabels ? monthLabelHeight + spacing : 0 }

    private func isHovered(_ week: Int, _ row: Int) -> Bool {
        guard let h = hoverCell else { return false }
        return h.week == week && h.row == row
    }

    /// Map a local cursor location to a (week, row) cell, or nil if outside the
    /// grid or in the inter-cell gaps.
    private func cellIndex(at point: CGPoint, weekCount: Int) -> (week: Int, row: Int)? {
        let stride = cellSize + spacing
        let lx = point.x
        let ly = point.y - gridOriginY
        guard lx >= 0, ly >= 0 else { return nil }
        let week = Int(lx / stride)
        let row = Int(ly / stride)
        guard week >= 0, week < weekCount, row >= 0, row < 7 else { return nil }
        // Reject hits in the spacing gutter between cells.
        let withinX = lx - CGFloat(week) * stride
        let withinY = ly - CGFloat(row) * stride
        guard withinX <= cellSize, withinY <= cellSize else { return nil }
        return (week, row)
    }

    /// Centre of a cell in local coordinates.
    private func cellCenter(week: Int, row: Int) -> CGPoint {
        let stride = cellSize + spacing
        return CGPoint(
            x: CGFloat(week) * stride + cellSize / 2,
            y: gridOriginY + CGFloat(row) * stride + cellSize / 2
        )
    }

    // MARK: Hover overlay (ring + tooltip)

    @ViewBuilder
    private func hoverOverlay(weeks: [Week], gridSize: CGSize) -> some View {
        if showsHover, let h = hoverCell, h.week < weeks.count,
           let day = weeks[h.week].cells[h.row], let score = day.score {
            let center = cellCenter(week: h.week, row: h.row)
            ZStack(alignment: .topLeading) {
                // subtle highlight ring on the hovered cell
                RoundedRectangle(cornerRadius: 3, style: .continuous)
                    .stroke(StrandPalette.hairlineStrong, lineWidth: 1.5)
                    .frame(width: cellSize + 3, height: cellSize + 3)
                    .position(center)
                PositionedTooltip(
                    anchor: center,
                    container: gridSize,
                    tooltip: ChartTooltip(
                        value: valueFormat(score),
                        label: "\(DateFormatterCache.day.string(from: day.date)) · \(StrandPalette.recoveryState(score))",
                        accent: StrandPalette.recoveryColor(score)
                    )
                )
            }
            .animation(StrandMotion.fade, value: h.week)
            .animation(StrandMotion.fade, value: h.row)
            .allowsHitTesting(false)
        }
    }
}

/// The screen area of a view that pages sideways by itself. The iOS tab shell switches tabs on a sideways
/// swipe anywhere; it skips a swipe that begins in this area.
/// ponytail: one area, enough for the single pager in the app; make it a set when a second one appears.
public enum HorizontalDragClaim {
    @MainActor public static var region = CGRect.null
    @MainActor public static var isOnScreen = false
    @MainActor public static func owns(_ point: CGPoint) -> Bool { isOnScreen && region.contains(point) }
}

// Small cached formatters (creating DateFormatter is expensive).
private enum DateFormatterCache {
    static let month: DateFormatter = {
        let f = DateFormatter(); f.dateFormat = "MMM"; f.timeZone = TimeZone(identifier: "UTC"); return f
    }()
    static let day: DateFormatter = {
        let f = DateFormatter(); f.dateFormat = "EEE d MMM"; f.timeZone = TimeZone(identifier: "UTC"); return f
    }()
}

#if DEBUG
private func sampleYear() -> [RecoveryDay] {
    let cal = Calendar.current
    let today = Date()
    return (0..<365).map { i in
        let date = cal.date(byAdding: .day, value: -(364 - i), to: today)!
        // Some gaps + a wavy recovery profile.
        let gap = (i % 23 == 0)
        let v = 55 + 28 * sin(Double(i) / 11.0) + Double((i * 31) % 17) - 8
        return RecoveryDay(date: date, score: gap ? nil : max(2, min(99, v)))
    }
}

#Preview("YearHeatStrip") {
    VStack(alignment: .leading, spacing: 12) {
        Text("Recovery — past year").strandOverline()
        Text("Hover a cell: ring + date, score and recovery-state tooltip.")
            .font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
        YearHeatStrip(days: sampleYear())
    }
    .padding(28)
    .frame(width: 900, height: 240)
    .background(StrandPalette.surfaceBase)
    .preferredColorScheme(.dark)
}
#endif
#endif
