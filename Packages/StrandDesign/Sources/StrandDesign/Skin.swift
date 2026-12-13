import SwiftUI
import CoreText

// The look: one dark sheet in the colour of the part of the day, lit from the top; white type in
// Jost; tiles lit the same way; gauges drawn as a ring of short marks. Everything else in this package
// reads its colours from `StrandPalette`, whose values come from here.

/// A part of the day and its sheet colour, picked by the clock.
public enum SkinSheet: Int, CaseIterable, Sendable {
    case dawn = 0x171C34, day = 0x321611, afternoon = 0x34181F, dusk = 0x28111D, night = 0x090E19

    public init(hour: Int) {
        switch hour {
        case 5..<7:   self = .dawn
        case 7..<15:  self = .day
        case 15..<18: self = .afternoon
        case 18..<20: self = .dusk
        default:      self = .night
        }
    }

    public static var now: SkinSheet { SkinSheet(hour: Calendar.current.component(.hour, from: Date())) }

    /// The flat colour lifted `light` of the way to white.
    public func color(light: Double = 0) -> Color {
        func lift(_ shift: Int) -> Double {
            let part = Double(rawValue >> shift & 0xFF) / 255
            return part + (1 - part) * light
        }
        return Color(.sRGB, red: lift(16), green: lift(8), blue: lift(0), opacity: 1)
    }

    /// 12% white at the top of the screen, fading evenly to 5% at the foot.
    public var lit: LinearGradient {
        LinearGradient(colors: [color(light: 0.12), color(light: 0.05)], startPoint: .top, endPoint: .bottom)
    }
}

/// The backdrop of every screen.
public struct SkinBackdrop: View {
    public init() {}
    public var body: some View {
        // Moves to the next sheet while the app is open.
        TimelineView(.everyMinute) { _ in SkinSheet.now.lit }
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
