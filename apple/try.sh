#!/bin/sh
# TEMPORARY, not to be merged: starts the app on a CI Mac and takes pictures of the screen.
cd "$(dirname "$0")"
[ -d build/Weather.app ] || exit 0
# Never longer than half a minute each.
osascript() { perl -e 'alarm 30; exec @ARGV' /usr/bin/osascript "$@"; }
shots=build/pictures
mkdir -p "$shots"
data="$HOME/Library/Application Support/vu.linh.weather/weather"
mkdir -p "$data"
printf '{"name":"New York, NY","latitude":40.71427,"longitude":-74.00597,"country_code":"US"}' > "$data/city"
printf 12 > "$data/hours_shown"
printf true > "$data/shows_settings_button"
printf true > "$data/shows_refresh_button"
mkdir -p ~/Applications
ditto build/Weather.app ~/Applications/Weather.app
codesign -dv --entitlements - ~/Applications/Weather.app/Contents/PlugIns/WeatherWidget.appex
open ~/Applications/Weather.app
sleep 20
screencapture -x "$shots/screen-1.png"
osascript -e 'tell application "System Events" to tell process "Weather" to click menu bar item 1 of menu bar 2' ||
  osascript -e 'tell application "System Events" to tell process "Weather" to click menu bar item 1 of menu bar 1'
sleep 4
screencapture -x "$shots/screen-2.png"
open "vu.linh.weather:settings"
sleep 4
screencapture -x "$shots/screen-3.png"
osascript -e 'tell application "System Events" to tell process "Weather" to click button 1 of window 1'
echo "--- plugin"
pluginkit -m -v -i vu.linh.weather.widget
ls /System/Library/CoreServices | grep -i widget
ls "$data"
ls -d /System/Library/CoreServices/*idget* /Applications/Xcode.app/Contents/Applications/* /Applications/Xcode.app/Contents/Developer/Applications/*
open /System/Library/CoreServices/NotificationCenter.app
sleep 3
osascript -e 'tell application "System Events" to tell process "ControlCenter" to get description of menu bar items of menu bar 1'
osascript -e 'tell application "System Events" to tell process "ControlCenter" to click (first menu bar item of menu bar 1 whose description is "Clock")'
sleep 3
screencapture -x "$shots/screen-4.png"
osascript -e 'tell application "System Events" to get name of every process' | tr ',' '\n' | grep -i "notif\|widget\|weather"
for name in "Notification Center" NotificationCenter; do
  osascript -e "tell application \"System Events\" to tell process \"$name\" to get entire contents of window 1" | tr ',' '\n' | tail -30
  osascript -e "tell application \"System Events\" to tell process \"$name\"
    repeat with e in (entire contents of window 1)
      try
        if (name of e) contains \"Edit Widgets\" or (description of e) contains \"Edit Widgets\" then click e
      end try
    end repeat
  end tell"
done
sleep 5
screencapture -x "$shots/screen-5.png"
osascript -e 'tell application "System Events" to keystroke "Weather"'
sleep 5
screencapture -x "$shots/screen-6.png"
open "/System/Library/CoreServices/WidgetKit Simulator.app"
sleep 6
screencapture -x "$shots/screen-7.png"
echo "--- log"
log show --last 2m --style compact --predicate 'eventMessage CONTAINS "vu.linh" OR subsystem CONTAINS "vu.linh"' | grep -v "com.apple.weather" | cut -c1-300 | tail -90
ls ~/Library/Logs/DiagnosticReports
