# Mac app

A menu bar app and a desktop widget, for Macs with an Apple chip and macOS 14 or later.

- `../shared/src` is the code it has in common with the Android app: see [its README](../shared/README.md).
- `src/appleMain/kotlin/java`, `org` and `android` are stand-ins for the parts of Java and Android which that code uses, built
  on Apple's own. They have the same names, so that the shared code runs unchanged. `ViewNode.kt` lays out and draws
  the Android app's `widget.xml`, as Android would. What moves becomes a layer of its own (`Layers.kt`), with the movement that
  the Android app's files give it (`Movement.kt`).
- `src/appleMain/kotlin/app` is what the shared code leaves to each device, and `WeatherApp`, all that the Swift code calls.

- `app` is the Swift part: the menu bar, the settings window, the location and the widget. It shows the pictures that the
  shared code draws, with something to click on wherever that says so. The menu bar's widget (`WidgetSurface.swift`) shows
  the layers instead, and Core Animation moves them.

The desktop's widget is one of Apple's, which the owner chose although nothing can move in it. Apple also puts one color
behind it, so there it ignores the transparency the person chose. It is see-through only when all of the Mac's widgets are: with
"Clear" as their style in System Settings, where Apple takes its background away.

The settings are in `~/Library/Application Support/vu.linh.weather`, which the app and its widget share, and also in
`~/.config/weather-by-vu/settings.json` (`SettingsFile`), for the person's backup of their dotfiles. The app alone reads and writes
that file, because the widget may not follow a link there, as those who keep dotfiles often have.

The menu bar's widget gets wider the more days or hours are on a line (`designWidth`). Apple's widgets have fixed sizes.

The person can hide the menu bar item only while the desktop has the widget, so that the app never runs without anything to
see. After a widget is removed, `WidgetCenter` goes on naming it until the next login, so the app counts the widgets that are
to be seen on the desktop (`Model.lookForWidget`). macOS doesn't say whose they are, so another app's removed widget can bring the item back too.

The Mac app leaves out notifications, the hours of a tapped day, the clock, and opening the settings by holding the widget. A Mac has no GPS, so it believes
what macOS says about where it is.

Everything but the Swift part compiles on Linux too, but only a Mac can run it:

```sh
./gradlew -p apple compileKotlinMacosArm64   # anywhere
./gradlew -p apple macosArm64Test            # on a Mac: draws pictures to apple/build/pictures
apple/build.sh                               # on a Mac with Xcode and XcodeGen: apple/build/Weather.app
```

The code also compiles for the iPhone, which has no app yet.
