#!/bin/bash
# Local and CI checks never choose a signing account or open a personal simulator.
set -euo pipefail
cd "$(dirname "$0")"
if [[ -n "${DERIVED_DATA:-}" ]]; then
  out="$DERIVED_DATA"
else
  out=$(mktemp -d "${TMPDIR:-/tmp}/bridge-ios.XXXXXXXX")
fi
mkdir -p "$out"
plutil -lint Info.plist BridgeAlarm/PrivacyInfo.xcprivacy BridgeAlarm.xcodeproj/project.pbxproj
xcrun swiftc -swift-version 6 -parse-as-library BridgeAlarm/Models.swift Tests/RulesTests.swift -o "$out/rules"
"$out/rules"
xcrun swiftc -swift-version 6 -parse-as-library BridgeAlarm/{Models,GroupData,GroupClient,GroupPlanner}.swift Tests/GroupTests.swift -o "$out/sharing"
"$out/sharing"
if [[ "${1:-}" == --rules ]];then exit 0;fi
project=(-project BridgeAlarm.xcodeproj -scheme BridgeAlarm -derivedDataPath "$out" -quiet)
xcodebuild "${project[@]}" -destination 'generic/platform=iOS Simulator' -configuration Debug ONLY_ACTIVE_ARCH=YES ARCHS="$(uname -m)" build-for-testing
xcodebuild "${project[@]}" -destination 'generic/platform=iOS' -configuration Release CODE_SIGNING_ALLOWED=NO build
echo "Checked the simulator app, test target and unsigned iPhone build."
