# Repo notes for agents

Read [`GOALS.md`](GOALS.md) first: what the app is for and who it serves.

## Choices to keep

- Native Kotlin and Android's own views. A widget is drawn by the launcher from `RemoteViews`, so
  only the view classes and attributes those support work in it.
- The Mac app has the Android app's logic, look, texts and settings, because the owner doesn't want to maintain them twice.
  So `shared/src` and `app/src/main/res` belong to both, and a change there changes both. The Mac app compiles
  that code with stand-ins for the parts of Java and Android it uses: see [`shared/README.md`](shared/README.md) before you
  change it, and [`apple/README.md`](apple/README.md) before you work on the Mac app. A new setting goes into `Setting.kt`
  and `activity_main.xml`, from which the Mac's settings window is made.
- The Mac app is signed without an Apple account, which costs money. So its widget reaches the app's folder through an
  exception in `Widget.entitlements`, and not through a container that both share.
- The brand (name, purpose, colors) is in `app/src/main/res/values/brand.xml`, its dark colors in
  `values-night/brand.xml`, and the logo in `drawable/logo*.xml`, which `site/icon.svg` repeats. On the Mac, where Apple's own app is also called Weather and looks alike, the app is "Weather by Vu"
  with the icon `apple/icon.svg`. Everything in the app that
  shows the brand reads it from there; `site/index.html` repeats the name and purpose, and `site/icons/` the weather icons. The application id `vu.linh.weather` never changes: Android would treat a
  new one as a different app.
- `signing.p12` signs every build and is never replaced, because Android refuses an update signed
  with another key.
- This repository is public: no secrets, and no location or city of the owner's in code, tests,
  screenshots or pull requests.
- `versionCode` is the CI run number. Each app gets a new version only when something in it changed since its last one, which
  CI marks with a tag: `1.<run>` for Android, `mac-1.<run>` for the Mac. The `changes` job in `ci.yml` knows which files belong
  to which app. A push to `main` publishes the APK twice: on the `android-latest` release, and with `site/` at
  weather.linh.vu (GitHub Pages). The Mac app is on the `mac-latest` release.
- Both apps update themselves from their release (`Updater.kt`, `Updates.swift`): they compare the release's `version.json`
  with their own `versionCode`. Keep the names of the files there, and that of `Weather.app` in the Mac's, because installed apps look for them.
- `Casks/weather-by-vu.rb` installs the Mac app with Homebrew, which reads it from this repository. It always takes the
  newest release, so a new version needs no change there.
- Each app has its own release notes, about what changed in that app only. A pull request that publishes a version adds what
  it brings: a new file `<topic>.txt`, one line for each change, in `release-notes/` when it is the same for both apps, else in
  `release-notes/android/` or `release-notes/mac/`. Write for someone who knows nothing about technology: say what they can
  do or see now, in one short sentence without a period. For anything technical and for bug fixes write only "Minor bug fixes",
  "Improving app stability" or the like. A version without such a file says "Minor bug fixes". Don't rename or move these
  files: a file belongs to the first version that had it (`scripts/list-releases.py`).
- The weather comes from Open-Meteo's free API, without a key. Its license asks for a credit and
  link. The owner wants none in the app or on the website, so `README.md` holds them.
- Its current weather is a model's estimate, so the current sky comes from the nearest airport station
  (aviationweather.gov), when one within 30 km has a recent report.
- In the United States the hours come from the National Weather Service's grid (api.weather.gov), and Open-Meteo
  fills in what it lacks: the days after a week, and how much warmer or colder it feels.
- A day's column shows the most common weather of its waking hours (`Weather.daysFrom`), so that rain at 1 AM never
  makes an afternoon look rainy.
- A place is named "City, ST" (New York, NY) in the United States and "City, Country" elsewhere. Where
  the phone knows no city, it is the one in most of the 10 closest addresses within 5 km, as Photon says: a municipality can be named after a town far
  away. Where there is none, as off a coast, it is the closest town within 50 miles, as the phone (`closestTown`) or else Photon says, and only without one the region
  or "At sea" (`BigDataCloud.parsePlaceName`), as long as there is a forecast for it. The name of a sea zone is never shown. When the
  phone can't name where it is, BigDataCloud's free client API does. Its terms allow asking only from
  the phone itself, about where it is now, so never call it from tests, CI or a cloud session.
- Only GPS says where the phone is, and only when it is sure within 1 km (`PhoneLocation.kt`): the owner wants no guess from Wi-Fi
  networks, which put the phone in other towns, and on a ship in other countries. What GPS says to other apps counts too
  (`GpsListener.kt`). Without GPS the last known place stays, however old, and GPS is asked again after 5 minutes, then after twice as long
  each time, until the next refresh comes sooner (`RefreshJob.searchAgainIfLost`).
- A phone's or Photon's "city" can be only the municipality. So when the town called like it is more than 20 km away, the place has
  the name of Photon's "district", if OpenStreetMap has a town or village of that name there (`placeNameAt`). In a large city the
  district is only a part, such as a borough, and the city's name stays. Photon often doesn't answer, and then the last name stays nearby.
- At an airport with scheduled flights the place has the airport's name instead of the city's (`Airports.kt`): "John F. Kennedy Airport, NY".
  `res/raw/airports.txt` holds all of them with their areas, which `scripts/airports.py` writes from OurAirports. Not from OpenStreetMap as
  Photon gives it: it lacks some large airports, and doesn't tell private fields apart.
- Finding the phone can take minutes. So the weather of the last known place always comes first, and nothing waits for
  the search (`WeatherUpdater.followPhone`). Both run once at a time and give up after 5 minutes together (`OneAtATime.kt`).
  Weather is never fetched twice at the same time: a refresh for other places waits for the one that is running.
- Opening the app refreshes, or looks for the phone, only when the chosen interval has passed since the last time. The button and a new place refresh at once.
- The weather of every favorite is fetched with that of the main place (where the phone is, or the picked city), so that a tap on
  the place switches at once, also offline. Open-Meteo gets one request for all of them; the other services take one place at a
  time. The choice holds for all widgets, the app's preview and a tapped day (`WeatherStore.shown`), but notifications stay with
  the main place (`WeatherStore.place`).
- With following the phone off, nothing may ask Android for a location, in the background either, and a search under way stops
  (`WeatherUpdater.stopLookingForPhone`). Turning it off makes the first favorite the main place.
- The widget's layout sizes itself with weights and auto-sized text. Never choose a layout by the size
  the launcher reports: on the owner's phone that hid the city and the days. The person chooses how many days
  and hours a line shows.
- New weather comes from a repeating job that needs a network (`RefreshJob.kt`), so Android holds it back offline and
  runs it as soon as there is a network when it is overdue. After each failure Android waits twice as long, up to 5 hours, so the
  repeating job never asks to be run again: another job does that, which the hourly alarm starts afresh when weather is overdue.
  Without new weather the widget shows the last one it got, and an alarm (`WeatherWidget.kt`) moves it on at every full hour.
- Rain is announced (`RainAlert.kt`) from the saved forecast, by an alarm 90 minutes before its hour that also wakes
  the phone. It has to be likely (50%) and start while the person is awake, and rain that a new forecast moves a little isn't
  announced again.
- Official warnings come from api.weather.gov in the United States. Elsewhere each weather service has a feed of its own,
  which alert-hub.org lists (`CapFeeds.kt`). A message counts only when its area is a shape on the map around the place.
  One that names its regions only by code, as much of Europe does, is left out, because the app doesn't know where those are.
- A warning is announced once (`WarningAlert.kt`), told apart by its name, severity and state or country, because services
  send it again whenever they reword it. At night only an extreme one is, the others in the morning. Minor ones are never shown.
- The widget's theme and color are set in code (`WidgetLook.kt`), each with a dark and a light value, so that
  the launcher switches by itself when the widget follows the phone's theme. Android can't blur the wallpaper behind a
  widget and doesn't let an app read it, so frosted glass is only a sheen, grain and an edge (`widget_frosting.xml`).
- Everything behind the weather belongs in `background_layers` of `widget.xml`, because the transparency fades that as a whole
  and at 100% nothing of it may be left. On a wallpaper, texts and pictures need a shadow (`Shadow.kt`), so set them through
  `WidgetLook`. A text's shadow doesn't switch with the phone's theme until the widget is drawn again.
- The launcher keeps a long press on a widget for itself: no widget can catch one, or stop being moved by it. So holding
  one down leads to the settings through the launcher's own menu (`widgetFeatures` in `weather_widget.xml`), always, and the
  person's choice only turns off the tap (`WeatherStore.holdsForSettings`).
- The clock is a `TextClock`, which the launcher keeps on time. The Mac app has none, because Apple's widgets can't
  change every minute, and leaves out its settings (`SettingsForm.kt`). A font can't be set from code, so each style has a layout.
- An app can't move anything in a widget, but the launcher runs a progress bar without end. So each moving part of the
  weather in the background (`Sky.kt`, `SkyLayer` in `styles.xml`) is one, whose drawable moves by exactly one tile of its
  picture, or twinkles or flashes in steps. An animation in a layout (`layoutAnimation`) works too, but is over for good
  once the launcher takes the widget off its page, as while the person drags it. Android draws no frames for it while
  another app, another page of the home screen or no screen at all is showing. It tells a widget nothing about pages.
- The weather icons are drawn by the scripts in `art/`, never by hand or taken from elsewhere: see
  [`art/README.md`](art/README.md). Each is a stack of parts, because the launcher moves a whole view only. A part that moves is a
  `ViewFlipper` with one child, which moves any picture and starts again after the widget was off its page. Android
  waits an animation's `startOffset` again before every repeat, so don't repeat one: let the flipper do it.
- A widget can't scroll sideways: Android offers no view for it. So its arrows send the widget a broadcast,
  which redraws it with other days or hours. Any other redraw starts again from today.
- Addresses are suggested while the person types a favorite's, and the settings' search box finds one on Enter
  when Open-Meteo knows no such city: both by the phone's own geocoder and by Photon (photon.komoot.io),
  which needs no key. Photon's server is only for occasional searches, and OpenStreetMap's license asks for the credit
  in `README.md`. Google's suggestions would need a key, which this public repository can't hold.
- The example place everywhere is New York, NY.
- `drawable-nodpi/widget_preview.png`, the picture in the widget list, the README and the site, is
  the `widget` test's screenshot. Copy it again from `app/build/screenshots/` when the look changes.

## Checks

Run before calling a task done; the `build` job runs the same, except for the last line, which the `mac` job stands for:

```sh
scripts/ktlint.sh        # format; -F fixes
./gradlew lintRelease testDebugUnitTest assembleRelease
./gradlew -p apple compileTestKotlinMacosArm64 compileKotlinIosArm64
```

- Only a Mac can run the Mac app. The pull request's `mac` job tests and builds it, and its `mac-pictures` artifact holds what the
  app draws.

- Gradle needs the Android SDK and `dl.google.com`. Where a cloud session can't reach that host,
  the pull request's `build` job is the check.
- Tests run on the JVM with Robolectric, which draws real pixels. A test of anything the person sees
  also saves a screenshot with `saveScreenshot`, in light and dark when they differ.
