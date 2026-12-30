import Foundation
import Shared

// The shared code also has a "View", a "Color" and the like, so only this file imports it.
typealias City = Shared.City
typealias ClickArea = Shared.ClickArea
typealias Control = Shared.Control
typealias Drawing = Shared.Drawing
typealias DrawnLayer = Shared.Layer
typealias Favorite = Shared.Favorite
typealias KotlinBoolean = Shared.KotlinBoolean
typealias Movement = Shared.Movement
typealias Part = Shared.Part
typealias Picture = Shared.Picture
typealias Release = Shared.Release
typealias SettingsRow = Shared.SettingsRow
typealias SettingsSection = Shared.SettingsSection
typealias WeatherApp = Shared.WeatherApp

/// All the logic and drawing, in Kotlin. The app and its widget each have one, and share its folder.
let weather = WeatherApp(
    // Asked like this because the widget's own home folder is another one.
    data: String(cString: getpwuid(getuid()).pointee.pw_dir) + "/Library/Application Support/vu.linh.weather",
    resources: Bundle.main.resourcePath! + "/res"
)

/// The first day and hour in view, counted from today and from the next hour.
struct Start: Codable {
    var day = 0
    var hour = 0

    init() {}

    /// Nil when this isn't what an arrow does: "turn/2/0".
    init?(action: String) {
        let parts = action.split(separator: "/")
        guard parts.count == 3, parts[0] == "turn", let day = Int(parts[1]), let hour = Int(parts[2]) else { return nil }
        self.day = day
        self.hour = hour
    }
}

extension WeatherApp {
    func picture(
        at time: Foundation.Date = Foundation.Date(), size: CGSize, scale: CGFloat, isNight: Bool, start: Start = Start(), part: Part = .all
    ) -> Picture {
        draw(
            time: time.timeIntervalSince1970,
            width: size.width,
            height: size.height,
            scale: scale,
            isNight: isNight,
            firstDay: Int32(start.day),
            firstHour: Int32(start.hour),
            part: part
        )
    }
}
