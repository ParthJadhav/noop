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

/// A gauge as a ring of marks, lit in `tint`. Fills whatever square it is given.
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
            }
            .padding(width / 2)
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .aspectRatio(1, contentMode: .fit)
    }
}

/// A solid continuous arc gauge (the WHOOP-style read): one thick rounded-cap arc in `tint`, swept from
/// 12 o'clock clockwise over a faint full-circle track. The companion to `SkinDial`'s tick look — same
/// fraction/tint contract, so either can back a gauge. A tight glow hugs the arc on dark; never a wide
/// bloom. Fills whatever square it is given; pass `lineWidth` to match a caller's band, else it self-sizes.
public struct SolidDial: View {
    public var fraction: Double
    public var tint: Color
    public var lineWidth: CGFloat?

    public init(fraction: Double, tint: Color = .white, lineWidth: CGFloat? = nil) {
        self.fraction = fraction
        self.tint = tint
        self.lineWidth = lineWidth
    }

    public var body: some View {
        GeometryReader { geo in
            let size = min(geo.size.width, geo.size.height)
            let width = lineWidth ?? max(3, size / 11)
            let style = StrokeStyle(lineWidth: width, lineCap: .round)
            ZStack {
                Circle()
                    .stroke(.white.opacity(0.14), style: StrokeStyle(lineWidth: width))
                Circle()
                    .trim(from: 0, to: min(1, max(0, fraction)))   // exactly 0 → no arc (no floating cap)
                    .stroke(tint, style: style)
                    .rotationEffect(.degrees(-90))
                    .shadow(color: tint.opacity(0.35), radius: width * 0.5)
            }
            .padding(width / 2)
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .aspectRatio(1, contentMode: .fit)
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
