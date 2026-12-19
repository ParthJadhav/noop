import SwiftUI
import CoreText

// The look: a soft paper sheet (warm near-black in dark mode); plain tiles on it; ink type in
// Jost; pastel tiles for the day's scores. Everything else in this package reads its colours from
// `StrandPalette`, whose surface values come from here.

/// The sheet: one colour on every screen, the widgets and the app icon.
public enum SkinSheet {
    /// Paper in light mode, warm near-black in dark mode.
    public static let base = Color(light: "#F4F2EE", dark: "#141312")
    /// The sheet as a fill, for the places that take a `ShapeStyle`.
    public static let lit = base
}

/// The backdrop of every screen.
public struct SkinBackdrop: View {
    public init() {}
    public var body: some View {
        SkinSheet.base
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// A tile's fill and edge: solid, no gradient.
public enum SkinGlass {
    public static let fill = Color(light: "#FFFFFF", dark: "#201F1D")
    public static let edge = Color(light: "#ECE8E1", dark: "#FFFFFF12")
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
    @Environment(\.colorScheme) private var scheme

    public init(fraction: Double, tint: Color = StrandPalette.textPrimary) {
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
                SkinMarks(count: count, fraction: 1, length: width * 1.8).stroke(StrandPalette.track, style: line)
                SkinMarks(count: count, fraction: fraction, length: width * 1.8).stroke(tint, style: line)
                    .shadow(color: tint.opacity(scheme == .dark ? 0.7 : 0), radius: width)   // the lit marks glow in their own colour, on the dark sheet only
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
