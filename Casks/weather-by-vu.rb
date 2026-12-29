cask "weather-by-vu" do
  version :latest
  sha256 :no_check

  url "https://github.com/vtlinh/weather/releases/download/mac-latest/Weather.zip"
  name "Weather by Vu"
  desc "Weather in the menu bar and on the desktop"
  homepage "https://weather.linh.vu/"

  auto_updates true
  depends_on arch: :arm64
  depends_on macos: :sonoma

  # Apple's own app is called Weather too.
  app "Weather.app", target: "Weather by Vu.app"

  # The app isn't signed with a paid Apple account, so macOS would block its first start.
  postflight_steps do
    run "/usr/bin/xattr", args: ["-d", "-r", "com.apple.quarantine", "{{appdir}}/Weather by Vu.app"]
  end

  uninstall quit: "vu.linh.weather"

  # The settings in ~/.config/weather-by-vu stay.
  zap trash: [
    "~/Library/Application Support/vu.linh.weather",
    "~/Library/Containers/vu.linh.weather.widget",
    "~/Library/Preferences/vu.linh.weather.plist",
  ]
end
