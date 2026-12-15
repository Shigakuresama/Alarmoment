# Bridge Alarm for iPhone

This SwiftUI pilot targets iOS 26 or later. AlarmKit owns system alarms. EventKit reads selected calendars. Bridge stores the answer to a challenge locally and can keep a check-in pending when sound stops. [Apple describes how hardware buttons can dismiss an alarm](https://developer.apple.com/forums/thread/797158). Completing a challenge and silencing an alarm are separate actions.

## Build and open

Use Xcode with the iOS 26 or later SDK, an installed simulator runtime and Swift 6. Open `BridgeAlarm.xcodeproj`, choose the `BridgeAlarm` scheme and select an iPhone simulator. No external packages or developer account are required for the simulator. The project uses `app.bridgealarm.preview`.

For a repeatable build from this directory, run

```sh
export DERIVED_DATA="$(mktemp -d)"
./check.sh
export BRIDGE_SIM_APP="$DERIVED_DATA/Build/Products/Debug-iphonesimulator/BridgeAlarm.app"
../scripts/iphone-preview.sh
```

The check validates property lists, runs the personal and sharing rule suites, builds the simulator app and UI tests, and compiles a Release device build without signing. Use `./check.sh --rules` for the fast tests. The simulator app must match the host architecture. An unsigned device build cannot be installed on a physical iPhone.

## Try it

1. Add a personal alarm and allow Alarms. If the first prompt is missing or denied, use Settings in Bridge to reach its iPhone settings, enable Alarms and return. Preview Smart or Fixed before saving. Reopen the app to verify the schedule.
2. To use Calendars, grant full calendar access and choose a source. Bridge reads timed events up to 45 days ahead and never edits Calendar. Only confirmed rules change the schedule. A permission failure preserves the last known schedule.
3. For Groups, start the local service on the same Mac. Use a different Bridge test account on each device. The debug simulator accepts `http://127.0.0.1:8787`. Physical devices and Release builds require an HTTPS origin. The session is stored in Keychain. This version uses Bridge usernames on iPhone.
4. Keep both apps active during the first sync. An invite requires acceptance once. The iPhone refreshes while active, approximately every five seconds in Groups and every sixteen seconds elsewhere. Wait for **Scheduled on both**. Accepted friend checks can pre-schedule local helper notifications. There is no APNs integration for newly arriving changes while the app is closed.
5. In **Settings → Bubble reminder**, type your phrase and use **Test bubble** to preview it before saving. Try **Replay**. Set a fixed interval or a random minimum and maximum in minutes, then choose font, opacity, movement and active hours. Matching hours mean all day. Turn on **Show reminders**, save and check the next time. There is no daily cap. Bubbles run only while Bridge is active on iPhone. Tap **Pause reminders** in Settings to stop them.

## Simulator-only verification

Use a new disposable simulator whose name starts with `BridgeAlarmBeta`. Keep personal accounts and calendars off it. The UI tests are ordered scenarios. Run individual cases with Xcode’s test navigator. Begin with `BridgeAlarmUITests/testAlarm`. If needed, use `testAlarmSettings`, then repeat the alarm case. The synthetic calendar helper takes the UUID of that booted test simulator.

```sh
./Tests/fixture.sh "$SIM" create
# Run testCustomCalendar with calendar access enabled.
./Tests/fixture.sh "$SIM" move
# Check the new time in Agenda before cancelling the fixture.
./Tests/fixture.sh "$SIM" cancel
```

To inspect the actual AlarmKit registry, use a Debug build on that disposable simulator with permission granted. The probe creates, edits, snoozes, stops and removes a temporary schedule and checks for leftover entries. Run it with no other app changes in flight.

```sh
id=app.bridgealarm.preview
xcrun simctl launch --terminate-running-process "$SIM" "$id" --verify-clock
# Wait for the probe to finish. Check for a fresh file and all PASS lines.
cat "$(xcrun simctl get_app_container "$SIM" "$id" data)/Documents/clock-check.txt"
```

The [cross-platform test order](../docs/verification.md) pairs this simulator with a disposable Android emulator. UI test credentials and dates are examples. Avoid real names, events or passwords.

## Before distribution

Choose your own bundle identifier and signing team when ready for device work. Test actual locked-screen sound, the stop and snooze controls, restart, permission changes, time-zone travel, missed updates, accessibility, and invitation delivery on physical devices. Review the app privacy manifest and store disclosures against the final service and SDKs. This project has no signing team, uploads or live push configuration.
