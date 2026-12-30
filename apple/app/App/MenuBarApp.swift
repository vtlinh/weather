import Combine
import SwiftUI

/// The icon and temperature in the menu bar, the widget that a click on them opens, and the settings.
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
    private lazy var panel = WidgetPanel { [weak self] in self?.showSettings() }
    private var window: NSWindow?
    private var changes: [Any] = []

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.mainMenu = mainMenu()
        let button = item.button!
        button.imagePosition = .imageLeading
        button.target = self
        button.action = #selector(clicked)
        button.sendAction(on: [.leftMouseUp, .rightMouseUp])
        changes = [
            Model.shared.$version.sink { [weak self] _ in
                // Once it has changed, not just before.
                DispatchQueue.main.async { self?.showSummary() }
            },
            // The menu bar is dark or light by the wallpaper below it.
            button.observe(\.effectiveAppearance) { [weak self] _, _ in
                DispatchQueue.main.async { self?.showSummary() }
            },
            // Without a widget either, nothing would be left of the app.
            UserDefaults.standard.publisher(for: \.showsInMenuBar).combineLatest(Model.shared.$hasWidget)
                .sink { [weak self] isWanted, hasWidget in self?.item.isVisible = isWanted || hasWidget == false },
        ]
        Model.shared.start()
        SettingsFile.shared.start()
        if !weather.hasPlace && !weather.followsLocation { showSettings() }
        // Else someone who opens the app would see nothing of it.
        if !wasOpenedByLogin {
            changes.append(
                Model.shared.$hasWidget.compactMap { $0 }.first().receive(on: DispatchQueue.main).sink { [weak self] _ in
                    if self?.item.isVisible == false { self?.showSettings() }
                }
            )
        }
        lookForWidget()
    }

    private func lookForWidget() {
        Model.shared.lookForWidget()
        let timer = Timer(timeInterval: 10, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                let mayHide = !UserDefaults.standard.showsInMenuBar
                if mayHide || self?.window?.isVisible == true { Model.shared.lookForWidget() }
            }
        }
        timer.tolerance = 2
        RunLoop.main.add(timer, forMode: .common)
    }

    /// Only while the app starts.
    private var wasOpenedByLogin: Bool {
        let event = NSAppleEventManager.shared().currentAppleEvent
        return event?.eventID == kAEOpenApplication
            && event?.paramDescriptor(forKeyword: keyAEPropData)?.enumCodeValue == keyAELaunchedAsLogInItem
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

    /// The desktop's widget opens the app like this.
    func application(_ application: NSApplication, open urls: [URL]) { showSettings() }

    @objc private func clicked() {
        if NSApp.currentEvent?.type == .rightMouseUp { return showMenu() }
        if panel.isVisible { return panel.close() }
        panel.open(below: item.button!)
        Model.shared.refreshIfDue()
    }

    private func showMenu() {
        panel.close()
        let menu = NSMenu()
        menu.addItem(withTitle: weather.text(name: "settings"), action: #selector(showSettings), keyEquivalent: "").target = self
        menu.addItem(withTitle: "Quit", action: #selector(NSApplication.terminate), keyEquivalent: "")
        // Only for now, because the item would else show it at every click.
        item.menu = menu
        item.button?.performClick(nil)
        item.menu = nil
    }

    @objc private func showSettings() {
        panel.close()
        if window == nil {
            let window = NSWindow(contentViewController: NSHostingController(rootView: SettingsView()))
            window.title = Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as! String
            window.styleMask = [.titled, .closable, .miniaturizable, .resizable]
            window.isReleasedWhenClosed = false
            window.center()
            self.window = window
        }
        Model.shared.lookForWidget()
        NSApp.activate(ignoringOtherApps: true)
        window?.makeKeyAndOrderFront(nil)
    }
}

extension UserDefaults {
    /// The settings save it under this name.
    @objc dynamic var showsInMenuBar: Bool {
        get { object(forKey: "showsInMenuBar") as? Bool ?? true }
        set { set(newValue, forKey: "showsInMenuBar") }
    }
}
