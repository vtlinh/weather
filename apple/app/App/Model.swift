import CoreLocation
import Network
import os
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
            let hasWidget = (try? found.get())?.isEmpty == false
            let probe = (try? found.get())?.map { "\($0.kind) \($0.family)" }.joined(separator: ", ") ?? "failed"
            var lines = ["app [\(probe)]"]
            let center = "com.apple.notificationcenterui"
            func has(_ value: Any?) -> String {
                guard let value else { return "nil" }
                let bytes = (try? PropertyListSerialization.data(fromPropertyList: value, format: .binary, options: 0)) ?? Data()
                return "\(bytes.count) bytes, ours \(bytes.range(of: Data("vu.linh.weather".utf8)) != nil)"
            }
            CFPreferencesAppSynchronize(center as CFString)
            lines.append("prefs widgets " + has(CFPreferencesCopyAppValue("widgets" as CFString, center as CFString)))
            lines.append("prefs keys \(CFPreferencesCopyKeyList(center as CFString, kCFPreferencesCurrentUser, kCFPreferencesAnyHost) as Any)".replacingOccurrences(of: "\n", with: " "))
            let list = CGWindowListCopyWindowInfo([.optionAll], kCGNullWindowID) as? [[String: Any]] ?? []
            for window in list where (window["kCGWindowLayer"] as? Int ?? 0) < -2_147_483_000 {
                let bounds = window["kCGWindowBounds"] as? [String: Any] ?? [:]
                lines.append("window \(window["kCGWindowNumber"] ?? "") \(window["kCGWindowOwnerName"] ?? "") \(window["kCGWindowLayer"] ?? "") name \(window["kCGWindowName"] ?? "-") on \(window["kCGWindowIsOnscreen"] ?? 0) \(bounds["Width"] ?? "")x\(bounds["Height"] ?? "") at \(bounds["X"] ?? "")")
            }
            if UserDefaults.standard.bool(forKey: "probeFile") {
                let home = FileManager.default.homeDirectoryForCurrentUser.path
                for path in ["/Library/Preferences/\(center).plist", "/Library/Containers/\(center)/Data/Library/Preferences/\(center).plist"] {
                    do { lines.append("file \(path) \(try Data(contentsOf: URL(fileURLWithPath: home + path)).range(of: Data("vu.linh.weather".utf8)) != nil)") }
                    catch { lines.append("file \(path) \(error.localizedDescription)") }
                }
            }
            for line in lines { Logger(subsystem: "probe", category: "probe").notice("PROBE \(line, privacy: .public)") }
            Task { @MainActor in if self.hasWidget != hasWidget { self.hasWidget = hasWidget } }
        }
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
            if self.isOutdated { self.changedByPerson() }
        }
    }

    private func showNewWeather() {
        changed()
        run({ weather.refreshWarnings() }) { self.changed() }
    }

    /// After the person changed a setting or a place.
    func changedByPerson() {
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
