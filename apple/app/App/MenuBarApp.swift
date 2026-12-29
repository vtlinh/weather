import Combine
import SwiftUI

/// The icon and temperature in the menu bar, what a click on them shows, and the window with the settings.
@main
@MainActor
final class MenuBarApp: NSObject, NSApplicationDelegate {
    /// Held here, because the application itself only holds it weakly.
    private static let delegate = MenuBarApp()

    static func main() {
        NSApplication.shared.delegate = delegate
        NSApplication.shared.run()
    }

    private let item = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
    private let popover = NSPopover()
    private var window: NSWindow?
    private var changes: [Any] = []

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.mainMenu = mainMenu()
        popover.behavior = .transient
        popover.contentViewController = NSHostingController(
            rootView: PopoverView { [weak self] in self?.showSettings() }
        )
        let button = item.button!
        button.imagePosition = .imageLeading
        button.target = self
        button.action = #selector(togglePopover)
        changes = [
            Model.shared.$version.sink { [weak self] _ in
                // Once it has changed, not just before.
                DispatchQueue.main.async { self?.showSummary() }
            },
            // The menu bar is dark or light by the wallpaper below it.
            button.observe(\.effectiveAppearance) { [weak self] _, _ in
                DispatchQueue.main.async { self?.showSummary() }
            },
        ]
        Model.shared.start()
        if !weather.hasPlace && !weather.followsLocation { showSettings() }
    }

    /// Nobody sees it, but without it no text field knows Command-V and the like.
    private func mainMenu() -> NSMenu {
        let edit = NSMenu()
        edit.addItem(withTitle: "Undo", action: Selector(("undo:")), keyEquivalent: "z")
        edit.addItem(withTitle: "Cut", action: #selector(NSText.cut), keyEquivalent: "x")
        edit.addItem(withTitle: "Copy", action: #selector(NSText.copy(_:)), keyEquivalent: "c")
        edit.addItem(withTitle: "Paste", action: #selector(NSText.paste), keyEquivalent: "v")
        edit.addItem(withTitle: "Select All", action: #selector(NSText.selectAll), keyEquivalent: "a")
        edit.addItem(withTitle: "Close", action: #selector(NSWindow.performClose), keyEquivalent: "w")
        edit.addItem(withTitle: "Quit", action: #selector(NSApplication.terminate), keyEquivalent: "q")
        let menu = NSMenu()
        menu.addItem(withTitle: "Edit", action: nil, keyEquivalent: "").submenu = edit
        return menu
    }

    /// As when the person opens the app again, which has no other window.
    func applicationShouldHandleReopen(_ app: NSApplication, hasVisibleWindows: Bool) -> Bool {
        showSettings()
        return false
    }

    /// The widget opens the app like this.
    func application(_ application: NSApplication, open urls: [URL]) { showSettings() }

    private func showSummary() {
        let button = item.button!
        let isNight = button.effectiveAppearance.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua
        let summary = weather.summary(time: Date().timeIntervalSince1970, isNight: isNight)
        let image = summary.flatMap { NSImage(data: $0.icon) }
            ?? NSImage(systemSymbolName: "cloud.sun", accessibilityDescription: nil)!
        if summary != nil { image.size = NSSize(width: 20, height: 20) }
        button.image = image
        button.title = summary?.temperature ?? ""
        button.toolTip = summary?.description_
        button.setAccessibilityLabel(summary.map { "\($0.description_), \($0.temperature)" })
    }

    @objc private func togglePopover() {
        if popover.isShown { return popover.performClose(nil) }
        let button = item.button!
        // Else it first opens for another size, and keeps that distance from the menu bar.
        if let size = popover.contentViewController?.view.fittingSize { popover.contentSize = size }
        popover.show(relativeTo: button.bounds, of: button, preferredEdge: .minY)
        popover.contentViewController?.view.window?.makeKey()
        Model.shared.refreshIfDue()
    }

    private func showSettings() {
        popover.performClose(nil)
        if window == nil {
            let window = NSWindow(contentViewController: NSHostingController(rootView: SettingsView()))
            window.title = weather.text(name: "app_name")
            window.styleMask = [.titled, .closable, .miniaturizable, .resizable]
            window.isReleasedWhenClosed = false
            window.center()
            self.window = window
        }
        NSApp.activate(ignoringOtherApps: true)
        window?.makeKeyAndOrderFront(nil)
    }
}

private struct PopoverView: View {
    let showSettings: () -> Void

    var body: some View {
        VStack(spacing: 8) {
            WidgetView(showSettings: showSettings)
            HStack {
                Button(weather.text(name: "settings"), action: showSettings)
                Spacer()
                Button("Quit") { NSApp.terminate(nil) }
            }
            .buttonStyle(.borderless)
            .padding(.horizontal, 8)
        }
        .padding(8)
    }
}

/// The widget as the desktop shows it, working by itself.
struct WidgetView: View {
    var showSettings: () -> Void = {}
    @ObservedObject private var model = Model.shared
    @State private var start = Start()
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var scale

    /// In points, as wide as the widget is meant to be.
    private static let width = 384.0

    var body: some View {
        let size = CGSize(width: Self.width, height: weather.designHeight)
        let picture = weather.picture(size: size, scale: scale, isNight: colorScheme == .dark, start: start)
        PictureView(picture: picture) { area in
            Button { click(area.action) } label: { ClickableArea() }.buttonStyle(.plain)
        }
        .frame(width: size.width, height: size.height)
    }

    private func click(_ action: String) {
        if let next = Start(action: action) {
            start = next
            return
        }
        switch action {
        case "next_place":
            weather.showNextPlace()
            start = Start()
            model.changed()
        case "refresh": model.refresh()
        default: showSettings()
        }
    }
}
