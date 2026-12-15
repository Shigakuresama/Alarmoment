#!/bin/bash
# Start an isolated iPhone preview using already-installed Xcode resources.
set -euo pipefail
cd "$(dirname "$0")"
if [[ ! -d BridgeAlarm.app ]]; then cd ..;fi
app="${BRIDGE_SIM_APP:-$PWD/BridgeAlarm.app}"
if [[ ! -d "$app" ]]; then
  echo "The simulator app is missing. Use the complete Mac kit or set BRIDGE_SIM_APP to your simulator build."
  exit 1
fi
if [[ $(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$app/Info.plist") != app.bridgealarm.preview ]];then
  echo "Unexpected preview package."
  exit 1
fi
if ! xcrun --find simctl >/dev/null 2>&1;then
  echo "Open Xcode once and make sure the iPhone simulator is installed."
  exit 1
fi
# Never choose a personal simulator by device model or by which one is running.
name="BridgeAlarmBeta • Local preview"
if [[ -n "${BRIDGE_LAB_IPHONE:-}" ]];then
  [[ "$BRIDGE_LAB_IPHONE" =~ ^BridgeAlarmBeta[0-9]+$ ]] || exit 2
  name=$BRIDGE_LAB_IPHONE
fi
read -r runtime kind udid state < <(/usr/bin/python3 - "$name" <<'PY'
import json,subprocess,sys
data=json.loads(subprocess.check_output(['xcrun','simctl','list','-j']))
for runtime in sorted(data['runtimes'],key=lambda r:tuple(int(s) for s in r['version'].split('.') if s.isnumeric()),reverse=True):
    if not runtime['isAvailable'] or '.iOS-' not in runtime['identifier'] or int(runtime['version'].split('.')[0])<26:
        continue
    models=[m for m in runtime.get('supportedDeviceTypes',[]) if m['name'].startswith('iPhone')]
    if not models:continue
    model=next((m for m in models if m['name']=='iPhone 17'),models[0])
    device=next((d for d in data['devices'].get(runtime['identifier'],[]) if d['name']==sys.argv[1] and d.get('isAvailable')), {})
    print(runtime['identifier'],model['identifier'],device.get('udid','new'),device.get('state','Shutdown'))
    break
else: print("none none none none")
PY
)
if [[ $runtime == none ]];then
  echo "An iOS 26 or later iPhone simulator is required. Nothing was downloaded."
  exit 1
fi
if [[ "${1:-}" == --check ]];then echo "Simulator runtime and Bridge Alarm package found."; exit 0;fi
if [[ $# -gt 0 ]];then echo "Run without options, or use --check.";exit 2;fi
if [[ "$udid" == new ]];then
  echo "Creating a dedicated local iPhone preview. Your other devices are unchanged."
  udid=$(xcrun simctl create "$name" "$kind" "$runtime")
fi
if [[ "$state" == Shutdown ]];then xcrun simctl boot "$udid";fi
if [[ -z "${BRIDGE_LAB_IPHONE:-}" ]];then
  open -a Simulator --args -CurrentDeviceUDID "$udid"
fi
xcrun simctl bootstatus "$udid"
xcrun simctl install "$udid" "$app"
xcrun simctl launch --terminate-running-process "$udid" app.bridgealarm.preview
echo "For sharing, leave Start Bridge.command running and open Groups."
echo "If the alarm prompt does not appear, open Settings in Bridge and allow Alarms in iPhone Settings."
