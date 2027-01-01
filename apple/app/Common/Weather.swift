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
typealias Start = Shared.Start
typealias WeatherApp = Shared.WeatherApp

/// All the logic and drawing, in Kotlin. The app and its widget each have one, and share its folder.
let weather = WeatherApp(
    // Asked like this because the widget's own home folder is another one.
    data: String(cString: getpwuid(getuid()).pointee.pw_dir) + "/Library/Application Support/vu.linh.weather",
    resources: Bundle.main.resourcePath! + "/res"
)

/// What the Finder shows the app as.
let appName = Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as! String

/// What a click in the desktop's widget posts, to tell the app.
let clickedInWidget = "vu.linh.weather.changed"

extension Start {
    /// With today and the next hour.
    static let now = Start(day: 0, hour: 0)
}
