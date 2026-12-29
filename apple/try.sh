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
cat > windows.swift <<'S'
import CoreGraphics
import Foundation
for w in CGWindowListCopyWindowInfo([.optionAll], kCGNullWindowID) as! [[String: Any]] {
    let owner = w["kCGWindowOwnerName"] as? String ?? ""
    if owner.contains("otification") || owner.contains("idget") || owner == "chronod" {
        print(owner, w["kCGWindowLayer"] ?? "", w["kCGWindowName"] ?? "-", w["kCGWindowIsOnscreen"] ?? 0, w["kCGWindowBounds"] ?? "")
    }
}
S
swiftc windows.swift -o build/windows
where() { build/windows | tr -s ' \n' ' ' | grep -o '1 { Height = 180; Width = 360; X = [4-9][0-9][0-9]; Y = [0-9]*' | head -1; }
is() { echo "== $1 $(date +%T): shows $(defaults read vu.linh.weather showsInMenuBar), item $(defaults read vu.linh.weather 'NSStatusItem VisibleCC Item-0'), widget at $(where)"; shot "$1"; }
key() { osascript -e "tell application \"System Events\" to $1"; }
sleep 12; mouse click 449 513; sleep 2; is switched-off
sys 'click button 1 of window 1'; sleep 25; is still-off
at=$(where); x=$(echo "$at" | sed 's/.*X = \([0-9]*\).*/\1/'); y=$(echo "$at" | sed 's/.*Y = //')
mouse drag $((x + 180)) $((y + 15)) $((x + 60)) 450; sleep 25; is moved
open -a TextEdit; sleep 4; key 'keystroke "n" using command down'; sleep 2; key 'keystroke "f" using {control down, command down}'; sleep 25; is full-screen
key 'keystroke "f" using {control down, command down}'; sleep 4; pkill -x TextEdit; sleep 22; is back
pkill -x Weather; sleep 1; open ~/Applications/Weather.app; sleep 6; is restarted; sys 'click button 1 of window 1'; sleep 12
at=$(where); x=$(echo "$at" | sed 's/.*X = \([0-9]*\).*/\1/'); y=$(echo "$at" | sed 's/.*Y = //')
mouse right $((x + 30)) $((y + 165)); sleep 2; key 'keystroke "Remove"'; sleep 1; key 'key code 36'; sleep 3; is just-removed
sleep 22; is removed
settings; is settings-after
ls ~/Library/Logs/DiagnosticReports
