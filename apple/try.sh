#!/bin/sh
# TEMPORARY, not to be merged: starts the app on a CI Mac and takes pictures of the screen.
cd "$(dirname "$0")"
[ -d build/Weather.app ] || exit 0
# Never longer than half a minute each.
osascript() { perl -e 'alarm 30; exec @ARGV' /usr/bin/osascript "$@"; }
shots=build/pictures
mkdir -p "$shots"
n=0
shot() { n=$((n + 1)); screencapture -x "$shots/$(printf 'screen-%02d-%s' $n "$1").png"; }
data="$HOME/Library/Application Support/vu.linh.weather/weather"
mkdir -p "$data"
put() { printf '%s' "$2" > "$data/$1"; }
newyork='{"name":"New York, NY","latitude":40.71427,"longitude":-74.00597,"country_code":"US"}'
put city "$newyork"
put hours_shown 12
put shows_settings_button true
put shows_refresh_button true
put sky_background MOVING
put moves_icons true
put icon_pack WATERCOLOR
sys() { osascript -e "tell application \"System Events\" to tell process \"Weather\" to $1"; }
toggle() { sys 'click menu bar item 1 of menu bar 2' || sys 'click menu bar item 1 of menu bar 1'; sleep 3; }
swiftc -O mouse.swift -o build/mouse
mouse() { build/mouse "$@"; }
echo "reduce: $(defaults read com.apple.universalaccess reduceMotion) $(defaults read com.apple.universalaccess reduceTransparency)"
defaults write com.apple.universalaccess reduceMotion -bool false
defaults write com.apple.universalaccess reduceTransparency -bool false
sudo defaults write com.apple.universalaccess reduceMotion -bool false
ls "/System/Library/Desktop Pictures" | head -20
/tmp/v/bin/python -c "
from PIL import Image
i=Image.new('RGB',(1024,768))
i.putdata([(x//4, 120 if (x//64+y//64)%2 else 200, 255-y//4) for y in range(768) for x in range(1024)])
i.save('/tmp/wall.png')"
osascript -e 'tell application "System Events" to set picture of every desktop to "/tmp/wall.png"'
mkdir -p ~/Applications
ditto build/Weather.app ~/Applications/Weather.app
open ~/Applications/Weather.app
sleep 20
toggle
shot moving; sleep 0.3; shot moving; sleep 1; shot moving
toggle
put city '{"name":"Bergen, Norway","latitude":60.39,"longitude":5.32,"country_code":"NO"}'
rm -f "$data"/forecast*
put background_transparency 50
pkill -x Weather; sleep 1; open ~/Applications/Weather.app; sleep 15
toggle; shot half; sleep 0.2; shot half
top -l 2 -n 8 -o cpu -stats command,cpu | tail -9
toggle
put background_transparency 100
toggle; shot clear
toggle
put background_transparency 0
put sky_background STILL
toggle; shot still
# A click on the empty part opens the settings.
echo "--- crashes"; ls ~/Library/Logs/DiagnosticReports
open "vu.linh.weather:settings"; sleep 4; shot settings

echo "--- desktop"
put background_transparency 50
osascript -e 'tell application "System Events" to tell process "Weather" to click button 1 of window 1'
sleep 1
mouse right 300 400; sleep 2; shot menu
osascript -e 'tell application "System Events" to keystroke "Edit W"' -e 'delay 1' -e 'tell application "System Events" to key code 36'
sleep 8; shot gallery
osascript -e 'tell application "System Events" to name of every process whose background only is false'
osascript -e 'tell application "System Events" to name of every process whose name contains "otif" or name contains "idget"'
osascript -e 'tell application "System Events" to keystroke "Weather"'
sleep 5; shot searched
osascript -e 'tell application "System Events" to tell (first process whose name contains "otification")
  set out to {}
  repeat with w in windows
    repeat with e in (entire contents of w)
      try
        set end of out to ((class of e) as text) & " | " & (name of e) & " | " & (description of e) & " | " & (item 1 of (position of e as list)) & "," & (item 2 of (position of e as list))
      end try
    end repeat
  end repeat
  out
end tell' | sed 's/, /\n/g' | head -80
osascript -e 'tell application "System Events" to key code 53'

echo "--- update"
pkill -x Weather; sleep 1
put city "$newyork"
rm -f "$data"/forecast*
old=$HOME/Applications/Old/Weather.app
mkdir -p "$(dirname "$old")"
ditto build/Weather.app "$old"
plutil -replace CFBundleVersion -string 1 "$old/Contents/Info.plist"
plutil -replace CFBundleShortVersionString -string 1.1 "$old/Contents/Info.plist"
codesign --force --sign - "$old"
codesign --verify --deep --strict "$old" && echo signed
xattr -l "$old"
rm -rf ~/Applications/Weather.app
open "$old"; sleep 8
open -a "$old" "vu.linh.weather:settings"; sleep 5
sys 'set position of window 1 to {200, 40}'
sys 'set size of window 1 to {480, 1000}'
sleep 1
mouse scroll 430 650 -400
sleep 2; shot update
osascript -e 'tell application "System Events" to tell process "Weather"
  set out to {}
  repeat with e in (entire contents of window 1)
    try
      if class of e is button then
        set end of out to (name of e) as text
        if (name of e) contains "1.2" then
          click e
          return "clicked " & (name of e)
        end if
      end if
    end try
  end repeat
  out
end tell'
sleep 3; shot installing; sleep 20; shot updated
plutil -p "$old/Contents/Info.plist" | grep Version
ps ax -o pid,lstart,command | grep "[W]eather.app"
log show --last 1m --style compact --predicate 'eventMessage CONTAINS "vu.linh.weather" AND (process == "tccd" OR process == "syspolicyd")' | cut -c1-250 | tail -15
echo "--- crashes"; ls ~/Library/Logs/DiagnosticReports
