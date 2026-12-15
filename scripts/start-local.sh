#!/bin/bash
# This file also runs as "Start Bridge.command" at the top of the Mac kit.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
if [[ ! -f server/index.mjs ]]; then cd ..; fi
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH:${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools"
if ! command -v node >/dev/null || ! node -e "process.exit(Number(process.versions.node.split('.')[0]) >= 26 && typeof Temporal === 'object' ? 0 : 1)"; then
  echo "Bridge needs Node 26 or later on this Mac. No software was installed."
  exit 1
fi
unset GOOGLE_CLIENT_ID
if [[ "${1:-}" == --check ]]; then
  node scripts/check-local.mjs
  exit 0
fi
if [[ -n "${1:-}" && "$1" != --server ]]; then
  echo "Run without options, or use --check or --server."
  exit 2
fi
export BIND=127.0.0.1 PORT=8787
base="$HOME/Library/Application Support/Bridge Alarm Beta"
mkdir -p "$base"
export BRIDGE_DB="$base/bridge.sqlite"
phones=()
node server/index.mjs &
service=$!
cleanup() {
  trap - EXIT INT TERM HUP
  if [[ ${#phones[@]} -gt 0 ]]; then
    for serial in "${phones[@]}"; do
      adb -s "$serial" reverse --remove tcp:8787 >/dev/null 2>&1 || true
    done
  fi
  if kill -0 "$service" 2>/dev/null; then
    kill -TERM "$service" 2>/dev/null || true
    wait "$service" 2>/dev/null || true
  fi
}
trap cleanup EXIT
trap 'exit 0' INT TERM HUP
ready=no
for _ in {1..40}; do
  if ! kill -0 "$service" 2>/dev/null; then break; fi
  if check=$(curl --noproxy '*' --max-time 1 --silent --fail http://127.0.0.1:8787/health) && grep -q '"google":false' <<< "$check"; then
    sleep .25
    if kill -0 "$service" 2>/dev/null; then ready=yes;fi
    break
  fi
  sleep .25
done
if [[ "$ready" != yes ]]; then
  echo "This window did not start a new server."
  exit 1
fi
echo
echo "Bridge Alarm is ready on this Mac. Google sign-in is off."
echo "Your local test accounts stay in $base"
echo "Keep this window open. Press Control+C to stop the server."
echo
if [[ "${1:-}" == --server || ! -t 0 ]]; then
  wait "$service"
  exit
fi
apk="Bridge-Alarm-dev.apk"
if [[ ! -f "$apk" ]];then apk="app/build/ci/Bridge-Alarm-dev.apk";fi
connect_phone() {
  local device="$1" model reply mappings
  model=$(adb -s "$device" shell getprop ro.product.model </dev/null | tr -d '\r\n')
  echo
  printf 'Connect %s (%s) to this local test server? [y/N] ' "$model" "$device"
  read -r reply
  [[ $reply == y || $reply == Y ]] || return 0
  if [[ -f "$apk" ]]; then
    printf 'Install or update the development app on this phone? [y/N] '
    read -r reply
    if [[ $reply == y || $reply == Y ]]; then
      if ! adb -s "$device" install -r -t "$apk" </dev/null; then
        echo "Installation failed. Your previous app was left in place. No data was erased."
        return 0
      fi
    fi
  fi
  mappings=$(adb -s "$device" reverse --list </dev/null)
  if grep -q ' tcp:8787 ' <<< "$mappings";then
    echo "This phone already has a forwarding rule on port 8787. Leaving it alone."
    return 0
  fi
  if adb -s "$device" reverse --no-rebind tcp:8787 tcp:8787 </dev/null;then
    phones+=("$device")
    echo "Connected. Open Bridge Alarm, choose Groups and use http://127.0.0.1:8787"
  fi
}
android="./Open Android.command"
iphone="./Open iPhone.command"
[[ -f "$android" ]] || android="./scripts/android-preview.sh"
[[ -f "$iphone" ]] || iphone="./scripts/iphone-preview.sh"
while kill -0 "$service" 2>/dev/null; do
  echo
  echo "  1    Android A + iPhone"
  echo "  2    Android A + Android B"
  echo "  3    Android A only"
  echo "  4    iPhone only"
  echo "  C    Add an optional sample calendar to Android A"
  echo "  U    Choose an Android device already attached by USB"
  echo "  Q    Stop the server"
  echo
  echo "Test alarms can make a real sound. New virtual phones may take a few minutes."
  read -rp "Choose a number or letter, then press Return.  " answer || break
  case "$answer" in
    1|2|3|4)
      if [[ "$answer" == 1 || "$answer" == 3 || "$answer" == 2 ]]; then
        "$android" --phone A || echo "Could not open Android A. Check the message above."
      fi
      if [[ "$answer" == 2 ]];then
        "$android" --phone B || echo "Could not open Android B. Check the message above."
      elif [[ "$answer" == 1 || "$answer" == 4 ]];then
        "$iphone" || echo "Could not open iPhone. Check the message above."
      fi
      ;;
    c|C)
      target=emulator-5580
      if [[ -n "${BRIDGE_TEMP_AVDS:-}" ]];then target=emulator-5584;fi
      if ! command -v adb >/dev/null || ! adb devices | awk -v id="$target" '$1==id && $2=="device" {found=1} END{exit !found}';then
        echo "Open Android A with option 1, 2 or 3 first."
        continue
      fi
      echo "Use six invented events on an empty Android A. No Google sign-in."
      echo "Connecting Studio can set alarms. If all six sample events have passed, this moves them to new times."
      read -rp "Add or renew Studio on this virtual phone? [y/N] " consent
      if [[ "$consent" == y || "$consent" == Y ]];then
        BRIDGE_SAMPLE_TARGET=BridgePreviewA ./scripts/seed-emulator.sh "$target" </dev/null || echo "Check the sample calendar instructions in Start here.html."
      else
        echo "No calendar added."
      fi
      ;;
    u|U)
      if command -v adb >/dev/null; then
        echo "Checking for approved USB devices..."
        while IFS= read -r device <&3; do
          [[ -n "$device" ]] && connect_phone "$device"
        done 3< <(adb devices -l | awk '$2 == "device" && $1 !~ /^emulator-/ && / usb:/ {print $1}')
      else
        echo "Android platform tools were not found."
      fi
      ;;
    q|Q) break ;;
    *) continue ;;
  esac
  echo "Open Groups on both phones. Create different test usernames and invite the other person."
  echo "Keep this window open until you've left the group and closed the test phones."
done
