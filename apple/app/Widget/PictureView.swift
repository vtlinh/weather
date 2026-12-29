import SwiftUI
import WidgetKit

/// The widget as the shared code draws it, with something to click on wherever it says so.
struct PictureView<Target: View>: View {
    let picture: Picture
    @ViewBuilder let target: (ClickArea) -> Target

    /// In its own colors, also when the person wants all widgets clear or tinted.
    @ViewBuilder private var image: some View {
        let image = Image(nsImage: NSImage(data: picture.png)!).resizable()
        if #available(macOS 15, *) { image.widgetAccentedRenderingMode(.fullColor) } else { image }
    }

    var body: some View {
        image
            .accessibilityLabel(picture.description_)
            .overlay {
                GeometryReader { space in
                    ForEach(picture.clicks, id: \.action) { area in
                        target(area)
                            .accessibilityLabel(area.description_)
                            .frame(width: area.width * space.size.width, height: area.height * space.size.height)
                            .offset(x: area.x * space.size.width, y: area.y * space.size.height)
                    }
                }
            }
    }
}

/// Nothing to see, but all of it can be clicked.
struct ClickableArea: View {
    var body: some View {
        Color.clear.contentShape(Rectangle())
    }
}
