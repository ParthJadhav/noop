import SwiftUI
import CoreText

// The look: one dark blue sheet, lit from the top; white type in
// Jost; tiles lit the same way; gauges drawn as a ring of short marks. Everything else in this package
// reads its colours from `StrandPalette`, whose values come from here.

/// The sheet: one blue on every screen, the widgets and the app icon.
public enum SkinSheet {
    static let hex = 0x090E19

    /// The blue lifted `light` of the way to white.
    public static func color(light: Double = 0) -> Color {
        func lift(_ shift: Int) -> Double {
            let part = Double(hex >> shift & 0xFF) / 255
            return part + (1 - part) * light
        }
        return Color(.sRGB, red: lift(16), green: lift(8), blue: lift(0), opacity: 1)
    }

    /// 12% white at the top of the screen, fading evenly to 5% at the foot.
    public static let lit = LinearGradient(colors: [color(light: 0.12), color(light: 0.05)], startPoint: .top, endPoint: .bottom)
}

/// The backdrop of every screen.
public struct SkinBackdrop: View {
    public init() {}
    public var body: some View {
        SkinSheet.lit
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// A tile's fill and edge, lit from the top like the sheet.
public enum SkinGlass {
    public static let fill = LinearGradient(colors: [.white.opacity(0.12), .white.opacity(0.05)], startPoint: .top, endPoint: .bottom)
    public static let edge = LinearGradient(colors: [.white.opacity(0.30), .white.opacity(0.12)], startPoint: .top, endPoint: .bottom)
}

// MARK: - The dial

/// The first `fraction` of `count` marks around a circle, clockwise from the top.
struct SkinMarks: Shape {
    var count: Int
    var fraction: Double
    var length: CGFloat

    var animatableData: Double {
        get { fraction }
        set { fraction = newValue }
    }

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let outer = min(rect.width, rect.height) / 2
        for mark in 0..<SkinMarks.lit(fraction, of: count) {
            let angle = Double(mark) / Double(count) * 2 * .pi - .pi / 2
            path.move(to: CGPoint(x: rect.midX + (outer - length) * cos(angle), y: rect.midY + (outer - length) * sin(angle)))
            path.addLine(to: CGPoint(x: rect.midX + outer * cos(angle), y: rect.midY + outer * sin(angle)))
        }
        return path
    }

    /// How many marks a fraction lights. Anything above zero lights one, and only a full score lights them all.
    static func lit(_ fraction: Double, of count: Int) -> Int {
        guard fraction.isFinite, fraction > 0 else { return 0 }
        if fraction >= 1 { return count }
        return min(count - 1, max(1, Int((fraction * Double(count)).rounded())))
    }
}

/// A gauge as a ring of marks, lit in `tint` with a soft glow. Fills whatever square it is given.
public struct SkinDial: View {
    public var fraction: Double
    public var tint: Color

    public init(fraction: Double, tint: Color = .white) {
        self.fraction = fraction
        self.tint = tint
    }

    public var body: some View {
        GeometryReader { geo in
            let size = min(geo.size.width, geo.size.height)
            let width = max(1.6, size / 24)
            let count = size > 60 ? 48 : size > 30 ? 24 : 16
            let line = StrokeStyle(lineWidth: max(1.2, width / 2), lineCap: .round)
            ZStack {
                SkinMarks(count: count, fraction: 1, length: width * 1.8).stroke(.white.opacity(0.28), style: line)
                SkinMarks(count: count, fraction: fraction, length: width * 1.8).stroke(tint, style: line)
                    .shadow(color: tint.opacity(0.7), radius: width)   // the lit marks glow in their own colour
            }
            .padding(width / 2)
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .aspectRatio(1, contentMode: .fit)
    }
}

// MARK: - The slider

/// The dial's marks laid out in a row: marks `0...through` of `count`, the one at `tall` drawn longer.
struct SkinTicks: Shape {
    var count: Int
    var through: Int
    var tall: Int

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard count > 1 else { return path }
        let inset: CGFloat = 2
        let gap = (rect.width - inset * 2) / CGFloat(count - 1)
        for mark in 0...min(through, count - 1) {
            let x = rect.minX + inset + CGFloat(mark) * gap
            let half = rect.height * (mark == tall ? 0.5 : 0.24)
            path.move(to: CGPoint(x: x, y: rect.midY - half))
            path.addLine(to: CGPoint(x: x, y: rect.midY + half))
        }
        return path
    }
}

/// A slider drawn like the dial: a row of marks, lit up to the value and glowing in `tint`.
/// Tap to jump; drag to fine-tune. A drag never moves faster than one step per 4 points, so a long
/// range (pounds, max heart rate) still lands on the exact value.
public struct SkinSlider: View {
    @Binding private var value: Double
    private let range: ClosedRange<Double>
    private let step: Double
    private let tint: Color

    /// The value when a sideways drag began; nil while not dragging (or the drag is a vertical scroll).
    @State private var origin: Double?
    @State private var scrolling = false
    @Environment(\.colorScheme) private var scheme

    public init(value: Binding<Double>, in range: ClosedRange<Double>, step: Double = 1, tint: Color = .white) {
        _value = value
        self.range = range
        self.step = step
        self.tint = tint
    }

    public init<V: BinaryInteger>(value: Binding<V>, in range: ClosedRange<V>, step: V = 1, tint: Color = .white) {
        self.init(value: Binding(get: { Double(value.wrappedValue) }, set: { value.wrappedValue = V($0.rounded()) }),
                  in: Double(range.lowerBound)...Double(range.upperBound), step: Double(step), tint: tint)
    }

    private var span: Double { range.upperBound - range.lowerBound }

    public var body: some View {
        GeometryReader { geo in
            let count = max(2, Int(geo.size.width / 8))
            let thumb = span > 0 ? Int(((value - range.lowerBound) / span * Double(count - 1)).rounded()) : 0
            let line = StrokeStyle(lineWidth: 2, lineCap: .round)
            ZStack {
                SkinTicks(count: count, through: count - 1, tall: thumb).stroke(StrandPalette.textPrimary.opacity(0.28), style: line)
                SkinTicks(count: count, through: thumb, tall: thumb).stroke(tint, style: line)
                    .shadow(color: tint.opacity(scheme == .dark ? 0.7 : 0), radius: 3)   // glow on a dark sheet only
            }
            .contentShape(Rectangle())
            .onTapGesture { point in set(range.lowerBound + span * Double(point.x / geo.size.width)) }
            // Simultaneous, and deaf to vertical drags, so a list still scrolls from on top of a slider.
            .simultaneousGesture(DragGesture(minimumDistance: 4)
                .onChanged { drag in
                    if origin == nil && !scrolling {
                        if abs(drag.translation.width) > abs(drag.translation.height) { origin = value } else { scrolling = true }
                    }
                    guard let origin else { return }
                    set(origin + Double(drag.translation.width) * min(span / Double(geo.size.width), step / 4))
                }
                .onEnded { _ in origin = nil; scrolling = false })
        }
        .frame(height: 36)
        .accessibilityRepresentation { Slider(value: $value, in: range, step: step) }
    }

    private func set(_ raw: Double) {
        let snapped = range.lowerBound + ((raw - range.lowerBound) / step).rounded() * step
        let next = min(max(snapped, range.lowerBound), range.upperBound)
        if next != value { value = next }
    }
}

/// A text field on a tile.
public struct SkinFieldStyle: TextFieldStyle {
    public init() {}
    public func _body(configuration: TextField<Self._Label>) -> some View {
        configuration
            .textFieldStyle(.plain)
            .font(StrandFont.body)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(StrandPalette.surfaceInset, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - Jost

public enum SkinFont {
    /// Registers the three Jost files in this package's bundle, once, for whichever process asks first (app or widget).
    private static let registered: Void = {
        for face in ["Jost-Regular", "Jost-Medium", "Jost-SemiBold"] {
            guard let url = Bundle.module.url(forResource: face, withExtension: "ttf") else {
                assertionFailure("\(face).ttf is missing from StrandDesign")
                continue
            }
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        }
    }()

    public static func face(_ weight: Font.Weight) -> String {
        _ = registered
        switch weight {
        case .bold, .heavy, .black: return "Jost-SemiBold"
        case .medium, .semibold: return "Jost-Medium"
        default: return "Jost-Regular"
        }
    }
}
