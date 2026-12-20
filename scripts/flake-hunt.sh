#!/usr/bin/env bash
# TEMPORARY: repeat cases that fail intermittently on CI and keep device logs. Removed before merge.
set -euo pipefail
cd "$(dirname "$0")/.."
export HUNT_TARGET=$1 HUNT_ROUNDS=$2
boots=${3:-1}
# Reuse the boot and helpers of emulator-check.sh, then run this loop instead of its segments.
sed '/^ran=/,$d' scripts/emulator-check.sh > scripts/.hunt-gen.sh
cat >> scripts/.hunt-gen.sh <<'TAIL'
hunt_failures=0
hunt() {
  local suite=$1 method=$2 i=$3 log
  log="$out/hunt-$port-$suite-$method-$i.txt"
  adb shell log -t HUNT "start $suite#$method round $i"
  adb shell am instrument -w -r -e isolated yes -e class "app.bridgealarm.$suite#$method" \
    "$app.test/androidx.test.runner.AndroidJUnitRunner" > "$log" || true
  if python3 scripts/verify-instrumentation.py "$log" "$suite" "$method"; then
    rm -f "$log"
  else
    hunt_failures=$((hunt_failures + 1))
    echo "HUNT FAILURE $suite#$method round $i"
    grep -E 'Exception|Error|at app.bridgealarm' "$log" | head -12 || true
    adb shell dumpsys window windows > "$out/hunt-$port-$suite-$method-$i-windows.txt" || true
    adb shell dumpsys activity activities > "$out/hunt-$port-$suite-$method-$i-activities.txt" || true
  fi
  adb shell log -t HUNT "end $suite#$method round $i"
}
case "$HUNT_TARGET" in
  bubble)
    adb shell pm clear "$app"
    adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
    access allow
    for (( r = 1; r <= HUNT_ROUNDS; r++ )); do hunt BubbleTest dueOnlyWhenInUse "$r"; done
    ;;
  display)
    adb shell cmd connectivity airplane-mode enable
    adb shell pm clear "$app"
    adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
    access allow
    adb shell appops set "$app" SYSTEM_ALERT_WINDOW allow
    for (( r = 1; r <= HUNT_ROUNDS; r++ )); do
      hunt AlarmDisplayTest turnedOffLeavesTheAlertInFront "$r"
      hunt AlarmDisplayTest undecidedLeavesTheAlertInFrontEvenWithAccess "$r"
    done
    ;;
  qr)
    adb shell cmd connectivity airplane-mode enable
    adb shell pm grant "$app" android.permission.CAMERA
    for (( r = 1; r <= HUNT_ROUNDS; r++ )); do
      hunt CameraPracticeTest scannedCodeFinishesWithoutOpeningItsContents "$r"
    done
    ;;
esac
echo "HUNT $HUNT_TARGET failures: $hunt_failures"
TAIL
mode=(--segments setup)
if [[ "$HUNT_TARGET" == qr ]]; then mode=(--challenges); fi
for (( b = 1; b <= boots; b++ )); do
  ALARMOMENT_TEST_PORT_ANDROID=$((5580 + 2 * b)) bash scripts/.hunt-gen.sh "${mode[@]}"
done
