#!/bin/sh
# TEMPORARY, not to be merged: installs and starts the app on a CI Mac and takes pictures of the screen.
cd "$(dirname "$0")"
osascript() { perl -e 'alarm 30; exec @ARGV' /usr/bin/osascript "$@"; }
shots=build/pictures
mkdir -p "$shots"
n=20
shot() { n=$((n + 1)); screencapture -x "$shots/$(printf 'screen-%02d-%s' $n "$1").png"; }
# The app's icon, and what the pictures show of more days.
sips -z 256 256 build/icon.png --out "$shots/screen-01-icon.png" >/dev/null
for p in days-5 days-7 days-5-medium hours-12; do cp "$shots/$p.png" "$shots/screen-02-$p.png"; done
brew --version
echo "== brew"
git branch -f main HEAD 2>&1
brew tap vtlinh/weather "$PWD/.." 2>&1 | tail -5
HOMEBREW_NO_AUTO_UPDATE=1 brew install --cask vtlinh/weather/weather-by-vu 2>&1 | tail -20
brew style --cask vtlinh/weather/weather-by-vu 2>&1 | tail -20
app="/Applications/Weather by Vu.app"
ls -d /Applications/Weather*
echo "quarantine: $(xattr -r "$app" | grep -c quarantine), app itself: $(xattr "$app")"
spctl -a -vv "$app" 2>&1
open "$app"; sleep 6; echo "running published: $(pgrep -fl 'Weather by Vu')"
pkill -x Weather; sleep 1
echo "== old name"
mkdir -p /tmp/old; ditto build/Weather.app /tmp/old/Weather.app; ditto build/Weather.app ~/Applications/Weather.app
mdimport ~/Applications/Weather.app; sleep 3; mdls -name kMDItemDisplayName ~/Applications/Weather.app
osascript -e 'tell application "Finder" to get displayed name of (POSIX file "'"$HOME"'/Applications/Weather.app" as alias)'
rm -rf ~/Applications/Weather.app
echo "== new build under the new name"
rm -rf "$app"; ditto build/Weather.app "$app"
osascript -e 'tell application "Finder" to get displayed name of (POSIX file "/Applications/Weather by Vu.app" as alias)'
file="$HOME/.config/weather-by-vu/settings.json"
rm -rf "$HOME/Library/Application Support/vu.linh.weather" "$HOME/.config/weather-by-vu"
mkdir -p "$HOME/dotfiles" "$HOME/.config/weather-by-vu"; ln -s "$HOME/dotfiles/weather.json" "$file"
cat > "$HOME/dotfiles/weather.json" <<'J'
{"city": {"name":"New York, NY","latitude":40.71427,"longitude":-74.00597,"country_code":"US"},
 "favorites": [{"id":1,"label":"Home","place":{"name":"Boston, MA","latitude":42.36,"longitude":-71.06,"country_code":"US"},"address":"Boston, MA"}],
 "hours_shown": 12, "days_shown": 7, "days_per_line": 5, "shows_chance_of_rain": true, "temperature_unit": "FAHRENHEIT",
 "shows_settings_button": true, "shows_refresh_button": true, "sky_background": "MOVING", "icon_pack": "NONSENSE",
 "mac": {"shows_in_menu_bar": true, "opens_at_login": true}}
J
swiftc -O mouse.swift -o build/mouse
mouse() { build/mouse "$@"; }
sys() { osascript -e "tell application \"System Events\" to tell process \"Weather\" to $1"; }
toggle() { sys 'click menu bar item 1 of menu bar 2' || sys 'click menu bar item 1 of menu bar 1'; sleep 3; }
open "$app"; sleep 14
echo "== file after the start"; ls -l "$file"; cat "$file"
toggle; shot five-days; toggle
settings() { open "vu.linh.weather:settings"; sleep 4; sys 'set position of window 1 to {20, 40}'; sleep 1; }
settings; shot settings-five; sys 'get size of window 1'
echo "== edited while running"
sed -i '' 's/"days_per_line": *5/"days_per_line": 7/' "$HOME/dotfiles/weather.json"; sleep 75
sys 'get size of window 1'; shot settings-seven
mouse scroll 250 650 -4000; sleep 2; shot settings-end
sys 'click button 1 of window 1'; toggle; shot seven-days; toggle
settings
echo "== changed in the app"
sys 'get entire contents of window 1' | tr ',' '\n' | grep -i 'checkbox\|switch' | head -5
mouse scroll 250 650 4000; sleep 1; shot settings-top
sys 'click (first checkbox of group 2 of scroll area 1 of group 1 of window 1)'
sleep 2; ls -l "$file"; cat "$file"
sfltool dumpbtm 2>/dev/null | grep -i -A3 "weather" | head -12
ls ~/Library/Logs/DiagnosticReports
