# Reproducing the local beta checks

Run integration tests only on disposable virtual devices using invented accounts and calendars. An instrumented test can create, ring, snooze or delete a test alarm. Stop when a step fails and inspect the device state before repeating a shared change. Keep test screenshots and databases outside source control.

## Local build gates

From the root of a clean Git checkout, run

```sh
./scripts/ci.sh --bundle
(cd app/build/ci && shasum -a 256 -c SHA256SUMS.txt)
(cd server && node --test)
./scripts/start-local.sh --check
./ios/check.sh
shellcheck scripts/start-local.sh scripts/*preview.sh scripts/package-beta.sh scripts/seed-emulator.sh ios/check.sh ios/Tests/fixture.sh
```

The checks do not sign a release, open a personal simulator or contact Google. A build validates the code and packages only. The following tests exercise actual UI and system behavior.

## Android pair

Start a fresh local server and dedicated Android preview A and B with the [Mac guide](mac-kit.html). Use a clean local account database. Set both phones to English (US), 12-hour time and the same time zone. Allow notifications, exact alarms, full-screen alarms and read access to calendars in Bridge. Check the system clock and power settings. Keep both phones awake for this scenario.

The menu uses ports 5580 and 5582. Verify `adb devices` and `adb -s SERIAL emu avd name` before setting the two variables. Use the application and test APKs from the same build. The calendar helper checks the dedicated emulator name, path and absence of Android accounts. On Android A, the menu’s **C** option and its confirmation call the same helper as the command below. Cancel first to check that no calendar appears. Running it a second time must leave six entries. The sample uses a reserved device-only calendar and fixed event IDs. Restart and confirm the same two matching events still have one alarm each. The helper can renew all six after they have passed. It uses a fake domain on a blank emulator. Do not add a real Google account.

```sh
A=emulator-5580
B=emulator-5582
test_apk=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$A" install -r -t "$test_apk"
adb -s "$B" install -r -t "$test_apk"
./scripts/seed-emulator.sh "$A"
```

Run an individual scenario with its full class name. Confirm the output contains `OK` and the expected nonzero number of tests. The shell command alone can return success after an assertion fails.

```sh
adb -s "$A" shell am instrument -w -e isolated yes \
  -e class app.bridgealarm.AllMigrationsTest \
  app.bridgealarm.dev.test/androidx.test.runner.AndroidJUnitRunner

adb -s "$A" shell am instrument -w -e isolated yes \
  -e class 'app.bridgealarm.BridgeFlowsTest#calendar' \
  app.bridgealarm.dev.test/androidx.test.runner.AndroidJUnitRunner

adb -s "$A" shell am instrument -w -e isolated yes \
  -e person alex -e other sam -e class 'app.bridgealarm.GroupFlowsTest#account' \
  app.bridgealarm.dev.test/androidx.test.runner.AndroidJUnitRunner
```

Use the last command as the template for the following cases. Replace the method after `#`. On B, swap the device, person and other values. All accounts and names in the suite are disposable. Each step starts its own activity.

| Order | Device and case | Check |
| --- | --- | --- |
| 1 | A · `AllMigrationsTest` | Room opens all six prior schemas and preserves a long saved answer. A seventh case checks storage durability and reads back a completed alarm. |
| 2 | A · `BridgeFlowsTest#calendar`, `restoreDefaultsAndCancel`, `phrases` | Studio becomes Projects with a mint leaf. Three built-in matches become two Focus entries after confirmation. Cancel keeps IDs. A blank fixed phrase disables Save. |
| 3 | A and B · `GroupFlowsTest#account` | Each creates a different account. A uses alex and B uses sam. |
| 4 | A · `invite`, B · `join` | The invitation appears in notifications and in Groups. B has no shared alarms before consent. |
| 5 | B · `memberAdds` | Cancel creates nothing. Confirming a daily 7 AM alarm creates a repeat. B cannot delete it. |
| 6 | A then B · `bothScheduled`, then `repeatOverview` | Both acknowledge the same revision and time. Expanding and folding dates leaves IDs intact. |
| 7 | A · `share`, B · `receivedCalendar` | Two times are received. A reuses personal rows. B sees neutral labels. |
| 8 | B · `observeMinute` and immediately A · `testMinute` in separate terminals | Both arm and ring. B snoozes, A stays active until answered. Confirm B’s next ring independently after five minutes. |
| 9 | A · `rights`, B · `checkReadOnly` | The creator revokes Add. The other member loses the Add control. |
| 10 | A · `leaveWhileOffline`, `stayGoneAfterRestart` | Remove only A’s test forward before the cases. Local group alarms stay gone after a restart. Personal alarms remain. |
| 11 | A then B · `removalSynced` | Restore A’s forward with `adb -s "$A" reverse --no-rebind tcp:8787 tcp:8787` first. Both phones withdraw group alarms. |

After the one-minute test, complete the snoozed alarm and check the stopped status on both phones. Restart the dedicated phones, including once offline. Neither completed alarm should ring again. A later repeat must stay scheduled. The service and both clients also test recovery from a stale snapshot.

To inspect accessibility, use a signed-in test phone at 200% text size, Spanish locale and dark mode before running `DisplayTest#spanishDarkAndLargeType`.

For the previous-app upgrade, use another fresh emulator. Install the 0.4.4 development APK signed by the same local debug key, then the current test APK. Run `BetaUpgradeTest#seedPrevious` with `-e seedPrevious yes`. Update with `adb -s SERIAL install -r -t app/build/ci/Bridge-Alarm-dev.apk` and run `BetaUpgradeTest#verifyMigrated`. Do not uninstall or reset storage between these steps.

## Bubble reminders

Use disposable emulators and synthetic phrases. Run `BubbleTest#previewAndPause`, `BubbleTest#randomIntervalSurvivesReopen` and `BubbleTest#dueOnlyWhenInUse` separately using the Android test command above. They check the draft preview, invalid intervals, saving, returning to Bridge without replaying a missed cue, and pausing. Repeat on Android 9 and a current Android version. On Android 9 and 10, confirm only the in-app option is offered.

1. Set a reminder in Beta 9. Update in place with the same signer. Check that the text, hours, style and enabled state survived. The old daily counter must be gone, the initial random range must be 30–60 minutes and display over other apps must be off.
2. Pause, open **Test bubble**, then **Replay** and **Done**. Repeat from the editor with an unsaved phrase and the keyboard up, outside active hours and in a floating window. The preview stays visible until closed. No test should change the saved text or advance a planned time.
3. On Android 11 or newer choose **Fixed**, 1 minute, **All day**, then **Save and enable**. Use **Show over other apps**. Check that Enable needs notifications, display and usage access. Grant them on the test emulator. Go Home. Verify four appearances, one minute apart, each clearing on its own. Repeat with **Random** from 1 to 2 minutes and check the actual gaps.
4. Try **Test over other apps**. During the countdown open the home screen, a normal app marked as productivity, a game, an app with no category, a full-screen view and a text field with its keyboard up, one at a time. Only the first two should show a bubble. Tap through a bubble and enter immersive mode during movement. Check that it disappears. Return to Bridge to see the outcome of each test.
5. Lock the phone during the countdown. Confirm the overlay stays hidden through unlock. Revoke access and verify the fallback to Bridge. Test **Use inside Bridge only** and the silent notification’s **Pause reminders**. Verify regular alarms keep working.
6. In a disposable iPhone simulator whose name starts with `BridgeAlarmBeta`, run `BubbleUITests/testPreviewAndFrequency` to check preview, replay, saving a fixed interval, switching to random and pausing. Reminders stay inside Bridge on iPhone.

## iPhone and Android

Use a separate clean pilot group with no previous “Morning crew” membership, [the iPhone test setup](../ios/README.md) and Android A. Set the iPhone’s Alarms and notification permissions. Run the iPhone cases individually in Xcode’s test navigator. Use `-e person alex -e other rio` on Android.

1. Complete the personal iPhone alarm and calendar cases first. Leave the Focus fixture available for the sharing test. Check the system alarm registry before and after the group.
2. Run iPhone `GroupUITests/testAccount` and `testInvite`. Confirm the Android account has an invitation and no group schedules. On Android run `join` and `memberAdds`.
3. Open the group on each phone and run iPhone `testSchedule`. Compare the group’s timing confirmations across the same occurrence and version. Run `testNewAlarm` and `testShare` on iPhone, then `fromIPhone` on Android.
4. Run `testRemove` on iPhone and `removedFromIPhone` on Android. A personal reminder must not be withdrawn.
5. With notifications allowed, request a separate friend check from Android. Accept it using `testHelp` on iPhone. Leave enough time for consent and a final sync. Confirm the helper gets a local notice at the agreed time. Use the preset message on Android and `testReply` on iPhone. Verify the reply on Android without logging the code.
6. Use `testLeave` on iPhone and `groupEnded` on Android. Check that the earlier personal alarms are the only ones left. Turn off all test alarms before closing the devices.

## Physical checks still needed

On spare phones, verify loudness, silent mode and Focus behavior, lock screen, real calls and emergency access, loss of network, alarm permission changes, restart, accessibility services and clock changes. Check recovery after a long offline period and confirm that each device reports its actual schedule. A matching receipt or a simulator playback log cannot establish that a person heard an alarm.
