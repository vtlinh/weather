#!/bin/sh
# TEMPORARY, not to be merged: starts the app on a CI Mac and takes pictures of the screen.
cd "$(dirname "$0")"
[ -d build/Weather.app ] || exit 0
# Never longer than half a minute each.
osascript() { perl -e 'alarm 30; exec @ARGV' /usr/bin/osascript "$@"; }
shots=build/pictures
mkdir -p "$shots"
n=20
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
pkill -x Weather
ditto build/Weather.app ~/Applications/Weather.app
open ~/Applications/Weather.app; sleep 12
echo "--- desktop"
u=gui/$(id -u)
launchctl print-disabled $u | grep -i notif
launchctl enable $u/com.apple.notificationcenterui.agent; launchctl enable $u/com.apple.notificationcenterui
launchctl bootstrap $u /System/Library/LaunchAgents/com.apple.notificationcenterui.plist
launchctl kickstart $u/com.apple.notificationcenterui.agent
sleep 3; pgrep -l NotificationCenter || { open /System/Library/CoreServices/NotificationCenter.app; sleep 3; pgrep -l NotificationCenter; }
put background_transparency 50
sleep 1
mouse right 300 400; sleep 2; shot menu
mouse click 381 494
sleep 8; shot gallery
osascript -e 'tell application "System Events" to name of every process whose background only is false'
osascript -e 'tell application "System Events" to name of every process whose name contains "otif" or name contains "idget"'
osascript -e 'tell application "System Events" to keystroke "Weather"'
sleep 5; shot searched
mouse click 205 424; sleep 4; shot ours
mouse drag 495 379 640 190; sleep 3; shot dragged
mouse click 834 737; sleep 6; shot placed
osascript -e 'tell application "Finder" to activate'; sleep 2; shot front
reload() { rm -f "$data"/forecast*; pkill -x Weather; sleep 1; open ~/Applications/Weather.app; sleep 14; }
put background_transparency 100
reload; shot full
defaults write -g AppleIconAppearanceTheme -string ClearDark
defaults read -g AppleIconAppearanceTheme
killall Dock NotificationCenter chronod; sleep 6
reload; shot clear-style
