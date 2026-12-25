# Alarmoment for Android · First run and navigation

## Why change the journey

A first-time user needs to set one dependable alarm. The supplied Beta 9 review describes an alarm list crowded with permission requests, calendar setup, practice and status. A person with a single wake-up time had to work out which steps mattered. A saved record could also look like a confirmed alarm before Android accepted it.

The design should let someone set a personal alarm without an account or calendar, tell whether Android scheduled it, and check sound with the screen locked. A calendar user should see the actual ring time before connecting. The same controls should remain available after setup, including if a system setting changes.

This specification covers the Android client built from Beta 10, including its transitions to Android settings. It excludes iPhone changes, account provisioning, billing, and distribution decisions. A passing device test cannot establish whether a person heard a sound or whether a store will approve a listing.

## The journey

Wait for the first successful local read before deciding whether to show Welcome. While it loads, show progress. If the read fails, keep the previous schedule and offer Try again on Alarms. Leave the first-run decision unset. A failed read never counts as an empty profile.

1. **First launch.** Show Welcome only after a successful read finds no alarms or calendar sources and setup has never been dismissed. The clock hands turn into a check. Set up alarms starts the guide. Skip for now goes to Alarms and keeps that choice on the next launch. Both actions work immediately.
2. **Alarm permissions.** Explain each unmet need in order. Alarms & reminders controls precise scheduling. Notifications allow alarm alerts, confirmations and a backup tone. Full-screen notifications let the challenge appear over the lock screen. Only the corresponding tap may launch a system dialog or settings screen. Android versions before 12 need no exact-alarm toggle, before 13 use system notification settings and before 14 need no full-screen toggle.
3. **Control remains with the user.** Re-read system state after a return. Advance on a grant. After a denial, explain what remains off and offer a retry or skip. If reminders or backup sound are muted at the channel level, take the user to that channel. Back revisits the preceding step. From Welcome, Back or Skip for now returns to the origin. Exit setup does the same without undoing grants. On first launch that origin is Alarms. From Settings it is the Alarm setup detail. From Groups it is the current Groups page. Rotation preserves the step and its history. No countdown or required network call delays entry.
4. **Check.** Summarize access, skipped steps and zero alarm volume. Offer the system Do Not Disturb controls, including Android’s Modes screen. Explain how to allow alarms in the mode the person uses. Opening the screen never changes that mode. Check the sound with the same mode enabled. With exact access, offer one phrase alarm: in 15 seconds by default, or in two minutes to check a sleeping screen. With the alarm volume at zero, say so first and offer the volume controls; the test stays available. Ignore repeat taps while its row exists. Only Android’s acceptance earns a confirmed time and lock instructions. If registration fails or the test waits for a slot, show the reason. Keep Cancel test available for an active row even after a permission change. Cancelling removes the test and recalculates eligible alarms. A completed or missed test frees its slot. Keep the hearing question until the user answers Yes or No, then remove the test row. Only Yes confirms hearing. With no response, hearing stays unknown. Silent practice creates no alarm.
5. **First alarm.** On the first-launch summary, show Set a personal alarm and Use my calendar only when there is no sound-test row. The personal option opens the editor. The calendar option explains on-device reads, background checks and optional sharing before asking for read-only access. A denial keeps the personal path available. Calendar permission by itself selects no calendar and creates no alarm. Go to alarms stays available throughout.
6. **Review an existing setup.** Settings → Alarm setup → Run setup guide offers Back to settings at the summary. Groups → Review alarm setup offers Back to groups. Both reuse the permission checks and omit the first-alarm choices.
7. **Return with a schedule.** Existing alarms or calendar sources bypass first launch. Ringing takes priority over all screens. A schedule notification looks up the latest rows by ID, including changed or removed entries. Group and bubble notifications open their own sections. Opening a receipt never schedules or restores an alarm.

## Where things belong

| Destination | Primary task | Recovery and secondary tasks |
| --- | --- | --- |
| Alarms | View the earliest confirmed time, create and edit personal alarms, expand upcoming entries | Show earlier unconfirmed alarms with reasons, practice a saved challenge, cancel a running test or answer its hearing question |
| Calendars | Connect each synced calendar, preview changes and confirm its rule. Manage calendars hides selected calendars from this list and Agenda while keeping their alarms | Check an event against the selected calendar and title rule, verify Android's acceptance, handle late sync and choose events manually |
| Groups | Use a neutral age screen. Keep sharing offline for anyone under 18 or skipping. After an adult accepts the safety notice, check the hosted service before showing account entry. Manage invitations, shared times and friend check-ins. | Reveal a count on the Groups tab and rail. Review an uncertain save against the service before sending it again. Offer blocking, reporting and account deletion |
| Bubbles | Create, test and pause floating reminders | Replay the bubble guide from the empty state. Bubbles that are due show on Home. |
| Settings | Reopen setup, then **Ringing & challenges** (sound and snooze, alarm screen, challenge library), **Assistant & backup**, **Preferences** (language) and **Help & legal** (tutorials, about) | The Alarms header has shortcuts to challenge practice and the alarm assistant. Back returns to the screen that opened the page. |

### Calendars with the same name

For new typing rules, a local preview shows the next event's title. **Calendar name** is a separate choice. The stored `CALENDAR` value on existing calendars means **By topic** and leaves event titles out of the challenge until the owner switches it. **Use event titles** asks for confirmation on that calendar and shows a sample. Manual text, custom text, private mode and active puzzles retain their saved answers. When one occurrence has a different challenge, the phrase library continues showing both accounts and offers practice for actual typing examples.

Connect each calendar separately and check its account before confirming the times. In **Create a category**, [calendars with identical names](screenshots/calendar-names.png) show their accounts under the name. If the same account contains more than one calendar with that name, each has a number. Reordering the provider rows leaves their numbers unchanged. The app still saves the category against each calendar’s original identifier.

The [Agenda](screenshots/names-in-agenda.png), event list and local group confirmation also distinguish duplicate names. People in a group receive the times they agreed to share. The local account label stays on the device. **Manage calendars** hides an entry from Calendars and Agenda. Its alarms remain on Alarms.

### Settings and quick guides

The app follows the device language on first launch, using Spanish for Spanish devices and English otherwise. **Settings → Language** can override this choice. Keep each guide short and skippable. Completing or skipping it persists on the device. Tutorials can open each guide again.

- The assistant parses an English or Spanish request on the phone. It suggests a time, days and a challenge. Only a reviewed save schedules an alarm.
- Each bubble has its own interval, schedule, effect and pause control. On Android 11 and later, bubbles float over other apps once the person allows Display over other apps, never inside Alarmoment. They pause in full-screen apps unless the person allows them there. Home shows how often each bubble appeared today. Android 9 and 10 show them inside Alarmoment.
- In **Settings → Challenge library**, tap a card to play and its star to set the default for new alarms and calendars. The card stays in place. **My phrases** separates the personal draft from each calendar's phrase. Practice a draft, return, edit and save it. Choose **Fixed phrase** on a new alarm to use those words. Existing alarms keep their text.
- Practice uses the selected alarm background without scheduling or playing sound. The photo and QR challenges offer a calculation if the user declines camera access. Practice text and guide actions must remain legible over a dark alarm scene.
- Adults can save a manual encrypted copy to a file or to their account. Restore previews the personal items and starts them paused. No group, account session or calendar permission transfers with this backup.

Keep the five names (Alarms, Bubbles, Calendars, Groups, Settings) beside their icons. At widths of at least 720 dp use a navigation rail, even with large text. On narrower screens use one row while every label fits. Otherwise stack the tabs in two rows (3 + 2), and in rows of two only when the longest label at a readable size would not fit a third of the width. A landscape phone under 480 dp tall uses the rail instead of stacked tabs. Welcome shows a rising sun when at least 420 dp of height is available. Below that, keep the mark and both actions and omit the landscape. English and Spanish follow the same paths. A heading, status text and an action accompany meaningful icons. Navigation transitions are finite and follow the system motion scale.

### What informed the layout

| Source | Interaction studied | Decision in Alarmoment |
| --- | --- | --- |
| [Google Clock](https://support.google.com/clock/answer/2840926?hl=en) | The alarm itself exposes its edit and repeat controls. | After a daily alarm rings, show its next time on the same editable entry. Keep the optional reuse action for finished one-time alarms separate. |
| [Samsung Clock](https://www.samsung.com/in/support/mobile-devices/how-to-create-alarm-group-in-galaxy-devices/) | Organize several related alarms under a name. | Give personal alarms and calendars a shared category filter. Keep “Groups” for invited people. Changing a filter never pauses an alarm. |
| [Alarmy](https://alarmy-android.zendesk.com/hc/en-us/articles/900000759543--Wake-Up-Check-How-does-the-Wake-Up-Check-feature-work) | A follow-up check is separate from the initial wake-up task. | Keep practice separate from ringing. A future opt-in wake-up check would need a visible deadline and its own cancellation control. It is not enabled in this build. |

Settings starts with the setup status, then wake-up choices, the assistant and backup, preferences and help. The current tab changes its icon and label together. Back travels in the reverse direction. English and Spanish use the same order. (The older [Tools](screenshots/tools.png) captures predate this layout.)

### Alarm backgrounds

Use **Settings → Alarm screen → Apply to** to choose a default or a named category. A personal alarm uses the category on the alarm. A calendar alarm follows the category of its calendar. Choose Use default to inherit the main background, including its photo. Switching a style keeps the stored image available until you choose Remove photo or remove its category. Renaming a category keeps the choice. Removing it keeps alarm times and removes only its private image and override.

The picker grants access to one image. A local copy stays in private storage on the phone, outside device and cloud backups. The image can be visible on a locked phone. Until the first unlock after a reboot, photo backgrounds show Dawn. [Category settings](screenshots/category-choices.png), [saved challenge](screenshots/category-alarm.png) and [live alarm](screenshots/live-math.png) use a synthetic green image so a device test can distinguish it from the red default and blue work images.

[Aurora](screenshots/aurora.png) and [Coast](screenshots/coast.png) have still thumbnails and a 24-second illustration loop. Only the illustration changes. Pause beside the clock, or turn off Animate backgrounds for every alarm in [Alarm screen](screenshots/motion.png). The loop stops during keyboard input, in Battery Saver, when Android removes animations and when the screen loses focus. Test movement and pause by sampling the image between the clock and the challenge on Android 9 and 16.

**Photo or GIF** accepts a still image, a short animated GIF or an animated WebP, which many sites save as a GIF. It plays by itself, also in Battery Saver and with Android’s animations turned off. Turn [Play this GIF](screenshots/gif-settings.png), under Preview full screen, off to keep that file still; adding the same file again plays it. Updating to 0.5.13 starts the GIFs that earlier versions kept still. Earlier versions saved an animated WebP as a still photo, so add that file again. Keyboard input pauses the motion. The same pause button works in the [preview](screenshots/gif-live.png) and a live alarm. Avoid clips with flashes. Using Replace or Remove never changes the original.

Still images use a copy up to 1,800 px on the long side. Animated GIFs and WebP files keep the local frame data without comments, text, camera details or application extensions. The importer limits files to 8 MiB, 1,440 px per side, 1.5 megapixels per frame, 180 frames and 108 million total canvas pixels. Frame durations range from 50 ms to 10 seconds. A rejected file keeps the previous selection intact.

### A personal time for one group alarm

In Alarms, expand an upcoming group alarm and choose [Adjust on this phone](screenshots/group-local-time.png). Preview the group time next to the local alert and press Apply on this phone. A new occurrence follows the group again. A change of start time for the same occurrence keeps the advance. Use group time or Use group reminder returns the occurrence to the shared setting.

The [local alert](screenshots/group-local-saved.png) works with the current server and older phones. The scheduled time appears as Personal time in the existing receipt after synchronization. The organizer sees each guest’s status. Guests see the organizer’s status and their own. A shared calendar keeps its original minute presets for the group. This phone can choose a different time down to the second. If a personal calendar already provides the same alert, adjust the original calendar occurrence to avoid a duplicate. Friend check-ins, snoozes and alarms already ringing stay coordinated with their existing flows.

### Alarm assistant

The assistant runs on the phone. On premium accounts with AI suggestions on, a request goes to the service instead: it can also draft a bubble reminder, answer a question about the app from the app’s own help, and open the page it is about. When someone asks what they have saved, the phone makes the list itself. Without a connection the phone’s own assistant still drafts alarms. Try “Mañana a las siete y media con 45 segundos de anticipación para trabajar” or “Tomorrow at half past seven with 45 seconds early for work”. It asks for AM or PM on an ambiguous spoken hour. A [draft](screenshots/smart-early.png) shows the ring time above the target. A follow-up such as “15 minutes earlier” moves the target and retains the advance. “On time” or “Sin anticipación” removes the advance. A draft uses your default challenge unless you ask for another one.

A [coincidence warning](screenshots/smart-overlap.png) compares the next alert with armed personal alarms down to the second. It includes later occurrences of a recurring alarm and respects a skipped date. It ignores the row under edit, test tones, calendars, groups and paused alarms. Change the time or keep both. Cancel leaves the existing alarm intact. Only Save in the editor can create the [new alarm](screenshots/smart-saved.png).

### Find an alarm after it rings

Open [Filter alarms](screenshots/find-name.png) to search by name. “cafe” finds “Café”. Check **Completed today** to see alarms answered on the current local day, including daily alarms that already show tomorrow’s time. Source and category narrow the same list. The search stays on the device and clears on a fresh launch. After a manual edit, only filters that would hide the saved alarm are cleared. For example, renaming “Café” to “Gym” drops the search for “cafe” and keeps **Completed today**.

If another alarm rings first, the [next time on this phone](screenshots/find-completed.png) stays visible above the results. Use the pencil to edit a repeating alarm, or **Edit & reuse** to schedule a finished one-time alarm again. **Show all** clears the filters and keeps your choice of view and order. An older build may have no completion time on record. Search by name alone in that case.

### Personal alarm editor

Tap **+** in Alarms, or open a personal alarm and tap **Edit**. [Change time](screenshots/editor-clock.png) opens Android’s clock. The hands follow the selected time. **Next** shows the first actual ring after the repeat days, early alert and any skipped date are applied. Select **Custom** and one or more days to choose your own repeat schedule.

Open [Ring early](screenshots/advance-picker.png) to see the date and exact ring time while editing hours, minutes and seconds. The preview follows the selected repeat days and any skipped occurrence. If the time passes with the dialog open, a repeating draft moves to its next occurrence. **Apply** updates the draft. **Save** schedules it. Closing the editor leaves the previous alarm intact.

An individual calendar event and a group occurrence also preview the proposed time. A calendar event falls back to the event start if its early time has passed. A group member choosing a custom time sees a warning if it is already past.

Below the time, set an optional name and category. Choose a [challenge](screenshots/editor-challenges.png), a sound and what happens **After the alarm**. A change only takes effect after **Save** succeeds. The draft survives rotation. A failed save keeps the edits on screen for a retry.

On a narrow screen at [200% text](screenshots/editor-es-large.png), the dial gives way to the digital time and choices stack vertically. [The keyboard](screenshots/editor-keyboard-large.png) leaves the active input and both actions in view. **Done** closes the keyboard and returns to the draft.

### Settings → Tips

In 0.5.10, select a topic or **All** to browse illustrated cards, examples and direct actions. Back from a Settings detail returns to Tips. A tab action changes destination. Keep this page available even if the person turns off occasional tips.

### Occasional tips

After setup and the Alarms guide, the fourth eligible launcher opening may show a [quick tip](screenshots/opening-tip.png). Visits must be at least three hours apart. Wait at least seven days between tips. Keep the counter, two timestamps and next topic on this device. Skip notification links, history restores, blocked alerts, muted alarms, sound tests, snoozes and alarms due within 20 minutes. The tip yields to a live alarm immediately.

The action opens a local feature. It never requests a permission, signs in or saves an alarm. Choose Not now to close the tip or Turn off tips to stop future ones. Settings → Occasional tips turns them back on. Test the dialog after rotation and at large text sizes.

### Type and contact

[Manrope](https://fonts.google.com/specimen/Manrope) is bundled in the APK with its [SIL Open Font License](../app/src/main/assets/manrope-license.txt). The variable font supplies every weight we use on the first launch offline. Alarm times request tabular figures. Codes keep a monospace face and expose individual characters for screen readers. The Google button retains Google Sans.

The home header switches to two rows when text or available width would crowd the privacy link. About & privacy shows the developer, a copy action for the public support address, and offline policies and font licenses. Check English and Spanish on a narrow screen, with dark mode and large text.

## State and boundaries

The Android alarm notification is the shared entry point for a locked or sleeping device. With an unlocked screen, the foreground app observes ringing alarms on resume and opens a single challenge. While another app is open, Android normally displays a generic **Open challenge** alert without the calendar title. Play, Demo and Debug can all opt in to **Open over other apps**. Calls stay in front unless the separate option to cover calls is enabled. It needs both the in-app switch and Android access. The app checks access, screen state, notifications and audio mode again when the alarm arrives. Leaving the challenge keeps the alert available and ends a typing pause. For ordinary alarms a periodic refresh cannot repeatedly reopen the screen.

**Upgrade from 0.5.9 or earlier (PR #24 redo).** On the first eligible read after updating to 0.5.10, preserve any saved choice. If none exists, restore on only with completed setup, existing Android access and no bubbles showing on the phone screen. Fresh installs stay off until chosen. Continue preserves an existing choice. When Android access is granted but the switch is off, point to the switch.

**Strict accountability.** A personal edit lock prevents last-minute changes, pausing, skipping and deletion. A strict ring hides snooze and can reopen when minimized. A detected bypass places a seven-day notice on Home. In a two-adult check-in (protocol 1), agree on an interval up to 24 hours and a response window of 1–60 minutes strictly shorter than the interval. Once due, the partner can send the one-time code or confirm availability to restart the interval; the partner can also cancel at any time while active. Cancellation by the partner, a missed window or the 72-hour cap releases the requester without penalty.

**Device options.** Play offers copyable ADB / Wireless Debugging commands for Doze and app-ops. Only Demo and Debug offer the disclosed, opt-in Accessibility Guard and native Device-Owner Lock Task mode. Device ownership requires separate provisioning and survives reboot. Keep lock-screen and emergency access available.

**Sound & snooze.** For alarms and previews, Default follows Android and Speaker requests the phone speaker. Both use alarm volume. Bluetooth uses media volume and falls back to the phone speaker at alarm volume if unavailable, muted at startup or disconnected.

**Local profiles.** Account and friend display names, avatars and cropped pictures stay on the device. A person can encrypt a note or profile card with a shared secret and send the `AMPRIV1:` text through another app. No profile or message content goes into Alarmoment’s server database.

MainActivity routes external actions and takes a fresh DeviceStatus snapshot on return. SetupPolicy selects the missing alarm steps. SetupAccess holds the explanation paired with its Android action. Setup renders the current step with saved navigation history. The only durable first-run decision is dismissal. Permission flags belong to Android. Closing the program during a first run may restart the guide, and granted steps are rechecked. Settings uses the same access checks. The bottom bar and rail share the Destination list.

Room stores local schedules. The scheduling worker serializes writes, selects the first 128 eligible alarms and promotes waiting rows when a slot opens. Failed reads preserve the last schedule. The main time reflects ARMED only. A failed or queued row never gets a confirmed countdown. A late calendar lead can move the ring to the event start. Before connecting a calendar or changing timing, preview event starts, actual ring times, additions, changes, removals and exclusions. Read again on confirmation. If the proposal changed, show the revised preview and ask again. A failed or incomplete read leaves the previous rule and alarms intact. A cancellation writes nothing. A failed editor save keeps the draft.

Local alarms and practice require no internet. Personal calendar names and event titles stay on the device unless the user explicitly shares supported details. Show Scheduled on both only when online with a joined group and two current Android confirmations for the same event, revision and future ring time. Identify a pending phone and show the last known schedule when offline. Preserve a draft if the reply is lost. Check the previous operation before trying again, and ask for a new review if the revision changed. Without an available service, explain the limitation before signup and retain personal functions. Credentials, real account data and production calendars stay out of screenshots and test logs.

## Alternatives considered

| Approach | Advantage | Reason for the decision |
| --- | --- | --- |
| Keep setup cards above or below the next alarm | Easy to find after denial | Cards compete with the next time and repeatedly distract people who choose personal alarms. Use a settings entry and targeted scheduling errors. |
| Require all permissions before showing Alarms | Fewer partially configured users | This would block silent practice and request unrelated calendar access. Allow skipping and verify each result. |
| Launch every Android permission in a sequence | Fewer taps | Returning from special system settings is asynchronous. A denial could be mistaken for a grant, and a prompt could appear without context. Pair each action with an explanation. |
| Play a short sound inside setup | Immediate feedback | This cannot test lock-screen delivery. Offer a cancellable real alarm and a separate silent challenge. |
| Add a permanent fifth challenge destination | One tap to practice | Small screens lose space for translated labels. Offer practice on empty Alarms, saved alarms and in Settings. |

## Failure cases and acceptance

Android CI shares the offline APKs from `build-apks` across its emulator parts. [check-emulator-shards.py](../scripts/check-emulator-shards.py) checks instrumented `@Test` coverage and rejects stale exceptions. Follow [verification](verification.md) for device and hosted checks. Before deploying the matching service, apply outstanding migrations in order through [003-accountability.sql](../server/migrations/003-accountability.sql).

- On a blank profile decline or skip all access, recreate the activity, leave setup and reopen it from Settings. Check that no permission was silently requested, no alarm was saved and no routine permission card appears on Home.
- Delay the first read on a phone with an existing alarm. Verify that neither Welcome nor an empty schedule appears. Fail the read, choose Try again, and verify that the original alarm returns with its time and state intact. Repeat with an empty profile and check the next clean launch.
- Reopen the guide separately from Settings and Groups. Check Back on Welcome, Exit setup midway, and Back to settings or Back to groups at the summary. Verify the original destination each time.
- Grant exact alarm access and leave calendar access off. Create a personal alarm at least ten minutes ahead. Verify that Android registered it and that denied permissions still appear off.
- Record the personal alarm’s time and identifier. Start Test in 2 minutes. Verify the test becomes Android’s next alarm, cancel it and check that the original personal alarm is next again with the same time and identifier.
- Start a test, lock the offline emulator and end the app process without force-stopping it. Observe one alarm audio stream, stop it by solving the phrase, verify silence and leave hearing unanswered. Test failure to start the playback service separately. A blocked backup channel or Do Not Disturb may prevent sound.
- Start with 128 eligible future alarms. Tap the test action twice. Verify at most one test row and at most 128 scheduled entries. Check the earliest eligible times, cancel the test and verify the displaced alarm returns. Repeat with registration denied and with exact access revoked mid-test. Check that no failed test shows a confirmed time and that cancellation leaves no pending test.
- Interrupt a calendar read, move an event, cancel a timing edit, and reopen an old notification. Check that existing alarms survive failed reads, that moves preserve identity and that a receipt retrieves the current time. For an 08:00 event with 15 minutes of notice, verify 07:45 only after Android accepts it. Open the preview before 07:45, then confirm after 07:45 but before 08:00. When the ring time changes to 08:00, show it and wait for a new confirmation. Test a moved event, a removed event and a failed re-read for both a new rule and an edit.
- Check the five labels, badge and Back behavior on a narrow screen, a tablet layout, Spanish at 200 percent text, dark mode and reduced motion. Verify no cropped primary action or forced waiting. Check Welcome below 420 dp of usable height and select all five rail destinations at 720 dp or wider with text at 200%. Fold and unfold the display. Verify that the chosen page stays selected and that keyboard and screen-reader focus can reach both welcome actions.
- Disconnect the second phone, change the time on the first, and replay the old receipt in a test fixture. Keep the second phone pending until the current time and revision match on both devices. Simulate a lost save reply, reconnect and verify that exactly one change was applied.
- Before distribution, verify with actual Android hardware under lock, reboot and power restrictions. A powered-off or force-stopped phone cannot deliver an alarm. Confirm real calendar sync and group delivery on separate phones against the deployed service. Keep device, provider and Play review evidence separate.
