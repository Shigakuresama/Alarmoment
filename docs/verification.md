# Android verification

Use disposable devices, invented events and separate test accounts. Never run a seed, deletion or offline-removal scenario on a personal device or production service. Keep public evidence free of account details, private titles, phrases, codes and diagnostic dumps. See [build instructions](../CONTRIBUTING.md).

## While you work

[qa.py](../scripts/qa.py) runs the checks a change needs and prints only what failed. It starts its own silent phones and never touches a connected one.

```sh
./scripts/qa.py quick                            # unit tests, lint, and whether every phone test is registered
./scripts/qa.py test HomeViewsTest AlarmDisplayTest#turnedOnOpensTheChallengeOnce
./scripts/qa.py affected --run                   # the phone tests that mention what this branch changed
./scripts/qa.py all                              # every part that GitHub runs, four at a time
./scripts/qa.py stop                             # turn off the phones that "test" left on
```

`test` gives each test the permissions of its segment and shares the work between three phones. They stay on, so the next run starts at once. A failure prints its reason, what the app showed at that moment and the lines of the app or test that led there. The full log goes to `app/build/reports/qa`, and a picture of the screen to `app/build/reports/emulator`.

## Repeatable checks

```sh
source scripts/env.sh
python3 scripts/check-emulator-shards.py --list
./scripts/ci.sh --bundle
# Keep synthetic journeys separate from the hosted release.
./gradlew -PalarmomentOrigin= :app:assembleDebug :app:assembleDebugAndroidTest
./scripts/emulator-check.sh
./scripts/emulator-check.sh --challenges
npm --prefix server ci --ignore-scripts --no-audit --no-fund
npm --prefix server test
npm --prefix server run build
ALARMOMENT_SUPPORT=support@example.invalid npm --prefix server run bundle
shellcheck -x scripts/*.sh ios/check.sh ios/Tests/fixture.sh
```

The [Android workflow](../.github/workflows/android.yml) builds the offline Debug and instrumentation APKs once in `build-apks` with an empty sharing origin. Every part downloads the same pair, boots a fresh API 36 emulator and verifies its directory and account count before changing permissions or calendars. The last part uses the QR camera. `shards=` in [emulator-check.sh](../scripts/emulator-check.sh) says what each part runs. To repeat one after the offline build, run e.g. `./scripts/emulator-check.sh --shard 8`.

When every part passes, the workflow saves a marker named after the exact files that the phone tests depend on ([tested-files.py](../scripts/tested-files.py)). A later run with the same files skips the parts: a merge whose pull request passed, or a change to documents, the iPhone app, the server or unit tests only. Start the workflow by hand to run them anyway.

A class that fails on GitHub gets one more run on the same phone. If it passes then, the part passes with a warning that names the class. Look into a class that keeps coming back. The tests for alarm delivery, alarm sound, the alarm screen, live challenges and database upgrades never get a second run.

[check-emulator-shards.py](../scripts/check-emulator-shards.py) checks segment membership, order, cuts and the workflow matrix. A long segment is cut into several parts, so a test must not rely on one from an earlier class. Every instrumented Kotlin `@Test` needs a named [run_cases](../scripts/emulator-check.sh) entry or an explicit method in `OFFLINE_EXCEPTIONS`. Exceptions cover hosted accounts, connected-build family controls and the old 0.4.4 upgrade fixture. Stale exceptions fail the check. The inventory counts distinct methods separately from invocations because some run in multiple configurations or only with an upgrade APK.

The runner checks instrumentation results for each invocation. Missing, skipped, repeated or failed cases fail the job. A class that runs for more than 15 minutes is stopped and fails too, and what each of its threads was doing is saved next to the results. Screenshots from invented data go to `app/build/reports/emulator`. These jobs exercise neither Google sign-in nor the deployed service.

For the real development upgrade, set `ALARMOMENT_BETA10_APK` to the absolute path of your own debug APK built from `v0.5.0-beta10` with the same local debug signer. Run `./scripts/emulator-check.sh` again. On the new emulator the script sets two alarms through the old editor, skips one date, pauses the other alarm, installs the current APK in place and verifies both saved IDs, timing, phrase and skip state. The guide must stay out of the way. The ordinary run exercises the existing-data journey without a second APK.

The Node suite uses disposable PostgreSQL test storage. It covers independent function instances, overlapping writes, lost responses, deletion and one-use codes. The [phone exchange](../contracts/fixtures/friend-check.json) contains six synthetic views. The HTTP test compares them with two fresh function handlers, normalizing random IDs and replacing the one-use code with a leading-zero example. Android reads the same snapshots to test scheduling, visibility and completion. Signed identity fixtures exercise validation with test keys. Only a real account on a correctly signed build can verify Google sign-in.

## Acceptance checklist

| Journey | What to observe |
| --- | --- |
| Signed out | With one test account and two phones, share a group alarm and sign in on the second phone. When the first one connects again, it must show **You’re signed out on this phone**, remove the group alarms and keep the personal ones. The notification opens **Groups** on **Sign in**, and comes back after a restart until someone closes the message in **Groups** or signs in. Signing out from **Account** must show nothing. Repeat in Spanish. |
| Old group news | Use an account that joined a group this week, and sign it out. From another account, change an alarm in that group and invite the first account to a second group. After signing in, the phone must show **Alarm group invitation** for the second group. Join it, sign out and sign in again: now no notification about a group may appear. Then change an alarm from the other account: that must be announced. Repeat with a check-in request, and in Spanish. |
| A group alarm is gone | With two phones, take a shared alarm out on the first one, and then leave the group there. Each time the second phone must show **A group or one of its alarms is gone** and stop ringing it. The phone that made the change shows nothing, and neither does one where that alarm was already stopped, even in airplane mode. The message waits while an alarm rings and while Android hides the app's notifications or only its **Alarm groups** channel. Repeat in Spanish. |
| Group news | With messages set up on staging, use two physical phones with Google Play services. **Groups** must say that changes arrive on their own. Lock one phone and leave it alone for an hour, then add, move and delete a group alarm on the other. Note how long each change takes. Repeat overnight, in Battery Saver, after a restart and with Alarmoment swiped away. Then disable Google Play services on one phone: its **Groups** page must say that it looks every few hours. Repeat in Spanish. |
| Quiet phones | On staging, leave two signed-in phones with a shared daily alarm and a shared calendar alone for two days. Both must stay **Scheduled**, with the age of the last report. Count in Neon how often the database woke: about once a day, and when a phone had something to tell. Then switch one phone off: about a day later the other must show **Waiting for update** for it. |
| Forgotten by Google | On staging, note the address of a signed-in phone (`sessions.push`). Sign out in airplane mode, reconnect and wait a few minutes. A message sent to that address must now fail as `UNREGISTERED`. Repeat with **Turn off Groups**, and by signing in on another phone. |
| Birthday alarms | With an invented contact, turn on **Calendars → Birthday alarms**. Deny Contacts once, then allow. Check 9:00 on the date, change the row's time, hide it, remove it, and revoke the permission. No contact data may appear in a group share, a backup file or an AI request. |
| AI suggestions | With a premium test account, decline and accept the consent, ask for drafts and phrases, plan a wake-up, report a result, turn AI off, sign out. A signed-out or non-premium account shows no AI controls. Airplane mode must keep the built-in assistant working. |
| AI phrasing | With a premium test account, use a repeating alarm and a calendar series, and choose **AI phrasing** for both. Decline the consent, then accept it. The calendar’s examples are its next events, each with a phrase about its title, and change with the tone. A new alarm’s name is sent only after **Write examples** or saving. Home shows the next phrase. Let each one ring at least twice and check that every ring asks for another phrase about its title. Go offline before a ring and check it still has one. Turn the switch off, and sign out: the waiting phrases must go and the phone’s own return. Group, friend and contact-birthday alarms never use it. |
| Ideas with AI | Choose **Fixed phrase** and ask for ideas. Change the tone, then the name: the ideas must go. With an invented title that has a code, the app must say that the title stays on the phone and send nothing. |
| Spotify as the sound | On a physical phone with Spotify, choose a playlist, a song, an album and a podcast in turn, and ring each one unlocked, locked with a PIN and with the app closed. Note how long the alarm stays silent, whether music starts on the locked phone and whether the challenge comes back in front. Repeat offline, signed out of Spotify, with a free account, in Do Not Disturb, during a call, with headphones and Bluetooth, and with Spotify removed: the backup sound must ring each time that music can’t be heard. Compare the volume with an ordinary alarm, press a volume key, and check that the media volume returns to its old level. Pause Spotify from another device: the backup sound must follow. Snooze, stop (and wait at least 5 seconds to confirm Spotify stays stopped and does not resume after focus returns, both with **Pause sound during challenges** on and off), and let a second alarm ring. Set two alarms a minute apart with the same link and leave the first one ringing: the challenge must stay in front of Spotify. Update from 0.5.14 with links in **After the alarm** and find them in the sound of the same alarm. In **Sounds → Spotify**, paste a link while online to confirm the embedded Spotify preview appears instead of the raw URL, open and remove it, and test offline in airplane mode to confirm the compact card and **Retry** appear. When Spotify could not start and the backup sound rang, open **Sounds → Spotify** and check that it explains why (headphones or Bluetooth routing, Do Not Disturb, muted Bluetooth media volume, **Open over other apps** off while unlocked, locked screen, recent restart, active call or launch failure). |
| Questions and reminders | With a premium test account and AI suggestions on, ask how something works, what is planned tomorrow and for a bubble reminder, in both languages. Change the draft with words, test it and save it. The list under an answer must match Home. Ask about something the app can’t do: the answer must say so. |
| Letter colors | Copy a phrase with accents and a code. Right letters turn green, wrong ones red and underlined, in light and dark, over a photo and at the largest text. A calculation never lights up. |
| Alarm name | On a phone with a PIN or a fingerprint, ring a named alarm with **Simple dismiss**, locked and unlocked. Turn off **Show the name on a locked phone** and repeat: the name must wait until the phone is unlocked, also when the screen turns off and on while it rings. Turn it back on and check that the locked phone shows the name again. Then repeat with an invented title that has a code, and with a calendar whose challenge is a phrase **By topic**: the locked phone must not show either. Read the name over a light photo and at the largest text. |
| Categories without a calendar | Without calendar access, create a category at the top of **Calendars**, add two personal alarms, and find them under it on Home. Remove one, then delete the category: both alarms must stay. |
| After an alarm | Set each choice in **After the alarm** and stop the alarm, unlocked and locked. Try an app and a website. On the lock screen, unlock once and cancel once, with the phone upright and on its side: canceling must leave a silent notification that opens it later. Remove the chosen app: one notification must say that nothing opened, and tapping it opens Alarmoment. Listen to the spoken time, and check that the flashlight comes on after a photo challenge and goes off after a minute. Trigger a routine from the notification in Modes and Routines. Nothing may start after a snooze, or while a second alarm rings. |
| Bubble shapes, paths and light | Try every shape with a long reminder at the largest text. Watch each diagonal and **Any direction** over another app. Time **Light up** at 0.4 and 10 seconds for the bubble, the text and both, and check that taps still reach the app underneath. |
| Bubbles today widget | Add it to a real launcher, resize it, and let two reminders appear. Each needs its own count. Pause one, change the phone to dark mode, and check the widget again after midnight. |
| Light and dark | Switch **Settings → Appearance** between its three choices with the phone in each mode. Read every page, dialog and editor in both. Widgets keep following the phone. |
| Home order | Hold a category and drag it past two others, close the app and reopen it. Repeat with TalkBack’s **Move up** and **Move down**. Fold **Recent** and reopen the app. |
| Premium badge | A premium account shows it under the Groups heading and in Account. A free or signed-out one shows nothing. |
| Daily calendar edits | With a category closed, change just the time of a daily series. If Android returns only the first occurrence, check the new time on the heading and the other dates already scheduled. A partial read must keep sharing paused. Verify that a full read clears the warning, a shorter rule removes the extra dates and an explicit cancellation stays canceled. |
| Fresh phone | Start immediately, skip, close and reopen. The first launch never opens an Android permission dialog without a tap. Home has no permission checklist. An optional tip can appear on later visits. The guide remains in Settings. |
| Access | Run the guide again. Deny and revisit each grant, return from Android settings, rotate, and disable a notification channel. Android 9 skips the newer special-access screens. Use my calendar has its own disclosure. |
| Alarm timing | Exercise once, daily, weekdays, custom days and time-zone changes. Rename a skipped repeat and a paused alarm. Check the real next date and paused state. Withdraw exact access. Pending entries cannot replace the confirmed headline. |
| Daily completion | Stop a daily alarm and let a second alarm become the next one. Filter by name and Completed today, change the first alarm, cancel and reload. Confirm both Android times. Save a rename and verify that the row stays visible. Rename again so only the name filter stops matching. Completed today should remain selected. Repeat with a finished one-time alarm and cancel Edit & reuse. |
| Exact advance | Open Ring early for a personal alarm, one calendar event and one group occurrence. Compare the date, seconds and schedule before Apply, after Apply and after saving. Let a daily draft pass its preview time while the picker stays open. The next day should appear without writing an alarm. |
| Media | Assign a separate image to a category, import a short GIF, check it plays in the selected tile, the preview and a real alarm, switch it off and on, pause, switch challenges and then replace it. A replacement plays, and so does the same file added again. Repeat with an animated WebP, in Battery Saver and with Android’s animations off. Recover a thumbnail during an import and check that removing the file still cancels a late result. Aurora and Coast must stay still there. |
| Calendar | Use *Studio* and *Focus*. Change only the lead. Compare preview, additions, removals and late sync with the actual phone schedule. Cancel before confirming. Retry with an event moved while reviewing. A failed or partial read cannot erase the schedule. |
| Calendar confirmation | Try a prefix mismatch, single-event override, then an exact match. Inspect the linked confirmation after moving or removing the event. Confirm current state, avoiding any duplicate alarm. |
| Navigation | Check the five labels, invitation count, Back, tab selection and scroll retention. A page opened from Alarms keeps the Alarms tab. Fold, unfold, rotate and test small screens, dark mode, disabled animations and Spanish at 200% text size. |
| Recovery | Simulate a failed manual write. Review and retry once. Deliberately mistype a phrase, including accents and spacing. Preserve the text and focus the first mismatch. Silent practice leaves the schedule alone. |
| Existing Beta 10 install | On a spare device install the earlier development APK, add a daily alarm and preferences, then install the same-signer development APK with `adb install -r`. Check identity, challenge, preferences, next time and existing calendar rules. Do not expect a transfer into a different package. |

## Calendar typing and the alarm screen

People who already use a topic phrase can open an alarm's details, choose **Use event titles**, review a sample and confirm the change for that calendar. The other route is **Calendars → Edit rules → Event title → Save rules**. The separate **Calendar name** option repeats the calendar's name for every event. A title can include the calendar prefix. Check the preview before saving. If the text looks like a link, an email, a phone number or an access code, or cannot be typed as a supported phrase, the preview uses a neutral sentence.

- Save one new calendar, edit a title and move another event. Compare the next Android schedule with the event list. Reopen and repeat the sync. Check the preview again from the Challenge library after changing just one event to Code + math. A failed read must leave saved alerts available. A live challenge must keep the same answer until it ends.
- On Android 14 or later, disable only full-screen access and schedule a two-minute test. Check that **Test scheduled** shows the time, **Check screen access** and **Cancel test**. Use the repair action, allow access and return. Check **Lock your screen** and the identical time. Cancel and verify the test disappears.
- With a group alarm already set on three phones, repeat the permission change on one phone. Check for **On this phone** in Groups and the group detail. Check that all three schedule confirmations stay visible. Restore access and check that the warning clears. Repeat with the alarm channel quiet. Choose **Default** or **Alerting** and turn on **Pop on screen**.
- With notifications and full-screen alerts enabled, set a test for two minutes and turn the screen off. Confirm the alarm wakes the display. Type a few letters, pause, make a mistake and finish. With **Pause sound during challenges** on, sound should stay paused until you leave, turn off the display or solve the challenge.
- Use a second test while working in another app. Android can show an [alarm banner while unlocked](https://source.android.com/docs/core/permissions/fsi-limits). Tap **Open challenge** and verify that the title is visible only after opening it. Check that the banner clears once the challenge is open. Enter part of the answer, press Home and tap the alarm notification. Verify that the original answer remains and only one alarm is active. Check the same flow from a draft inside Alarmoment. Finish the challenge and confirm the draft is intact.
- Run the silent ringer and **Do Not Disturb → Alarms only** tests independently. Start with a positive alarm volume, lock the emulator and confirm one alarm plays, opens the challenge and keeps the alarm volume unchanged. Restore the initial interruption mode after each test.
- In the Play build and the standalone Demo (0.5.7 and later), deny Display over other apps and check that Home shows **Let alarms open full screen** and Alarm setup lists **Open over other apps · Off**. Tap **Allow**, grant it for the app under test and return: the prompt disappears and the row reads On. Ring an alarm over Android Settings and confirm the challenge opens once; returning Home must not force another takeover. Turn **Open over other apps** off in Alarm setup and confirm the alarm uses the banner; update the app and confirm it stays off. Tap the answer box of a phrase alarm and confirm the sound stops before typing. The [normal Android permission rules](https://developer.android.com/guide/components/activities/background-starts) still apply.
- For the **0.5.10 redo of PR #24**, update in place from 0.5.9 or earlier with setup complete, Android overlay access granted, no stored choice and no on-screen bubbles. Confirm the challenge opens over another app even before revisiting setup. Test an explicit off, on-screen bubbles, incomplete setup, missing access and a fresh install separately. None should switch on automatically. With access granted but the switch off, Settings → Alarm setup should point to the switch. Continue must preserve a saved on.
- In the developer build (0.5.8 and later), create a bubble reminder with **Persistent bubble** on and a Position, turn on **Show on my phone screen** and go Home. After the bubble floats away, a circle with its letter and **×1** appears at that position. Tap it to read the reminder, tap elsewhere to fold it, drag it and rotate the phone. Open the keyboard in another app, open a photo full screen and open Alarmoment: the circle disappears each time and returns afterwards. Tap ✕, turn the reminder off and delete it: each removes the circle. Android's Settings app hides every overlay, so test over another app. `BubbleDotsTest` covers the window, the count, opening and removal.

## Lock-screen and sound tests

Run `./scripts/emulator-check.sh --challenges` for a second, offline Android 16 device. Each of the eight modes wakes the sleeping emulator, plays a single alarm and must close the challenge and foreground notification when solved. The test reads the visible prompts or turned cards. The code and math stages share a single attempt. With sound pause enabled, leave a phrase incomplete for more than a minute, including a wrong submission and a correction. Check both Android’s active alarm players and the alarm state. Leaving should restore playback, and a new edit in a partly filled answer must pause it again. With sound pause disabled, editing must keep the player active. The camera sees a synthetic QR containing only `https://example.invalid/alarmoment-test`. Use `--qr-only` for a short practice scan. Neither test opens the encoded address or uses a phone attached to the host.

The normal run also tests the typing pause, leaving and returning, a silent ringer with a nonzero alarm stream, separate fallback notifications, camera refusal, flash control on supported cameras and the alarm player's gradual gain. Those observations cannot measure audibility, hardware flash brightness or vendor-specific lock screens.

On a disposable emulator, the volume test changes the Android alarm slider while Sound & snooze stays open, verifies the new reading and restores the previous value. A separate case enters and leaves Total silence while Home remains visible. The shipping app only reads the level. A [simulated startup failure](screenshots/ring-retry.png) exercises Retry and Close. Both the back gesture and Close check for a live alarm again before leaving.

1. On a **physical phone**, record Android version, model, build, wake access, notification channels, volume and power mode. Start the two-minute sound test, cancel it and verify it disappears. Schedule a second one. Lock the device, take it offline, and verify the visible challenge and actual sound. Answer the hearing question yourself.
2. Repeat from an ordinary scheduled alarm. Test snooze, stop, time-zone changes, low volume, Do Not Disturb and normal battery restrictions. Stop and snooze must end both normal playback and the backup alert. Review notification-disabled behavior. Restore the original settings afterward.
3. Restart the phone after scheduling, with enough time to finish booting. Test before the first unlock and after it. Ensure an already solved occurrence stays solved. Record human hearing separately from Android reporting an active audio stream.
4. Test with the application process gone, without using Android’s Force stop. Force stop prevents normal alarm delivery. Do not depend on an emulator result for a specific manufacturer.

The offline emulator tests count active alarm players through [Android's playback API](https://developer.android.com/reference/android/media/AudioManager#getActivePlaybackConfigurations()). A control starts two players and checks the count as it rises to two and returns to zero. The remaining cases disable the sound service to check a single backup alert, recovery, snooze, stop and blocked notifications. A person must still confirm the sound on a physical phone.

## Android 17

GitHub tests Android 16. Before a release, run the phone tests on Android 17 too. `sdkmanager` is only needed once.

```sh
source scripts/env.sh
sdkmanager 'system-images;android-37.0;google_apis;arm64-v8a'   # about 5 GB
./scripts/qa.py stop                                             # phones that run another version
ALARMOMENT_ANDROID=37.0 ./scripts/qa.py all
```

`test` takes the same variable. Its phones stay on, so run `stop` again before you go back to Android 16.

- Android 17 [ignores sound, sound focus and volume changes](https://developer.android.com/about/versions/17/changes/bg-audio) from an app without a visible page or a foreground service. Alarms play from `SoundService`, so they are not affected.
- For an app that targets API 37 and has no visible page, that service must also have started from a tap or while the app was visible. Only sound of the alarm type is exempt, in an app with the exact alarm permission. Before changing the target, try two alarms on a locked phone: one through Bluetooth, which plays as media, and one with Spotify, which changes the media volume.
- The alarm’s alert can be folded to one line. Its **Open challenge** button shows once it is unfolded. A tap on the alert opens the challenge too.

## Family controls

On a new install, open Groups. No date should be preselected. Skip the question, restart, then reopen Groups. Confirm that only personal tools are available. On a fresh instance repeat for a child and for someone turning 18 tomorrow. The date must stay on the phone and disappear after submission. With a secure device lock, reset the choice in Settings and complete the adult path. Check that Back from the safety notice stays offline. Disable Groups, cancel the device credential prompt and verify that the choice remains locked. An unlocked, reset phone must ask the neutral question again. Test a signed-in handover with no pending personal alarm on a disposable phone first.

## Settings, views and larger groups

- Open **By category** with a large category, a second group and unassigned alarms. Scroll into the first group, collapse it from its pinned heading, then collapse all and reopen the app. Search for one of the hidden alarms, clear the search and edit an alarm into the closed group. Confirm the group's count and next time, the underlying alarm times, and Android's next alarm. Switch the layout between Cards and Compact with **Group by category** on, then open **Calendars → By event** and back. On an install that last used the old **By event** layout, confirm the one-time notice “Event alarms are now grouped in Calendars” appears once, opens Calendars, and stays dismissed.
- Update from 14 with a custom bubble. Confirm its message, background and next appearance survive and its text opacity is 100% at 1×. Change just the text to 75% and motion to 1.5×. Compare the pinned preview, full test and next actual reminder. The trip takes six seconds. Check reduced motion and confirm the next scheduled time is unchanged.
- Replay the introduction in **Settings → Alarm setup → Run setup guide**. Check both languages with Android's largest text, skipping before any permissions are requested. An in-place upgrade with existing alarms should go directly to Home.
- Follow the initial guide to the phone’s Do Not Disturb controls, return, skip a guide, switch the app language, and reopen the same guide from Tutorials. Check both English and Spanish.
- Connect two independent synthetic calendars. Give one a 15-minute lead, hide the other and reopen Agenda. Confirm the hidden calendar’s alarm still appears at its original time in Alarms. Show it again and compare both times. A failed read must preserve existing rows.
- Update with a reminder saved before style presets (for example dark blue, medium, 85% background). Open it: its look is unchanged and **Custom** shows. Tap each of the four styles, check that the message, schedule, persistent circle and position stay, then change one detail and confirm **Custom** returns. Save, restart and reopen. A new reminder starts as **Soft pill**. Check Spanish at Android's largest text.
- Create two reminders with different intervals, sizes, colors and text effects. Pause or delete one, restart and check the other. Try a full-screen picture and restore the default. Try every challenge silently. Decline the camera, try the fallback, then capture a photo and scan a test QR on a camera-capable device. No image or decoded link should leave the phone.
- Ask the assistant for a weekday alarm, change the lead, switch languages and choose a memory challenge. Verify a draft creates no Android alarm until the user reviews and saves. Try an ambiguous time and an unavailable calendar.
- Use three separate adult test accounts on an isolated service. Have the organizer add two guests. Accept separately, decline and re-invite one guest. Check only the organizer sees the complete roster. Schedule one alarm and verify three confirmations for the same occurrence, time and revision. Ring all three, snooze one, solve another and check the third is still ringing. Leave from one guest and make sure the other two retain the schedule. Use a separate pair for check-ins and shared calendars.
- First week: on a fresh install, let a real test alarm ring the next morning and stop it. Open Alarms and confirm the check-in names its time, sits below any "may not ring" warning and never appears while an alarm rings. Answer **Yes, it worked**, restart and confirm only the one-time bubble suggestion remains. On a second install, answer **Something went wrong** and confirm Alarm setup opens and **Email us** opens an empty draft with nothing attached. Check the evening capybara line (after 6 PM with a morning alarm) and the morning red panda line (after clearing an alarm) in both languages at 200% text. Solve the Memory challenge with and without **Remove animations**.
- Pause a weekday alarm until next Monday. Confirm Home and the widget show its Monday time, the row reads “Paused until”, and Android's next alarm is not before Monday. Restart the phone and change the time zone, then check again. Tap **Resume now** and confirm the next ordinary weekday returns. Repeat in Spanish at 200% text on a narrow screen.
- Turn on **Check I'm awake** for a test alarm a few minutes away, stop it, and leave the phone locked. After 5 minutes a quiet “Still awake?” notification appears; ignore it and confirm the alarm rings again a minute later, and that stopping it schedules nothing further. Repeat, tap **I'm up**, and confirm nothing rings. Restart the phone between the stop and the check once.
- Open **Settings → Tips** and the **Calendars** tab link in both languages at 200% text. Filter by **Bubble reminders**, verify unrelated topics disappear, then select **All**. Check illustrated headers, examples and actions. Buttons to Settings pages (Challenge library, Alarm assistant, Alarm setup) return to Tips with Back; buttons to a tab (Calendars, Agenda, Alarms, Bubbles, Groups) switch tabs like the bottom bar. From the Calendars link, Back returns to Calendars. With a synthetic calendar connected in **Prefix** mode, add “Alarmoment Pick up the cake” from another app and confirm the alarm appears in **Calendars → Agenda** with the calendar's challenge.
- Tap **+**, choose **+15 min** near midnight and save. Confirm the alarm rings the next day at that time, once, and appears in the list with Edit and Delete.
- Back up personal alarms and reminders to a file and an account. Verify the wrong passphrase changes nothing. Restore on a clean install and check the new items are paused. Repeat the restore without duplicating alarms. Confirm a live group remains unchanged and another account cannot see the backup. Remove the test backup and designated test accounts.

## Audio and private cards in 0.5.10

- In **Sound & snooze**, select Default, Speaker and Bluetooth in turn. Check the saved selection after recreation in both languages (`AudioOutputSettingsTest`). On hardware, listen to a preview and a scheduled alarm. Check media volume for Bluetooth and alarm volume for Default and Speaker. Test a disconnected headset, muted media at startup and a disconnect mid-ring for speaker fallback.
- With synthetic adult accounts, save a display name, avatar and cropped photo, then edit a friend's local profile. Check metadata removal, persistence and deletion (`AccountProfileFlowTest`). Exchange an encrypted `AMPRIV1:` note and profile card through a chosen messaging app. Confirm a wrong secret fails and profile and message content stay out of the Alarmoment database.

## Strict accountability

`./scripts/emulator-check.sh` covers these cases on invented data: `AccountabilityFlowTest` (a locked alarm hides Edit, Pause and Delete; the cheat banner text and missing close button; the guard disclosure before Android settings), `StrictCheckEditorTest` (interval and response-window validation in English and Spanish) and `AllMigrationsTest#schema11` (the 11 → 12 upgrade keeps every alarm unlocked). It saves the screenshots `edit-lock`, `cheat-banner` and `guard-disclosure`. Unit tests cover the lock window, cheat detection rules, window classification and the wire fields. The emulator cannot prove the following, so test them by hand on disposable phones with test accounts:

- **Edit lock.** Give a personal alarm **Prevent last-minute edits → 15 min before** and save it 20 minutes ahead. Five minutes later, the row shows a lock, and Edit, Pause, Skip and Delete are gone. After it rings and is solved, it can be edited again. **Lock immediately until it rings** on a daily alarm reopens edits for 15 minutes after each answer.
- **Strict personal alarm.** With **Strict accountability lock** on, ring the alarm. Snooze is hidden. Pressing Home or opening another app brings the challenge back. A phone call, the lock screen and the dialer opened from **Call my helper** are left alone.
- **Cheat detection.** During a strict ring, restart the phone. After boot, Home shows the banner "You have cheated your way out of the alarm. Do you feel proud? Be accountable." with **7 days left** and no close button. Repeat with Settings → Apps → Force stop (Android 11+), with a manual clock change of more than two minutes, and with Display over other apps or notifications turned off. Let the battery run out during a ring (below 3%): no cheat is recorded. Switch the language to Spanish and check the banner text.
- **Protocol 1 on staging.** Apply outstanding migrations in order through [003-accountability.sql](../server/migrations/003-accountability.sql) before deploying the matching service. Check partner cancellation and the 72-hour limit as separate penalty-free releases. Test a single-use code on another check.
- **Strict check-in (two phones).** Request a check-in with **Strict accountability**, a 60-minute interval, a 10-minute window and a 30-minute lock. The partner gets an urgent **Check in for your friend** notification and taps **I'm still available (keep locked)**. Within 30 minutes of the alarm, **Cancel** is replaced by the locked note, and the service answers 409 `locked`. Let the partner miss a window: the alarm unlocks with "Your friend didn't respond in time. Unlocked fairly." and no cheat. In a separate active check use **Emergency exit (counts as cheating)** offline, reconnect and confirm the shared bypass status and the seven-day banner on the requester’s phone.
- **Variant checks.** Play release has `STRICT_DEVICE_GUARD=false`. Inspect its merged manifest for absence of the accessibility service and device-admin receiver. Only optional copyable ADB / Wireless Debugging reliability commands (Doze and app-ops) should appear. Demo and Debug enable the guard options. On an explicitly authorized disposable Device-Owner phone, verify native Lock Task during a strict ring, recovery after reboot and release after solving.
- **Accountability Guard (Demo and Debug only).** Turn it on through the disclosure on Samsung, Xiaomi, Motorola and a Pixel. During a strict ring, open the power menu and open App info for Alarmoment: each one closes and the challenge returns. Call an emergency number from the lock screen and confirm the call is not interrupted (use your country's test procedure, never a real emergency call). After the challenge is solved, Settings behaves normally. Turn the switch off and confirm the guard stops acting at once. **Turn off in Android Settings** should appear until Android's service is off too. Record which vendors leave the power menu open.

## Two Android phones and hosted staging

Use an approved, isolated HTTPS staging deployment with its own database. Leave Google disabled for password-only tests. Never point the fixtures at production. Build both phones with that staging origin and the same contact. For the synthetic calendar, use the debug build on two dedicated, empty emulators. Run the display scripts in separate terminals or interactive windows.

```sh
: "${ALARMOMENT_ORIGIN:?Set the approved staging origin}"
./scripts/ci.sh
./scripts/android-preview.sh --phone A
./scripts/android-preview.sh --phone B
```

Verify the AVD names, directories, account count and serials. Allow core alarm access in the guide on both devices. Seed phone A with `./scripts/seed-emulator.sh emulator-5580` and allow calendar access on A. Install `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` with `adb -s SERIAL install -r -t` on both. Run the calendar flow on A first, then start the pair with fresh fictitious usernames. The following example uses phone A. For B use `emulator-5582` and swap the two names.

```sh
adb -s emulator-5580 shell am instrument -w -e isolated yes \
  -e class 'app.bridgealarm.BridgeFlowsTest#calendar' \
  app.bridgealarm.dev.test/androidx.test.runner.AndroidJUnitRunner

adb -s emulator-5580 shell am instrument -w -e isolated yes \
  -e testOrigin "$ALARMOMENT_ORIGIN" -e person alex -e other sam \
  -e class 'app.bridgealarm.GroupFlowsTest#account' \
  app.bridgealarm.dev.test/androidx.test.runner.AndroidJUnitRunner
```

Check each method for one executed, passing case. Use the group command with the following methods in order.

| Devices and methods | Check |
| --- | --- |
| A and B `account`, A `invite`, B `join` | A different account on each phone. The invitation is visible and requires acceptance. |
| B `memberAdds`, both `bothScheduled` and `repeatOverview` | Cancel writes nothing. Confirm schedules the same revision. Verify both phones acknowledge the actual time. |
| A `share`, B `receivedCalendar` | B sees neutral labels and times. A reuses personal rows. Check that changing a time while B is offline leaves the second acknowledgement pending. |
| B `observeMinute` and immediately A `testMinute` | Both ring. Snooze on B without stopping A. Complete the snooze before moving on. |
| A `friendRequest`, B `friendAccept` | Only A rings after acceptance. Ask for the code on A, run `friendReply` on B when the request arrives, and verify on A. Repeat separately with a declined request, offline backup and expired code. |
| A `rights`, B `checkReadOnly` | Revoking Add removes that control. A conflicting edit must keep the draft until reviewed. |
| A offline `leaveWhileOffline` and `stayGoneAfterRestart` | Disconnect A from the network first. Leaving clears only the shared alarms. No resurrection after restart. |
| Reconnect A, both `removalSynced` | The removal reaches the other phone. Personal alarms remain. |

Exercise report, blocking, account deletion in-app and the browser deletion page on distinct staging accounts. Verify results at the service and on both devices. When Google is enabled, also exercise login, cancellation, linking, reauthentication and browser deletion with designated Google test accounts. Remove test accounts and turn off test alarms when done. Record staging, production and Play review separately.

## Repeats, shared media and reliability in 0.5.11

Automated tests cover the recurrence engine, Room 13 → 14 migration (`AllMigrationsTest#schema13`), resilient media migration (`MediaLibraryTest`), delivery ledger (`DeliveryLedgerTest`), Birthdays diagnostics (`BirthdayDiscoveryTest`), sound readiness (`SoundReadinessTest`), and live `Simple dismiss` ringing (`LiveChallengesTest#liveSimple`). Confirm the following on physical phones before relying on them:

- **Hourly repeats & quiet hours:** schedule an hourly alarm across a **Quiet hours for hourly alarms** boundary, snooze across the boundary, and reboot during a ringing alarm to confirm neither snoozed nor recovered rings are dropped. Confirm that changing **From** / **Until** only takes effect after tapping **Apply**, and that regular, daily, and calendar alarms still ring during quiet hours.
- **Calendar spans & distant birthdays:** attach **Every day of this event** to a multi-day synthetic or test event, edit its end date and title in the calendar app, and verify Alarmoment stays synchronized without changing the calendar. Open **Can't find Birthdays?**, check a real Google Birthdays calendar if present, and pick an all-day date over 45 days away with all-day alarms left off.
- **Shared media library:** upgrade an install that already has a default photo and a category GIF, confirm both survive, stay linked and the GIF starts to play, turn it off and check that it stays still after a restart, reuse one imported photo/GIF/sound across two categories or alarms, and check the in-use delete warning before removing it.
- **Simple dismiss & accessibility:** ring a `Task.SIMPLE` alarm with TalkBack on and with a hardware keyboard/D-pad, checking that focus lands on the control, announces the merged label cleanly, and stops the alarm without offering Random, strict locks, or group sharing.
- **Reliability & UI:** tap through **Sound & snooze** options (Default/System, Speaker, Bluetooth) and **Ring early** to verify buttons stay fixed in EN/ES and at 200% text, confirm **Duplicate → Cancel** leaves no second alarm, and verify **Delete** asks first and refuses if the alarm begins ringing.
