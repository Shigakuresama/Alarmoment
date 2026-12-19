#!/bin/bash
# e.sh <adb args> : adb against this session's own emulator (default emulator-5600).
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
source "$ROOT/scripts/env.sh" >/dev/null 2>&1
exec adb -s "${ANDROID_SERIAL:-emulator-5600}" "$@"
