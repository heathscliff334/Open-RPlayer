#!/bin/sh
# Builds a self-contained target/release/OpenRPlayer.app and the installer image
# target/release/OpenRPlayer-<version>-arm64.dmg. Needs `brew install mpv`.
set -eu
cd "$(dirname "$0")/.."
version=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml)
cargo build --release --locked

app="target/release/OpenRPlayer.app"
rm -rf "$app"
mkdir -p "$app/Contents/MacOS" "$app/Contents/Resources/licenses"
cp target/release/open-rplayer "$app/Contents/MacOS/"
cp packaging/macos/Info.plist "$app/Contents/"
cp packaging/macos/AppIcon.icns "$app/Contents/Resources/"
plutil -replace CFBundleShortVersionString -string "$version" "$app/Contents/Info.plist"
plutil -replace CFBundleVersion -string "$version" "$app/Contents/Info.plist"
cp LICENSE packaging/THIRD-PARTY-NOTICES.md "$app/Contents/Resources/licenses/"
python3 scripts/bundle-dylibs.py "$app"
# Ad-hoc signature: enough to run, not enough to pass Gatekeeper without "Open Anyway".
codesign --force --sign - "$app"
codesign --verify --deep --strict "$app"

stage="target/release/dmg"
dmg="target/release/OpenRPlayer-$version-arm64.dmg"
rm -rf "$stage" "$dmg"
mkdir -p "$stage"
ditto "$app" "$stage/OpenRPlayer.app"
ln -s /Applications "$stage/Applications"
# hdiutil sometimes reports "Resource busy" on CI machines; one retry clears it.
hdiutil create -quiet -volname "Open RPlayer" -srcfolder "$stage" -format UDZO "$dmg" ||
    { sleep 10; hdiutil create -quiet -ov -volname "Open RPlayer" -srcfolder "$stage" -format UDZO "$dmg"; }
rm -rf "$stage"
echo "Built $dmg"
