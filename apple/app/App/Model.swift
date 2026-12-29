import CoreLocation
import Network
import SwiftUI
import WidgetKit
import notify

/// Keeps the weather new, and tells all that shows it.
@MainActor
final class Model: NSObject, ObservableObject {
    static let shared = Model()

    /// Goes up whenever there may be something else to show.
    @Published private(set) var version = 0
    @Published private(set) var isRefreshing = false

    /// Whether the desktop has one of the app's widgets. Nil until that is known.
    @Published private(set) var hasWidget: Bool?
    /// One, as long as nobody could look.
    private var widgets = 1
    private var isOneMissing = false

    /// How the last thing the person asked for went.
    @Published var status: String?

    /// What asks the internet, one after the other.
    private let queue = DispatchQueue(label: "vu.linh.weather", qos: .utility)
    private let network = NWPathMonitor()
    private let locations = CLLocationManager()

    /// Whether the person changed something while the weather of before was on its way.
    private var isOutdated = false

    /// After a failure, not before this.
    private var retryAt = Date.distantPast
    private static let retryAfter: TimeInterval = 5 * 60

    func start() {
        locations.delegate = self
        locations.desiredAccuracy = kCLLocationAccuracyHundredMeters
        network.pathUpdateHandler = { path in
            guard path.status == .satisfied else { return }
            Task { @MainActor in self.wakeUp() }
        }
        network.start(queue: .main)
        NSWorkspace.shared.notificationCenter.addObserver(
            forName: NSWorkspace.didWakeNotification, object: nil, queue: .main
        ) { _ in Task { @MainActor in self.wakeUp() } }
        var token: Int32 = 0
        notify_register_dispatch("vu.linh.weather.changed", &token, .main) { _ in
            Task { @MainActor in self.version += 1 }
        }
        // Whether things may move is one of these.
        NSWorkspace.shared.notificationCenter.addObserver(
            forName: NSWorkspace.accessibilityDisplayOptionsDidChangeNotification, object: nil, queue: .main
        ) { _ in Task { @MainActor in self.version += 1 } }
        // The hour, or how old the weather is, may be another one.
        let timer = Timer(timeInterval: 60, repeats: true) { _ in
            Task { @MainActor in
                self.version += 1
                SettingsFile.shared.read()
                self.refreshIfDue()
            }
        }
        timer.tolerance = 10
        RunLoop.main.add(timer, forMode: .common)
    }

    private func wakeUp() {
        retryAt = .distantPast
        locate()
        refreshIfDue()
    }

    /// Apple doesn't tell when the person adds a widget or removes it.
    func lookForWidget() {
        WidgetCenter.shared.getCurrentConfigurations { found in
            let isNamed = (try? found.get())?.isEmpty == false
            Task { @MainActor in self.found(isNamed: isNamed) }
        }
    }

    /// Until the next login, Apple goes on naming a widget that was removed. So what counts is whether one is to be seen.
    private func found(isNamed: Bool) {
        guard isNamed else { return set(widgets: 0) }
        guard let count = widgetsOnDesktop() else {
            if hasWidget == nil { set(widgets: widgets) }
            return
        }
        let isHidden = !UserDefaults.standard.showsInMenuBar
        if isHidden && count < widgets {
            // Not at once, because one is gone for a moment while the person drags it, and all are after the login.
            isOneMissing.toggle()
            if isOneMissing { return }
            // It can also be another app's. Then the person can hide the menu bar item again.
            if count > 0 { UserDefaults.standard.showsInMenuBar = true }
        }
        set(widgets: count)
    }

    private func set(widgets count: Int) {
        isOneMissing = false
        widgets = count
        if hasWidget != (count > 0) { hasWidget = count > 0 }
    }

    /// How many could be this app's, which has no small ones. Without permission to record the screen, macOS doesn't say
    /// more about them. Nil while the desktop is out of view, as behind an app that fills the screen.
    private func widgetsOnDesktop() -> Int? {
        let windows = CGWindowListCopyWindowInfo(.optionOnScreenOnly, kCGNullWindowID) as? [[CFString: Any]] ?? []
        func widths(of app: String) -> [Double] {
            let id = NSRunningApplication.runningApplications(withBundleIdentifier: app).first?.processIdentifier
            return windows.filter { $0[kCGWindowOwnerPID] as? pid_t == id && ($0[kCGWindowLayer] as? Int ?? 0) < 0 }
                .compactMap { ($0[kCGWindowBounds] as? [String: Double])?["Width"] }
        }
        guard !widths(of: "com.apple.finder").isEmpty else { return nil }
        return widths(of: "com.apple.notificationcenterui").filter { $0 > 250 }.count
    }

    /// Shows what is new now, in the widgets too.
    func changed() {
        version += 1
        WidgetCenter.shared.reloadAllTimelines()
    }

    /// Runs `work` away from what the person sees, and then `show` with its result.
    func run<T>(_ work: @escaping () -> T, then show: @escaping @MainActor (T) -> Void) {
        queue.async {
            let result = work()
            Task { @MainActor in show(result) }
        }
    }

    func refreshIfDue() {
        guard !isRefreshing && weather.isRefreshDue && Date() >= retryAt else { return }
        locate()
        // Without a place there is nothing to refresh yet.
        if weather.hasPlace { refresh() }
    }

    /// With `isAsked`, says how it went.
    func refresh(isAsked: Bool = false) {
        guard !isRefreshing else { return }
        isRefreshing = true
        status = nil
        run({ weather.refreshWeather() }) { isRefreshed in
            self.isRefreshing = false
            self.retryAt = isRefreshed ? .distantPast : Date() + Self.retryAfter
            if isAsked { self.status = weather.text(name: isRefreshed ? "weather_refreshed" : "showing_saved_weather") }
            self.showNewWeather()
            if self.isOutdated { self.useSettings() }
        }
    }

    private func showNewWeather() {
        changed()
        run({ weather.refreshWarnings() }) { self.changed() }
    }

    /// After the person changed a setting or a place.
    func changedByPerson() {
        SettingsFile.shared.write()
        useSettings()
    }

    /// After any of them changed.
    func useSettings() {
        if !weather.followsLocation { locations.stopMonitoringSignificantLocationChanges() }
        isOutdated = isRefreshing
        retryAt = .distantPast
        changed()
        refreshIfDue()
    }
}

// Where the Mac is.
extension Model: CLLocationManagerDelegate {
    func followLocation() {
        weather.followLocation()
        changedByPerson()
        locate()
    }

    func stopFollowingLocation() {
        weather.stopFollowingLocation()
        changedByPerson()
    }

    private func locate() {
        guard weather.followsLocation else { return }
        switch locations.authorizationStatus {
        case .authorizedAlways:
            locations.startMonitoringSignificantLocationChanges()
            locations.requestLocation()
        case .notDetermined: locations.requestWhenInUseAuthorization()
        default: status = weather.text(name: "location_denied")
        }
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        Task { @MainActor in self.locate() }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations found: [CLLocation]) {
        guard let place = found.last?.coordinate else { return }
        Task { @MainActor in
            // Turned off meanwhile.
            guard weather.followsLocation else { return }
            self.run({ weather.moveTo(latitude: place.latitude, longitude: place.longitude) }) { _ in
                self.showNewWeather()
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor in
            if !weather.hasPlace { self.status = weather.text(name: "location_not_found") }
        }
    }
}
