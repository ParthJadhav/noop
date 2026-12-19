//  LiquidPrimitives.swift
//
//  The gauge, the bar and the heart-rate line every screen shares, drawn flat. The names come from the
//  earlier liquid design, so the call sites are unchanged.

import SwiftUI
import StrandDesign

// MARK: - Views

/// A ring of marks. `value` is 0...1 (nil = no data). `animated` lets it fill on a change of value.
struct LiquidVessel: View {
    let value: Double?
    let tint: Color
    var animated: Bool = true

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        SkinDial(fraction: value ?? 0, tint: tint)
            .animation(animated && !reduceMotion ? .easeOut(duration: 0.9) : nil, value: value)
    }
}

/// A horizontal bar filled to `frac` (0...1).
struct LiquidTube: View {
    let frac: Double
    let tint: Color
    var height: CGFloat = 14
    var animated: Bool = true

    var body: some View {
        // The bar is thin; the caller's height is kept as the room around it.
        let bar = min(height, 6)
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(StrandPalette.textPrimary.opacity(0.08))
                if frac > 0 {
                    Capsule().fill(tint).frame(width: max(bar, geo.size.width * min(1, frac)))
                }
            }
        }
        .frame(height: bar)
        .frame(height: height)
    }
}

/// The heart-rate line. `bpm` is the recent series, drawn once it has two values.
struct LiquidThread: View {
    let bpm: [Double]
    var tint: Color = StrandPalette.textPrimary
    var height: CGFloat = 96
    var animated: Bool = true

    var body: some View {
        Canvas { context, size in
            guard bpm.count >= 2, let low = bpm.min(), let high = bpm.max() else { return }
            let pad = 6.0, span = max(10, high - low)
            func point(_ i: Int) -> CGPoint {
                CGPoint(x: pad + Double(i) * (size.width - 2 * pad) / Double(bpm.count - 1),
                        y: size.height - pad - (bpm[i] - low) / span * (size.height - 2 * pad))
            }
            var line = Path()
            line.addLines(bpm.indices.map(point))
            context.stroke(line, with: .color(tint), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
            let end = point(bpm.count - 1)
            context.fill(Path(ellipseIn: CGRect(x: end.x - 4, y: end.y - 4, width: 8, height: 8)), with: .color(tint))
        }
        .frame(height: height)
    }
}

// MARK: - Shared liquid components (cross-platform: used by Today AND the other liquid screens on iOS + mac)

extension View {
    /// A light selection/impact haptic, available only where `sensoryFeedback` is (iOS 17 / macOS 14);
    /// a no-op below that so the liquid primitives still compile on the macOS 13 deployment target.
    @ViewBuilder func liquidTapHaptic(trigger: some Equatable) -> some View {
        if #available(iOS 17.0, macOS 14.0, *) {
            self.sensoryFeedback(.impact(weight: .light), trigger: trigger)
        } else {
            self
        }
    }

    /// A selection tick (e.g. the WHOOP-style day change), guarded so it compiles on macOS 13.
    @ViewBuilder func liquidSelectionHaptic(trigger: some Equatable) -> some View {
        if #available(iOS 17.0, macOS 14.0, *) {
            self.sensoryFeedback(.selection, trigger: trigger)
        } else {
            self
        }
    }

    /// A firmer medium impact (e.g. the pull-to-refresh release), guarded for the macOS 13 target.
    @ViewBuilder func liquidMediumHaptic(trigger: some Equatable) -> some View {
        if #available(iOS 17.0, macOS 14.0, *) {
            self.sensoryFeedback(.impact(weight: .medium), trigger: trigger)
        } else {
            self
        }
    }
}

/// The "this card was pressed" response for any tappable liquid card — a small settle inward plus a
/// touch of dimming. Cheap (a transform), so it's free on static cards and makes every tap feel physical.
struct LiquidPressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.975 : 1)
            .opacity(configuration.isPressed ? 0.86 : 1)
            .animation(.easeOut(duration: 0.16), value: configuration.isPressed)
    }
}

/// A number that animates to its value: SwiftUI interpolates `animatableData`, so the shown integer rolls
/// smoothly frame-by-frame whenever `value` changes inside a `withAnimation` block.
struct CountUpNumber: View, Animatable {
    var value: Double
    var font: Font
    var animatableData: Double {
        get { value }
        set { value = newValue }
    }
    var body: some View {
        Text("\(Int(value.rounded()))").font(font).monospacedDigit()
    }
}
