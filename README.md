# Weather

An Android home screen widget that shows the weather now and for the next days.

![The widget](app/src/main/res/drawable-nodpi/widget_preview.png)

Download the app at **[weather.linh.vu](https://weather.linh.vu)**, or as an
[APK from the latest release](https://github.com/vtlinh/weather/releases/download/android-latest/weather.apk),
on a phone with Android 12 or later. A newer download installs over the old one.

Open the app and choose your location, a city or an address, then add the widget to the home screen.
You can also save favorite places there, and switch between them with a tap on the place's name in the widget.
[Open-Meteo](https://open-meteo.com) provides the forecast, in the United States with the hours of the
[National Weather Service](https://www.weather.gov), the
[Aviation Weather Center](https://aviationweather.gov) the current sky, and
[BigDataCloud](https://www.bigdatacloud.com) names your location when the phone can't.
Warnings of severe weather come from the national weather services, in Europe through
[MeteoAlarm](https://meteoalarm.org), and [Alert-Hub](https://alert-hub.org) lists where they are.
[Photon](https://photon.komoot.io) finds addresses in
[OpenStreetMap](https://openstreetmap.org/copyright).

## Build

You need JDK 21 and the Android SDK (`ANDROID_HOME`, or `sdk.dir` in `local.properties`).

```sh
scripts/ktlint.sh        # check the format; -F fixes it
./gradlew lintRelease testDebugUnitTest assembleRelease
```

The APK is `app/build/outputs/apk/release/app-release.apk`, and the tests save screenshots of the
app in `app/build/screenshots/`. To put the app on a connected phone, run
`adb install -r app/build/outputs/apk/release/app-release.apk`.

<!-- factory: Contributing with Claude (process updates merge here; keep both markers) -->
## Contributing with Claude

Agents in a Claude project on claude.ai can take a change to this repository from idea to merged pull request: you ask for it in the project chat, and a worker opens the pull request, reviews it, and asks you to merge it once the checks and reviews pass.

[Contributing with Claude](docs/contributing-with-claude.md) shows how to set up a project and work in it.
<!-- /factory: Contributing with Claude -->
