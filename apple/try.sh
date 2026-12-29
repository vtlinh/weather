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
rows='rows of outline 1 of scroll area 1 of group 1 of splitter group 1 of group 1 of window 1'
osascript -e "$sim
  set seen to {}
  set found to {}
  set i to 0
  repeat with r in $rows
    set i to i + 1
    set t to static text 1 of UI element 1 of r
    set v to \"\"
    try
      set v to (value of t) as text
    end try
    if v is \"\" or v is \"missing value\" then set v to (name of t) as text
    set end of seen to v
    if v is \"Weather\" then set end of found to i
  end repeat
  {seen, found}
end tell"
for row in 26 27; do
  osascript -e "$sim to set selected of row $row of outline 1 of scroll area 1 of group 1 of splitter group 1 of group 1 of window \"Choose a Widget\" to true" || continue
  sleep 5
  osascript -e 'tell application "System Events" to key code 36'
  sleep 5
done
osascript -e 'tell application "System Events" to click at {522, 130}'
sleep 6
screencapture -x "$shots/screen-4.png"
osascript -e 'tell application "System Events" to click at {585, 130}'
sleep 6
screencapture -x "$shots/screen-5.png"
osascript -e "$sim
  set out to {}
  repeat with e in (entire contents of window 1)
    try
      set end of out to ((class of e) as text) & \" | \" & (description of e) & \" | \" & (item 1 of (get position of e)) & \" \" & (item 2 of (get position of e))
    end try
  end repeat
  out
end tell" | sed 's/, /\n/g'
osascript -e "$sim
  repeat with e in (entire contents of window 1)
    try
      if (description of e) contains \"ater days\" or (description of e) contains \"ext days\" then
        click e
        return description of e
      end if
    end try
  end repeat
end tell"
sleep 6
screencapture -x "$shots/screen-6.png"
echo "--- log"
log show --last 3m --style compact --predicate 'process == "WeatherWidget" AND NOT subsystem CONTAINS "com.apple.weather"' | grep -v "content layers\|(522)" | cut -c1-260 | grep -v "xpc:\|appintents:" | tail -40
echo "--- chronod"
log show --last 3m --style compact --predicate 'process == "chronod" AND eventMessage CONTAINS "vu.linh"' | cut -c1-300 | tail -40
ls ~/Library/Logs/DiagnosticReports
