#!/bin/sh
# Builds the Mac app into apple/build/Weather.app. Needs a Mac with Xcode and XcodeGen. Usage: apple/build.sh [version code]
set -eu
cd "$(dirname "$0")"
code="${1:-1}"

mkdir -p build
python3 ../scripts/list-releases.py mac "1.$code" > build/releases.json

../gradlew -p . linkReleaseFrameworkMacosArm64

# The logo, in the shape and with the margin of a Mac's icons.
icons=build/AppIcon.iconset
mkdir -p "$icons"
{
  echo '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">'
  echo '<clipPath id="shape"><rect x="100" y="100" width="824" height="824" rx="185"/></clipPath>'
  echo '<g clip-path="url(#shape)"><g transform="translate(100 100) scale(11.4445) translate(-18 -18)">'
  sed '1d;$d' ../site/icon.svg
  echo '</g></g></svg>'
} > build/icon.svg
sips -s format png build/icon.svg --out build/icon.png
for size in 16 32 128 256 512; do
  sips -z "$size" "$size" build/icon.png --out "$icons/icon_${size}x$size.png"
  sips -z "$((size * 2))" "$((size * 2))" build/icon.png --out "$icons/icon_${size}x$size@2x.png"
done
iconutil -c icns "$icons" -o build/AppIcon.icns

xcodegen generate --spec app/project.yml
xcodebuild -quiet -project app/Weather.xcodeproj -scheme Weather -configuration Release \
  -destination "generic/platform=macOS" -derivedDataPath build/xcode \
  CURRENT_PROJECT_VERSION="$code" MARKETING_VERSION="1.$code" build
rm -rf build/Weather.app
ditto build/xcode/Build/Products/Release/Weather.app build/Weather.app
