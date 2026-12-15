#!/usr/bin/env bash
# Only seed a dedicated local emulator, never a real phone or real calendar.
set -euo pipefail
if [[ $# != 1 || ! $1 =~ ^emulator-[0-9]+$ ]]; then
  echo 'Pass the serial of one disposable BridgePreviewA or BridgePreviewB emulator.'
  exit 2
fi
export ANDROID_SERIAL="$1"
verify_phone() {
  local name avd accounts base
  name=$(adb emu avd name | sed -n '1p' | tr -d '\r')
  [[ "$name" =~ ^BridgePreview[AB]$ ]] || { echo "Use an isolated Alarmoment emulator.";return 1; }
  if [[ -n "${BRIDGE_SAMPLE_TARGET:-}" && "$BRIDGE_SAMPLE_TARGET" != "$name" ]];then
    echo "The selected virtual phone does not match Android A."
    return 1
  fi
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ]] || return 1
  avd=$(adb emu avd path | sed -n '1p' | tr -d '\r')
  base="${BRIDGE_TEMP_AVDS:-$HOME/Library/Application Support/Bridge Alarm Beta/Emulators}"
  if [[ ! -d "$avd" || ! "$avd" -ef "$base/$name.avd" ]];then
    echo "Use the emulator opened by scripts/android-preview.sh."
    return 1
  fi
  accounts=$(adb shell dumpsys account | tr -d '\r' | sed -n 's/^ *Accounts: *\([0-9]*\) *$/\1/p')
  if [[ "$accounts" != 0 ]];then
    echo "Use a test phone with no accounts in Android Settings."
    return 1
  fi
}
verify_phone
tables='content://com.android.calendar'
account=studio@example.invalid
adapter='caller_is_syncadapter=true&account_name=studio%40example.invalid&account_type=LOCAL'
find_calendar() {
  adb shell "content query --uri $tables/calendars --projection _id:name:account_type" |tr -d '\r'
}
existing=$(find_calendar)
if [[ "$existing" == "No result found."* ]];then
  adb shell "content insert --uri '$tables/calendars?$adapter' --bind account_name:s:$account --bind account_type:s:LOCAL --bind name:s:$account --bind calendar_displayName:s:Studio --bind ownerAccount:s:$account --bind sync_events:i:1 --bind visible:i:1 --bind calendar_access_level:i:700 --bind calendar_color:i:-15965606 --bind calendar_timezone:s:America/Los_Angeles"
  existing=$(find_calendar)
fi
if [[ "$existing" =~ ^Row:\ 0\ _id=([0-9]+),\ name=studio@example\.invalid,\ account_type=LOCAL$ ]];then
  cal="${BASH_REMATCH[1]}"
else
  echo "Use an empty test emulator without other calendars."
  exit 1
fi

# Android can recycle numeric row IDs. Stable sample IDs allow a fresh provider
# scan to match the same six events without weakening the real calendar checks.
read_events() {
  adb shell "content query --uri $tables/events --where 'calendar_id=$cal' --projection _id:_sync_id:dtend" |tr -d '\r'
}
events=$(read_events)
if [[ "$events" == "No result found."* ]];then events="";fi
count=0
future=no
now=$(date +%s)
known=" "
if [[ -n "$events" ]];then
  while IFS= read -r row;do
    if [[ "$row" =~ ^Row:\ [0-9]+\ _id=([0-9]+),\ _sync_id=bridge_studio_([1-6]),\ dtend=([0-9]+)$ ]];then
      index="${BASH_REMATCH[2]}"
      [[ "$known" != *" $index "* ]] || { echo "Duplicate sample detected. Existing events kept.";exit 1; }
      known="$known$index "
      if (( BASH_REMATCH[3] >= now*1000 ));then future=yes;fi
      count=$((count+1))
    else
      echo "Studio has other events. Nothing changed."
      exit 1
    fi
  done <<< "$events"
fi
if [[ $count == 6 && "$future" == yes ]];then
  echo "The Studio sample is already here. Nothing was added."
  exit 0
fi
start=$((now/3600*3600+23400))
i=0
for title in 'Alarmoment Morning run' 'Focus Design review' 'Focus Project time' 'Alarma Reto Weekly review' 'Alarmoment Walk the dog' 'Focusing today';do
  i=$((i+1))
  at=$(((start+i*3600)*1000))
  end=$((at+1800000))
  key=bridge_studio_$i
  if [[ "$known" == *" $i "* ]];then
    # Renew only the kit's own expired set. Never overwrite an edited title.
    if [[ "$future" == no ]];then
      adb shell "content update --uri '$tables/events?$adapter' --where \"calendar_id=$cal AND _sync_id='$key'\" --bind dtstart:l:$at --bind dtend:l:$end"
    fi
    continue
  fi
  adb shell "content insert --uri '$tables/events?$adapter' --bind calendar_id:i:$cal --bind _sync_id:s:$key --bind uid2445:s:$key@example.invalid --bind title:s:'$title' --bind dtstart:l:$at --bind dtend:l:$end --bind eventTimezone:s:America/Los_Angeles --bind eventStatus:i:1"
done
count=$(read_events |grep -c '_sync_id=bridge_studio_[1-6],')
[[ "$count" == 6 ]] || { echo "Could not verify the six events. Check the test phone.";exit 1; }
echo "Studio is ready. Open Calendars on the test phone and allow access. Try the prefix Focus."
