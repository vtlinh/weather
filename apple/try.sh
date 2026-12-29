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
i=10; while [ $i -lt 34 ]; do screencapture -x -R 540,30,484,240 "$shots/frame-$i.png"; i=$((i + 1)); done; date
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

