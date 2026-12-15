#!/usr/bin/env bash
# Only seed a dedicated local emulator, never a real phone or real calendar.
set -euo pipefail
if [[ $# != 1 || ! $1 =~ ^emulator-[0-9]+$ ]]; then
  echo 'Pass the serial of one disposable BridgePreviewA or BridgePreviewB emulator.'
  exit 2
fi
export ANDROID_SERIAL="$1"
name=$(adb emu avd name | sed -n '1p' | tr -d '\r')
[[ "$name" =~ ^BridgePreview[AB]$ ]] || { echo "Use an isolated BridgePreview emulator.";exit 1; }
test "$(adb shell getprop ro.kernel.qemu|tr -d '\r')" = 1
tables='content://com.android.calendar'
existing=$(adb shell "content query --uri $tables/calendars --projection _id:name" | tr -d '\r')
if [[ "$existing" == *"alex@example.invalid"* ]]; then
  echo "Fixture calendar already present. No changes."
  exit 0
fi
[[ "$existing" == "No result found."* ]] || {
  echo "Use an empty test emulator without other calendars."
  exit 1
}
adb shell 'content insert --uri "content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=alex%40example.invalid&account_type=com.google" --bind account_name:s:alex@example.invalid --bind account_type:s:com.google --bind name:s:alex@example.invalid --bind calendar_displayName:s:Studio --bind ownerAccount:s:alex@example.invalid --bind sync_events:i:1 --bind visible:i:1 --bind calendar_access_level:i:700 --bind calendar_color:i:-15965606 --bind calendar_timezone:s:America/Los_Angeles'
cal=$(adb shell "content query --uri $tables/calendars --projection _id:name" |sed -n 's/^.*_id=\([0-9]*\), name=alex@example.invalid.*/\1/p')
[[ "$cal" =~ ^[0-9]+$ ]]
start=$(($(date +%s)/3600*3600+23400));i=0
for title in 'Bridge Alarm Morning run' 'Focus Design review' 'Focus Project time' 'Alarma Reto Weekly review' 'Bridge Alarm Walk the dog' 'Focusing today';do
i=$((i+1));at=$(((start+i*3600)*1000));end=$((at+1800000))
adb shell "content insert --uri $tables/events --bind calendar_id:i:$cal --bind title:s:'$title' --bind dtstart:l:$at --bind dtend:l:$end --bind eventTimezone:s:America/Los_Angeles --bind eventStatus:i:1"
done
adb shell "content query --uri $tables/events --where 'calendar_id=$cal' --projection _id:title:dtstart"
