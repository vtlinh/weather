import Combine
import SwiftUI

/// The widget, which draws itself again whenever something changes, moves and can be clicked.
final class WidgetSurface: NSView {
    /// As wide as the widget is meant to be, in points.
    static let designWidth = 440.0

    static var designSize: NSSize { NSSize(width: designWidth, height: weather.designHeight) }

    /// What a click opens that isn't on anything else. Without it, such a click does nothing.
    private let showSettings: (() -> Void)?
    private var start = Start()
    private var drawing: Drawing?
    private var changes: [AnyCancellable] = []
    private var isWaiting = false

    init(showSettings: (() -> Void)? = nil) {
        self.showSettings = showSettings
        super.init(frame: NSRect(origin: .zero, size: Self.designSize))
        let root = CALayer()
        root.isGeometryFlipped = true
        layer = root
        wantsLayer = true
        let covering = NotificationCenter.default.publisher(for: NSWindow.didChangeOcclusionStateNotification)
        changes = [
            Model.shared.objectWillChange.sink { [weak self] in self?.drawSoon() },
            covering.sink { [weak self] in if $0.object as? NSWindow === self?.window { self?.drawSoon() } },
        ]
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override var isFlipped: Bool { true }

    override func setFrameSize(_ newSize: NSSize) {
        super.setFrameSize(newSize)
        drawSoon()
    }

    override func viewDidMoveToWindow() { drawSoon() }

    override func viewDidChangeEffectiveAppearance() { drawSoon() }

    override func viewDidChangeBackingProperties() { drawSoon() }

    /// Once for all that changes at the same time, and after it has.
    private func drawSoon() {
        guard !isWaiting else { return }
        isWaiting = true
        DispatchQueue.main.async {
            self.isWaiting = false
            self.draw()
        }
    }

    private func draw() {
        // Nothing should move, or be drawn, where nobody can see it.
        guard let window, window.occlusionState.contains(.visible), bounds.width > 0 else {
            layer?.sublayers = nil
            return
        }
        let scale = window.backingScaleFactor
        let drawing = weather.drawLayers(
            time: Date().timeIntervalSince1970,
            width: bounds.width,
            height: bounds.height,
            scale: scale,
            isNight: effectiveAppearance.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua,
            firstDay: Int32(start.day),
            firstHour: Int32(start.hour),
            mayMove: !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion,
            isRefreshing: Model.shared.isRefreshing
        )
        self.drawing = drawing
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer?.sublayers = drawing.layers.map { CALayer.showing($0, scale: scale) }
        CATransaction.commit()
        setAccessibilityElement(true)
        setAccessibilityRole(.group)
        setAccessibilityLabel(drawing.description_)
        setAccessibilityChildren(drawing.clicks.map { ClickElement(area: $0, surface: self) })
    }

    // Its window need not be in front for it.
    override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }

    // Without it, no "mouseUp" follows.
    override func mouseDown(with event: NSEvent) {}

    override func mouseUp(with event: NSEvent) { click(at: convert(event.locationInWindow, from: nil)) }

    private func click(at point: NSPoint) {
        guard bounds.contains(point) else { return }
        // Of those that lie over each other, the last one is in front.
        let area = drawing?.clicks.last { $0.frame(in: bounds.size).contains(point) }
        click(area?.action ?? "settings")
    }

    fileprivate func click(_ action: String) {
        if let next = Start(action: action) {
            start = next
            return drawSoon()
        }
        switch action {
        case "next_place":
            weather.showNextPlace()
            start = Start()
            Model.shared.changed()
        case "refresh": Model.shared.refresh()
        default: showSettings?()
        }
    }
}

/// Something to click on, for someone who can't see it.
private final class ClickElement: NSAccessibilityElement {
    private let action: String
    private weak var surface: WidgetSurface?

    init(area: ClickArea, surface: WidgetSurface) {
        action = area.action
        self.surface = surface
        super.init()
        setAccessibilityRole(.button)
        setAccessibilityLabel(area.description_)
        setAccessibilityParent(surface)
        let place = area.frame(in: surface.bounds.size)
        // Counted from below here.
        setAccessibilityFrameInParentSpace(
            NSRect(x: place.minX, y: surface.bounds.height - place.maxY, width: place.width, height: place.height)
        )
    }

    override func accessibilityPerformPress() -> Bool {
        MainActor.assumeIsolated { surface?.click(action) }
        return true
    }
}

extension ClickArea {
    fileprivate func frame(in room: NSSize) -> NSRect {
        NSRect(x: x * room.width, y: y * room.height, width: width * room.width, height: height * room.height)
    }
}

extension CALayer {
    /// What the shared code drew, moving as it says.
    fileprivate static func showing(_ drawn: DrawnLayer, scale: CGFloat) -> CALayer {
        let layer = CALayer()
        layer.anchorPoint = .zero
        layer.frame = CGRect(x: drawn.x, y: drawn.y, width: drawn.width, height: drawn.height)
        layer.opacity = Float(drawn.opacity)
        layer.allowsGroupOpacity = true
        layer.cornerRadius = drawn.cornerRadius
        layer.masksToBounds = drawn.isCut
        if let png = drawn.png, let picture = NSBitmapImageRep(data: png)?.cgImage {
            layer.addSublayer(.tiles(of: picture, size: CGSize(width: drawn.tileWidth, height: drawn.tileHeight), filling: layer.bounds.size))
        }
        drawn.layers.forEach { layer.addSublayer(.showing($0, scale: scale)) }
        if let movement = drawn.movement { layer.move(movement) }
        return layer
    }

    /// The picture again and again, beside and below itself.
    private static func tiles(of picture: CGImage, size: CGSize, filling room: CGSize) -> CALayer {
        let tile = CALayer()
        tile.frame = CGRect(origin: .zero, size: size)
        tile.contents = picture
        let row = CAReplicatorLayer()
        row.instanceCount = max(1, Int((room.width / size.width).rounded(.up)))
        row.instanceTransform = CATransform3DMakeTranslation(size.width, 0, 0)
        row.addSublayer(tile)
        let all = CAReplicatorLayer()
        all.instanceCount = max(1, Int((room.height / size.height).rounded(.up)))
        all.instanceTransform = CATransform3DMakeTranslation(0, size.height, 0)
        all.addSublayer(row)
        return all
    }

    private func move(_ movement: Movement) {
        let turning = CAKeyframeAnimation(keyPath: #keyPath(CALayer.transform))
        turning.values = movement.poses.map {
            CATransform3DMakeAffineTransform(CGAffineTransform(a: $0.a, b: $0.b, c: $0.c, d: $0.d, tx: $0.x, ty: $0.y))
        }
        let fading = CAKeyframeAnimation(keyPath: #keyPath(CALayer.opacity))
        fading.values = movement.poses.map { $0.opacity * Double(opacity) }
        for animation in [turning, fading] {
            animation.duration = movement.seconds
            animation.repeatCount = .infinity
            // Long ago, so that it goes on where it was after the widget is drawn again. 0 would mean now.
            animation.beginTime = 0.001
            add(animation, forKey: animation.keyPath)
        }
    }
}
