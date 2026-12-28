# Mac app

A menu bar app and a desktop widget, for Macs with an Apple chip and macOS 14 or later.

- `../shared/src` is the code it has in common with the Android app: see [its README](../shared/README.md).
- `src/appleMain/kotlin/java`, `org` and `android` are stand-ins for the parts of Java and Android which that code uses, built
  on Apple's own. They have the same names, so that the shared code runs unchanged. `ViewNode.kt` lays out and draws
  the Android app's `widget.xml`, as Android would.
- `src/appleMain/kotlin/app` is what the shared code leaves to each device, and `WeatherApp`, all that the Swift code calls.

Everything compiles on Linux too, but only a Mac can run it:

```sh
./gradlew -p apple compileKotlinMacosArm64   # anywhere
./gradlew -p apple macosArm64Test            # on a Mac: draws pictures to apple/build/pictures
```

The code also compiles for the iPhone, which has no app yet.
