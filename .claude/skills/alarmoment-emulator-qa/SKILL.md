---
name: alarmoment-emulator-qa
description: Use when verifying Alarmoment behavior on an Android emulator - running one instrumented test, reproducing a bug, checking a screen, taking screenshots or recording a demo video. Covers silent emulator setup, permission state per test, helper scripts and known emulator traps.
---

# Emulator QA

Verify on an emulator before claiming anything works. A screenshot or a passing compile is not proof of behavior.
Always say which emulator and Android version you tested. Physical phones (including Samsung) and audible sound are **untested** unless someone tested them for real.

## Rules

- **Silent:** start emulators with `-no-audio` and turn on airplane mode.
- **Fictitious data only** in fixtures, screenshots and videos.
- **Stop only what you started.** Never stop `emulator-5594` (it belongs to another session). Kill your own with `adb -s emulator-5600 emu kill`.

## Boot a clean, silent emulator

`qa.py` starts its own phones. Start one by hand only to poke at the app. If `adb devices` already shows 5600, take another even port from 5602 on.

```sh
source scripts/env.sh
emulator -avd Bridge36 -port 5600 -no-window -no-audio -no-snapshot-save -wipe-data -no-boot-anim > /tmp/emu.log 2>&1 &   # run in background
export ANDROID_SERIAL=emulator-5600
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
adb shell cmd connectivity airplane-mode enable
adb shell svc power stayon true; adb shell input keyevent 224; adb shell wm dismiss-keyguard
adb shell settings put system screen_off_timeout 1800000
```

The AVDs are `Bridge36` (API 36, main), `BridgeLegacy` (API 28, run on port 5602) and `BridgeFold`. If one is missing:
`echo no | avdmanager create avd -n Bridge36 -k 'system-images;android-36;google_apis;arm64-v8a' -d pixel_7`.

## Run instrumented tests

```sh
./scripts/qa.py test HomeViewsTest AlarmDisplayTest#turnedOnOpensTheChallengeOnce
```

It builds both apps, starts silent phones and leaves them on, gives each test the permissions and settings of its segment, checks the results and prints only what failed. Name every test you need in one command. `./scripts/qa.py stop` turns the phones off. See `alarmoment-quick-loop` for which tests to run when.

**When you add a test,** add a `run_cases <Class> <method>` line to `scripts/emulator-check.sh`, in the `segment_<name>` function with the right permissions, and its screenshot names to the `screens` line. `python3 scripts/check-emulator-shards.py` fails when a test is in no part of `shards=`, or in two.

- Each segment sets up the state it needs at its start, so a new segment must too.
- A test must pass on its own. Long segments are cut between classes, and `qa.py` runs single ones. Start with `openHome()`, and with `connectStudio()` when it needs the *Studio* calendar, instead of relying on an earlier class.
- `shot("name")` takes a picture and also reads the page: the test fails when a line ends inside a word ("Lines that end inside a word"). Show that text with `WholeWords`, or put two buttons in a `FlowRow`. Spanish at 200% (`DisplayTest`) finds most of them.
- `run_cases` with **one** method runs only that method. With **several**, it runs the **whole class** and expects exactly the listed methods. A test that needs a different permission state therefore can't go in a separate step for the same class: list every method of the class together, and let the test set and restore its own `appops` with `shell(...)`. (This failed CI once even though every test passed.)

### On a phone you started yourself

Only when `qa.py` can't do it, for example to reproduce a bug by hand first. Install both apps, then set the permission state that the test expects. The matching block in `scripts/emulator-check.sh` is the source of truth:

```sh
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
app=app.bridgealarm.dev
adb shell pm clear $app
adb shell pm grant $app android.permission.POST_NOTIFICATIONS
adb shell appops set $app SCHEDULE_EXACT_ALARM allow      # "deny" for denied-access journeys
adb shell appops set $app USE_FULL_SCREEN_INTENT allow    # "deny" for the no-full-screen cases
adb shell appops set $app SYSTEM_ALERT_WINDOW allow       # only for over-apps / bubble tests; reset with "default"
.claude/skills/alarmoment-emulator-qa/scripts/run-test.sh AlarmDisplayTest turnedOnOpensTheChallengeOnce
```

A shell exit code is not proof: `verify-instrumentation.py` rejects missing, skipped or repeated cases. `-e isolated yes` requires a qemu emulator, 0 accounts, airplane mode on, exact alarms allowed and no media playing. Android 9 also needs the screen awake and unlocked, or the test fails with "No compose hierarchies".

## Manual poking

Helpers are in `scripts/` next to this file (they use `$ANDROID_SERIAL`, default `emulator-5600`):

| Script | Does |
|---|---|
| `e.sh <adb args>` | adb against your emulator |
| `ui.sh` | lists visible nodes as `text\|desc\|bounds\|package` |
| `tap.sh "<text>"` | taps the node with that exact text or description |
| `waittap.sh "<text>" [s]` | waits for it to appear, then taps (use after opening Settings pages) |

```sh
adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png /tmp/s.png
adb exec-out run-as app.bridgealarm.dev cat files/<shot-name>.png > /tmp/shot.png   # screenshots saved by shot("…")
adb shell dumpsys window windows | grep "Alarmoment"        # overlay windows (bubbles, circles)
adb shell dumpsys activity activities | grep -m1 topResumedActivity
adb shell run-as app.bridgealarm.dev cat shared_prefs/gentle_reminders.xml
adb shell screenrecord --time-limit 175 /sdcard/demo.mp4     # then adb pull
```

Check a video without watching it: grab frames with `ffmpeg -ss <t> -i demo.mp4 -frames:v 1 -vf scale=200:-1 fN.jpg`, tile them into a contact sheet, and look at that.
Keep screenshots and videos out of the repo (use a temp folder). Only curated, fictitious screenshots go in `docs/screenshots/`.

## Traps that happened

- **Permissions silently reset.** `SYSTEM_ALERT_WINDOW` went back to `default` between runs and tests failed on their first `granted` check. Re-run the appops lines before each block, and read `adb shell appops get $app SYSTEM_ALERT_WINDOW` when a precondition fails.
- **Stale APK:** if the log says `OK (0 tests)`, the installed test APK does not contain that method. Rebuild and reinstall.
- uiautomator **cannot see other apps' overlay windows**. Use `dumpsys window windows` plus a screencap.
- **Android Settings hides all third-party overlays** (`mForceHideNonSystemOverlayWindow`). A bubble vanishing in Settings is expected. Check rotation in Contacts or Photos instead.
- Overlay windows never receive another app's keyboard in their own insets. Read `wm.currentWindowMetrics.windowInsets.isVisible(ime())`.
- `KEYCODE_ESCAPE` closes the alarm editor and loses the draft. Tap outside the field instead.
- Two visible nodes with the same label break `onNodeWithText`. Rename one.
- UiAutomation caches nodes: call `refresh()` before matching text that changes (ticking clocks).
- **A test can wait for ever while Android restarts the screen** (another language, dark mode, Battery Saver). Reading Compose nodes at that moment hangs in ui-test 1.10 without failing. Make the change through `switchLocale` or `changeColors`, or wait with `awaitNewScreen`, before the next `ready` or `choose`. `scenario.recreate()` is safe.
- **Battery Saver left on by a stopped test** keeps the phone dark, whatever `cmd uimode night no` says. Undo it with `settings put global low_power 0` and `cmd battery reset`.
- **A test loses a picture it has just added** (`has no access to content://media/…`). After `pm clear`, Android takes the app's pictures away from it in a background job, and a phone that has just started can run that job a minute later. `emulator-check.sh` uses `clear_app`, which leaves a new install alone. Do the same by hand.
- **A wait that also taps must look again after its tap.** On a slow phone one tap can use up the whole wait, and the test then gives up on something that worked. Use `pick` for options.
- **A failure in `finally` hides the real one.** The first missing screenshot says where the test had stopped. A tap can also get lost while the keyboard comes back and scrolls the page: in the app, call `stopTyping()` when something other than a text field is chosen.
- **A tap can hit nothing while the keyboard opens or closes.** Android slides the page along a moment after the step that caused it, so a button that was in view just before moves away or ends up behind the keyboard. On GitHub the keyboard starts up to four seconds late, so a button at rest proves nothing yet. In the tests, `performClick()` is the one in `Tap.kt`: it asks Android whether the keyboard is still to come or go, waits until the button rests, and scrolls to it again if it got hidden. A button that never rests is tapped after 10 seconds, and the log says `did not come to rest` (logcat tag `PhoneFlow`).
- **Two text size changes in a row can undo each other.** Android stores the size it has just applied, so a second `font_scale` that arrives in that moment is lost and the tests run at 200%. In `emulator-check.sh`, write `text=2.0` or `text=1.0`: the next test that runs changes the size and waits until Android uses it.
- **Saved data changes before the screen does.** After a wait on `engine.data`, also wait for the screen (`ready`, `readyToAct`) before tapping what the change brings. `choose`, `act` and `reveal` look again by themselves for 10 seconds.
- **Android's own screen can restart under the first test.** On a busy computer System UI needs more than 20 seconds to start. Android then ends it, which also closes the app's page, and the test says `No compose hierarchies`. `emulator-check.sh` waits until System UI stays up, and `qa.py` starts its phones 20 seconds apart. On a phone you started yourself, `adb logcat -d -b events | grep am_anr` shows it.
- **The sound check rings before its test is done.** `startSoundTest()` rings after 15 seconds, and a busy phone can need longer for one page. When the test only needs a waiting alarm, pass `SOUND_TEST_DEEP_MS` (2 minutes). End with `endSoundTest()`: `cancelSoundTest()` leaves a ringing alarm on, and every later test then finds the alarm screen in front.
- **An alarm left by an earlier test rings over a later one.** Tests leave alarms set for fixed times, such as 7:00. When the phone's clock got there, the ringing page covered the screen and a test that has nothing to do with it failed. So `emulator-check.sh` starts every phone between ten and eleven in the morning, whatever the time is outside (GitHub's machines run on UTC). On a phone you started yourself, look at `adb shell date` first. To change its zone, run `cmd time_zone_detector set_auto_detection_enabled false` before `cmd alarm set-timezone`, or Android can put the old one back a second later.
- **An Android 17 phone crashes at its first start.** The command-line tools (19.0) write `target=android-0` into its `.ini` file, and the emulator then runs without hardware acceleration (`mprotect failed`). `ALARMOMENT_ANDROID=37.0 ./scripts/qa.py test …` corrects the file by itself. For a phone you start yourself, write `target=android-37.0` there first.
- **A phone that is open in T3's device panel can't run phone tests.** Both need Android's only UiAutomation, and the test stops with `UiAutomationService … already registered`. Close it in the panel first.

## Flaky CI test triage

1. Read which test failed and its stack.
2. Run it locally with `./scripts/qa.py test <Class>`, 3 times on the branch, and on `main` in a temp worktree (`git worktree add -f /tmp/mainwt origin/main`).
   If it only fails on GitHub, its machine may have been slow: compare the `Time:` lines with an earlier run. Slow your own phone down the same way. Wait a minute after it boots, push a file with `while :; do :; done`, start it 20 times in the background and repeat the test.
3. Read what the app showed when the wait ran out, and look at its picture (`failed-<test>-<port>.png`, also in the run's artifact). Add diagnostics (`describeWindows()`) before guessing.
4. Fix the test (waits, node refresh) or the app, whichever the evidence shows. Use `gh run rerun --failed` only for infrastructure failures.
5. Say plainly which failures were test faults.
