import Combine
import Foundation
import ServiceManagement

/// Everything the person set, in a file among their dotfiles, for the next Mac.
@MainActor
final class SettingsFile {
    static let shared = SettingsFile()

    private let file = FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".config/weather-by-vu/settings.json")
    /// What the file and the app both have.
    private var known: String?
    private var changes: AnyCancellable?

    func start() {
        read()
        if !FileManager.default.fileExists(atPath: file.path) { write() }
        changes = UserDefaults.standard.publisher(for: \.showsInMenuBar).dropFirst().sink { [weak self] _ in
            DispatchQueue.main.async { self?.write() }
        }
    }

    /// Does nothing unless someone else changed the file.
    func read() {
        guard let text = try? String(contentsOf: file, encoding: .utf8), text != known else { return }
        known = text
        guard let own = weather.readSettings(text: text) else { return }
        if let shows = own["shows_in_menu_bar"]?.boolValue { UserDefaults.standard.showsInMenuBar = shows }
        if let opens = own["opens_at_login"]?.boolValue, opens != opensAtLogin { try? open(atLogin: opens) }
        Model.shared.useSettings()
    }

    func write() {
        let text = weather.settingsText(own: [
            "shows_in_menu_bar": KotlinBoolean(bool: UserDefaults.standard.showsInMenuBar),
            "opens_at_login": KotlinBoolean(bool: opensAtLogin),
        ])
        guard text != known else { return }
        // Who keeps dotfiles often has only a link here, which has to stay.
        let target = file.resolvingSymlinksInPath()
        do {
            try FileManager.default.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            try text.write(to: target, atomically: true, encoding: .utf8)
            known = text
        } catch {
            Model.shared.status = error.localizedDescription
        }
    }

    var opensAtLogin: Bool { SMAppService.mainApp.status == .enabled }

    func open(atLogin isOn: Bool) throws {
        if isOn { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() }
    }
}
