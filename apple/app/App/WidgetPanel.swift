import AppKit

/// Only the widget, without anything around it. It opens from the menu bar, until a click somewhere else.
final class WidgetPanel: NSPanel {
    private var clicksElsewhere: Any?

    init(showSettings: @escaping () -> Void) {
        super.init(
            contentRect: NSRect(origin: .zero, size: WidgetSurface.designSize),
            styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: true
        )
        contentView = WidgetSurface(showSettings: showSettings)
        level = .popUpMenu
        collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        isReleasedWhenClosed = false
        hidesOnDeactivate = false
        backgroundColor = .clear
        isOpaque = false
        hasShadow = false
        // Else a click where the widget is see-through would go to what is behind it.
        ignoresMouseEvents = false
    }

    override var canBecomeKey: Bool { true }

    func open(below button: NSView) {
        guard let window = button.window, let screen = window.screen else { return }
        let room = screen.visibleFrame.insetBy(dx: 8, dy: 0)
        var size = WidgetSurface.designSize
        size.width = min(size.width, room.width)
        let left = min(max(window.frame.midX - size.width / 2, room.minX), room.maxX - size.width)
        setFrame(NSRect(origin: NSPoint(x: left, y: window.frame.minY - size.height - 6), size: size), display: true)
        makeKeyAndOrderFront(nil)
        clicksElsewhere = NSEvent.addGlobalMonitorForEvents(matching: [.leftMouseDown, .rightMouseDown]) { [weak self] _ in
            self?.close()
        }
    }

    override func close() {
        super.close()
        clicksElsewhere.map(NSEvent.removeMonitor)
        clicksElsewhere = nil
    }

    /// The Escape key.
    override func cancelOperation(_ sender: Any?) { close() }
}
