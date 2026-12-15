#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
SIM=${1:?Pass the UUID of a disposable BridgeAlarmBeta simulator}
action=${2:-create}
if [[ ! "$SIM" =~ ^[a-fA-F0-9-]{36}$ ]] ||
  ! xcrun simctl list devices | grep -F "($SIM) (Booted)" | grep 'BridgeAlarmBeta' >/dev/null; then
  echo "Use a disposable booted BridgeAlarmBeta simulator"
  exit 1
fi
[[ "$action" = create || "$action" = move || "$action" = cancel ]] || exit 1
dir=$(mktemp -d)
app="$dir/BridgeFixture.app"
mkdir -p "$app"
id=app.bridgealarm.local-calendar-fixture
cat > "$app/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>$id</string>
<key>CFBundleName</key><string>BridgeFixture</string>
<key>CFBundleExecutable</key><string>BridgeFixture</string>
<key>CFBundleDisplayName</key><string>Bridge Fixture</string>
<key>CFBundleVersion</key><string>1</string>
<key>CFBundleShortVersionString</key><string>1.0</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>MinimumOSVersion</key><string>26.0</string>
<key>UILaunchScreen</key><dict/>
<key>NSCalendarsFullAccessUsageDescription</key><string>Create offline test events on an isolated simulator.</string>
</dict></plist>
PLIST
xcrun --sdk iphonesimulator swiftc -parse-as-library -target "$(uname -m)-apple-ios26.0-simulator" -sdk "$(xcrun --sdk iphonesimulator --show-sdk-path)" CalendarFixture.swift -o "$app/BridgeFixture"
codesign -s - "$app"
xcrun simctl install "$SIM" "$app"
xcrun simctl privacy "$SIM" grant calendar "$id"
container="$(xcrun simctl get_app_container "$SIM" "$id" data)"
marker="$(uuidgen)"
SIMCTL_CHILD_FIXTURE_MARKER="$marker" SIMCTL_CHILD_FIXTURE_ACTION="$action" xcrun simctl launch --terminate-running-process "$SIM" "$id"
for _ in {1..40}; do
  if [[ -f "$container/Documents/$marker.txt" ]]; then
    cat "$container/Documents/$marker.txt"
    echo
    exit 0
  fi
  sleep 0.25
done
exit 1
