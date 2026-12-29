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
app=$HOME/Applications/Weather.app
settings() { sys 'set position of window 1 to {200, 40}'; sys 'set size of window 1 to {480, 1000}'; sleep 1; mouse scroll 430 650 -400; sleep 2; }
open "$app"; sleep 12
open "vu.linh.weather:settings"; sleep 4; settings; shot before
mouse click 629 544; sleep 3; shot off
defaults read vu.linh.weather
sys 'click button 1 of window 1'; sleep 2; shot closed; pgrep -x Weather
open "$app"; sleep 4; shot reopened
sys 'click button 1 of window 1'; sleep 1
open "vu.linh.weather:settings"; sleep 3; shot from-widget
pkill -x Weather; sleep 2; open "$app"; sleep 10; shot restarted
settings; mouse click 629 544; sleep 3; shot on-again
ls ~/Library/Logs/DiagnosticReports
