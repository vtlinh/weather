# Shared code

What the Android app and the [Mac app](../apple/README.md) both run: the forecast, warnings, places and settings, and what
the widget shows and how it looks. A change here changes both apps.

The Mac app also uses the Android app's own layouts, pictures, colors and texts in `app/src/main/res`.

This is ordinary Android code. It may only use those parts of Java and Android that have a stand-in in
`apple/src/appleMain/kotlin`. When it needs another one, add it there.

What depends on the device stays out: how the phone is found, notifications, alarms and the screens of the app.
