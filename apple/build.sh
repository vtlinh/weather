#!/bin/sh
# Builds the Mac app into apple/build/Weather.app. Needs a Mac with Xcode and XcodeGen. Usage: apple/build.sh [version code]
set -eu
cd "$(dirname "$0")"
code="${1:-1}"

mkdir -p build
python3 ../scripts/list-releases.py mac "1.$code" > build/releases.json

../gradlew -p . linkReleaseFrameworkMacosArm64

icons=build/AppIcon.iconset
mkdir -p "$icons"
sips -s format png icon.svg --out build/icon.png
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
