import AppKit

/// Replaces this app with the newest one that GitHub has.
@MainActor
final class Updates: ObservableObject {
    private struct Version: Decodable {
        let versionCode: Int
        let versionName: String
    }

    private static let folder = "https://github.com/vtlinh/weather/releases/download/mac-latest/"

    @Published private var ready: Version?
    /// The newest version's file, as it came.
    @Published private var published: String?
    @Published private(set) var isInstalling = false

    private let installed = Version(
        versionCode: Int(Bundle.main.infoDictionary!["CFBundleVersion"] as! String)!,
        versionName: Bundle.main.infoDictionary!["CFBundleShortVersionString"] as! String
    )

    var installedText: String { weather.text(name: "version", value: installed.versionName) }

    /// What each version brought, newest first.
    var releases: [Release] {
        let installed = try! String(contentsOf: Bundle.main.url(forResource: "releases", withExtension: "json")!, encoding: .utf8)
        return weather.releases(installed: installed, published: published)
    }

    /// A new issue on GitHub, which says at its end what the person has.
    var featureRequest: URL {
        let system = ProcessInfo.processInfo.operatingSystemVersion
        var issue = URLComponents(string: "https://github.com/vtlinh/weather/issues/new")!
        issue.queryItems = [
            URLQueryItem(
                name: "body",
                value: "\n\nMac, macOS \(system.majorVersion).\(system.minorVersion), version \(installed.versionName)"
            )
        ]
        return issue.url!
    }

    var actionText: String? {
        ready.map { weather.text(name: isInstalling ? "installing_update" : "install_update", value: $0.versionName) }
    }

    func check() {
        Task {
            var request = URLRequest(url: URL(string: Self.folder + "version.json")!)
            request.cachePolicy = .reloadIgnoringLocalCacheData
            guard let (data, _) = try? await URLSession.shared.data(for: request),
                let newest = try? JSONDecoder().decode(Version.self, from: data)
            else { return }
            published = String(decoding: data, as: UTF8.self)
            ready = newest.versionCode > installed.versionCode ? newest : nil
        }
    }

    func install() {
        isInstalling = true
        Task {
            do {
                let app = Bundle.main.bundleURL
                try await replace(app)
                try await run("/usr/bin/open", "-n", app.path)
                NSApp.terminate(nil)
            } catch {
                isInstalling = false
                Model.shared.status = weather.text(name: "update_failed")
            }
        }
    }

    /// Quitting before it returns would leave the files of the download behind.
    private func replace(_ app: URL) async throws {
        let (zip, _) = try await URLSession.shared.download(from: URL(string: Self.folder + "Weather.zip")!)
        let folder = try FileManager.default.url(
            for: .itemReplacementDirectory, in: .userDomainMask, appropriateFor: app, create: true
        )
        defer { [zip, folder].forEach { try? FileManager.default.removeItem(at: $0) } }
        try await run("/usr/bin/ditto", "-xk", zip.path, folder.path)
        let new = folder.appendingPathComponent("Weather.app")
        // Also when the download was cut short.
        try await run("/usr/bin/codesign", "--verify", "--deep", "--strict", new.path)
        _ = try FileManager.default.replaceItemAt(app, withItemAt: new)
    }

    private func run(_ program: String, _ arguments: String...) async throws {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: program)
        process.arguments = arguments
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            process.terminationHandler = {
                $0.terminationStatus == 0 ? done.resume() : done.resume(throwing: CocoaError(.executableLoad))
            }
            do { try process.run() } catch { done.resume(throwing: error) }
        }
    }
}
