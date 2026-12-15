#!/bin/bash
# Only dedicated local Android emulators. This never picks an attached phone.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
if [[ ! -f Bridge-Alarm-dev.apk ]]; then cd ..;fi
apk="$PWD/Bridge-Alarm-dev.apk"
if [[ ! -f "$apk" ]];then apk="$PWD/app/build/ci/Bridge-Alarm-dev.apk";fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:/opt/homebrew/bin:$PATH"
if [[ -z "${JAVA_HOME:-}" && -x "$HOME/Library/BridgeAlarmTools/jdk/bin/java" ]];then
  export JAVA_HOME="$HOME/Library/BridgeAlarmTools/jdk"
fi
if [[ -n "${JAVA_HOME:-}" ]];then export PATH="$JAVA_HOME/bin:$PATH";fi
for tool in emulator adb avdmanager java;do
  if ! command -v "$tool" >/dev/null;then
    echo "Missing $tool. Use the Android SDK and JDK 17, or install the APK on a spare phone."
    exit 1
  fi
done
arch=arm64-v8a
if [[ $(uname -m) == x86_64 ]];then arch=x86_64;fi
if [[ ! -f "$apk" || ! -d "$ANDROID_HOME/system-images/android-36/google_apis/$arch" ]];then
  echo "This preview needs the included APK and the Android 36 Google APIs emulator image. Nothing was downloaded."
  exit 1
fi
if [[ ${1:-} == --check ]]; then
  java -version
  echo "Android SDK, image and development APK found."
  exit 0
fi
test_options=()
if [[ ${1:-} == --lab || ( ${1:-} == --phone && -n "${BRIDGE_TEMP_AVDS:-}" ) ]];then
  # No visible window or speaker output when confirming a build on temporary simulators.
  [[ -d "${BRIDGE_TEMP_AVDS:-}" && "$BRIDGE_TEMP_AVDS" == "${TMPDIR%/}/"* ]] || exit 2
  export ANDROID_AVD_HOME="$BRIDGE_TEMP_AVDS"
  test_options=(-no-window -no-audio -gpu swiftshader_indirect)
  choice="${2:-A}"
  port=5584
else
  export ANDROID_AVD_HOME="$HOME/Library/Application Support/Bridge Alarm Beta/Emulators"
  port=5580
  if [[ $# -eq 0 ]];then
    echo "This opens a dedicated local emulator. Allow a few minutes on first use."
    echo "Test alarms can make a real sound. Use invented account details."
    read -rp "Which test phone? A or B [A] " choice
    choice="${choice:-A}"
  elif [[ ${1:-} == --phone && $# -eq 2 ]];then
    choice=$2
  else
    echo "Run without options, or use --check or --phone A or --phone B."
    exit 2
  fi
fi
case "$choice" in
  A|a) choice=A ;;
  B|b) choice=B; port=$((port+2)) ;;
  *) echo "Choose A or B.";exit 2 ;;
esac
mkdir -p "$ANDROID_AVD_HOME"
name="BridgePreview$choice"
serial="emulator-$port"
if ! [[ -f "$ANDROID_AVD_HOME/$name.ini" ]];then
  avdmanager create avd -n "$name" -k "system-images;android-36;google_apis;$arch" --device pixel_6 <<< no
fi
target() { adb -s "$serial" "$@"; }
if ! adb devices | awk -v s="$serial" '$1==s {found=1} END{exit !found}';then
  echo "Starting test phone $choice..."
  # A booted emulator is kept open until the user closes it.
  if [[ ${#test_options[@]} -gt 0 ]]; then
    emulator -avd "$name" -port "$port" -no-snapshot -no-boot-anim -no-metrics -memory 2560 -cores 2 "${test_options[@]}" >"$ANDROID_AVD_HOME/$name.log" 2>&1 &
  else
    emulator -avd "$name" -port "$port" -no-snapshot -no-boot-anim -no-metrics -memory 2560 -cores 2 >"$ANDROID_AVD_HOME/$name.log" 2>&1 &
  fi
  emulator_pid=$!
fi
ready=no
for _ in {1..180};do
  if [[ -n "${emulator_pid:-}" ]] && ! kill -0 "$emulator_pid" 2>/dev/null; then break;fi
  if [[ $(target shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true) == 1 ]];then ready=yes;break;fi
  sleep 1
done
if [[ "$ready" != yes || $(target emu avd name 2>/dev/null | sed -n '1p' | tr -d '\r') != "$name" ]];then
  echo "No dedicated emulator available at $port. No other phone was changed."
  exit 1
fi
echo "Opening Bridge on Android $choice..."
target install -r -t "$apk"
if ! target reverse --list | awk '$2=="tcp:8787"{found=1} END{exit !found}'; then
  target reverse --no-rebind tcp:8787 tcp:8787
fi
target shell am start -n app.bridgealarm.dev/app.bridgealarm.MainActivity
echo "Open Groups. Keep Start Bridge.command running for group changes."
echo "Choose a different username on each phone. Close the emulator window when finished."
if [[ -n "${emulator_pid:-}" && ${1:-} != --phone ]];then wait "$emulator_pid";fi
