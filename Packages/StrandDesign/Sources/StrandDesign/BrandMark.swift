import SwiftUI

// MARK: - BrandMark — noop's open ring and core dot, drawn in a thick white stroke
//
// Same drawing as the app icon. Everything scales from `size`.

public struct BrandMark: View {

    /// Edge length of the square mark; everything scales from this.
    public var size: CGFloat

    public init(size: CGFloat = 120) {
        self.size = size
    }

    public var body: some View {
        ZStack {
            Circle().fill(SkinGlass.fill)
            Circle().strokeBorder(SkinGlass.edge, lineWidth: max(1, size * 0.008))
            Circle().trim(from: 0, to: 0.83)
                .stroke(StrandPalette.textPrimary, style: StrokeStyle(lineWidth: size * 0.07, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .frame(width: size * 0.47, height: size * 0.47)
            Circle().fill(StrandPalette.textPrimary).frame(width: size * 0.16, height: size * 0.16)
        }
        .frame(width: size, height: size)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("NOOP"))
        .accessibilityAddTraits(.isImage)
    }
}

#if DEBUG
#Preview("BrandMark — sizes") {
    VStack(spacing: 40) {
        BrandMark(size: 120)
        HStack(spacing: 28) {
            BrandMark(size: 72)
            BrandMark(size: 44)
            BrandMark(size: 28)
        }
    }
    .padding(48)
    .frame(width: 420, height: 460)
    .background(StrandPalette.surfaceBase)
    .preferredColorScheme(.dark)
}
#endif
