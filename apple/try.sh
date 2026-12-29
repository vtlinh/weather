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
open "/System/Library/CoreServices/WidgetKit Simulator.app"
sleep 8
sim='tell application "System Events" to tell process "WidgetKit Simulator"'
osascript -e "$sim to get entire contents of window 1" | sed 's/, /\n/g' | cut -c1-200 | grep -v "Batteries\|Calculator" | head -60
osascript -e "$sim
  set n to 0
  repeat with e in (entire contents of window 1)
    try
      if (class of e) is row then
        set t to entire contents of e
        repeat with x in t
          try
            if (value of x) is \"Weather\" then
              select e
              set n to n + 1
              log (get properties of e)
            end if
          end try
        end repeat
      end if
    end try
  end repeat
  n
end tell"
sleep 6
screencapture -x "$shots/screen-4.png"
osascript -e "$sim to click button \"Open\" of window 1"
sleep 8
screencapture -x "$shots/screen-5.png"
osascript -e "$sim to get entire contents of window 1" | sed 's/, /\n/g' | cut -c1-200 | head -60
echo "--- log"
log show --last 2m --style compact --predicate 'process == "WeatherWidget" OR (process == "chronod" AND eventMessage CONTAINS "vu.linh")' | cut -c1-260 | tail -60
ls ~/Library/Logs/DiagnosticReports
