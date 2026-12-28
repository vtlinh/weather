#!/bin/sh
# Checks the format of every Kotlin file. Pass -F to fix what it can.
set -eu
cd "$(dirname "$0")/.."

version=1.8.0
sha256=a3fd620207d5c40da6ca789b95e7f823c54e854b7fade7f613e91096a3706d75
ktlint="${XDG_CACHE_HOME:-$HOME/.cache}/weather/ktlint-$version"

if [ ! -f "$ktlint" ]; then
  mkdir -p "$(dirname "$ktlint")"
  curl -fsSL -o "$ktlint.part" "https://github.com/pinterest/ktlint/releases/download/$version/ktlint"
  echo "$sha256  $ktlint.part" | sha256sum -c - >/dev/null
  mv "$ktlint.part" "$ktlint"
fi

java -jar "$ktlint" "$@" "app/src/**/*.kt" "shared/src/**/*.kt" "apple/src/**/*.kt" "*.kts" "app/*.kts" "apple/*.kts"
