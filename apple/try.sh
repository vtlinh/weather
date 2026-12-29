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
osascript -e 'tell application "System Events" to keystroke "Weather"'
sleep 5; shot searched
# Apple's app has the same name, and either comes first.
mouse click 205 424; sleep 4; mouse drag 495 379 540 130; sleep 3
mouse click 205 384; sleep 4; mouse drag 495 379 880 130; sleep 3; shot dragged
mouse click 834 737; sleep 5; shot placed
settings() { open "vu.linh.weather:settings"; sleep 4; sys 'set position of window 1 to {20, 40}'; sys 'set size of window 1 to {480, 1000}'; sleep 1; mouse scroll 250 650 -400; sleep 2; }
settings; shot with-widget
mouse click 449 544; sleep 2; shot off
defaults read vu.linh.weather
sys 'click button 1 of window 1'; sleep 1; shot closed
pkill -x Weather; sleep 1; open ~/Applications/Weather.app; sleep 6; shot restarted-hidden
sys 'click button 1 of window 1'; sleep 1
remove() { mouse right $1 130; sleep 2; osascript -e 'tell application "System Events" to keystroke "Remove"'; sleep 1; shot remove-$1; osascript -e 'tell application "System Events" to key code 36'; sleep 2; }
remove 540; remove 860; shot just-removed; sleep 13; shot widget-removed
settings; shot without-widget
pkill -x Weather; sleep 1; open ~/Applications/Weather.app; sleep 6; shot restarted-shown
ls ~/Library/Logs/DiagnosticReports
