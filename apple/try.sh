#!/bin/sh
# TEMPORARY, not to be merged: starts the app on a CI Mac and takes pictures of the screen.
cd "$(dirname "$0")"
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
echo "--- plugin"
pluginkit -m -v -i vu.linh.weather.widget
ls /System/Library/CoreServices | grep -i widget
ls "$data"
echo "--- log"
log show --last 2m --style compact --predicate 'process == "Weather" OR process == "WeatherWidget" OR (process == "chronod" AND eventMessage CONTAINS "linh")' | tail -60
ls ~/Library/Logs/DiagnosticReports
