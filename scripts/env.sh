#!/usr/bin/env bash
# Source this file. A caller-provided JDK/SDK always takes precedence.
if [ -z "${ANDROID_HOME:-}" ]; then
  if [ -d "$HOME/Library/Android/sdk" ]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
  else
    export ANDROID_HOME="$HOME/Android/Sdk"
  fi
fi
# This Mac keeps its Java here instead of installing it for the whole system.
if [ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/Library/BridgeAlarmTools/jdk" ]; then
  export JAVA_HOME="$HOME/Library/BridgeAlarmTools/jdk"
fi
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/build-tools/36.0.0:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
