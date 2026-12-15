# Alarmoment for Android · First run and navigation

## Why change the journey

A first-time user needs to set one dependable alarm. Beta 10 mixed permission requests, calendar setup, practice and status on the alarm list. A person with a single wake-up time had to work out which steps mattered. A saved record could also look like a confirmed alarm before Android accepted it.

The design should let someone set a personal alarm without an account or calendar, tell whether Android scheduled it, and check sound with the screen locked. A calendar user should see the actual ring time before connecting. The same controls should remain available after setup, including if a system setting changes.

This specification covers the Android client built from Beta 10, including its transitions to Android settings. It excludes iPhone changes, account provisioning, billing, and distribution decisions. A passing device test cannot establish whether a person heard a sound or whether a store will approve a listing.

## The journey

1. **Welcome.** On a new phone the hands turn into a check and the sun rises. Both actions are available immediately. Set up alarms begins the guide. Skip for now and Back go to Alarms. Reopening the app keeps this choice. Settings → Alarm setup → Run setup guide starts another check.
2. **Alarm permissions.** Explain each unmet need in order. Alarms & reminders controls precise scheduling. Notifications allow alarm alerts, confirmations and a backup tone. Full-screen notifications let the challenge appear over the lock screen. Only the corresponding tap may launch a system dialog or settings screen. Android versions before 12 need no exact-alarm toggle, before 13 use system notification settings and before 14 need no full-screen toggle.
3. **Control remains with the user.** Re-read system state after a return. Advance on a grant. After a denial, explain what remains off and offer a retry or skip. If reminders or backup sound are muted at the channel level, take the user to that channel. Back revisits a previous step. Close leaves setup and preserves grants. Rotation restores the current step. No countdown or required network call delays entry.
4. **Check.** Summarize what is on, highlight missing access and zero alarm volume, and offer a review. A person can run a two-minute test only with exact access. Register one real phrase alarm with a stable test ID, show confirmed time and lock instructions, and keep cancellation available. Confirm hearing only from a Yes response after the test ends. No response leaves hearing unknown. Silent practice never writes an alarm.
5. **Choose a path.** Set a personal alarm opens the editor directly. Use my calendar explains the data read on the phone, background checks, and optional sharing before requesting read-only access. Denying it leaves the personal path available. Calendar access alone selects no calendars and creates no alarm. Go to alarms leaves the guide.
6. **Returning users.** Existing alarms or calendar sources take precedence over onboarding. Ringing takes priority over every page. A schedule notification opens current rows by ID, including changes or removals. Group and bubble notifications open the matching section. Opening a receipt cannot schedule or restore an alarm.

## Where things belong

| Destination | Primary task | Recovery and secondary tasks |
| --- | --- | --- |
| Alarms | View the earliest confirmed time, create and edit personal alarms, expand upcoming entries | Show earlier unconfirmed alarms with reasons, practice a saved challenge, cancel a running test or answer its hearing question |
| Calendars | Choose a synced calendar, preview additions and removals, confirm the rule | Check an event against the selected calendar and title rule, verify Android's acceptance, handle late sync and choose events manually |
| Groups | Check the configured service before requesting account details, then manage invitations, shared times and friend check-ins | Reveal a count on the Groups tab and rail. Review an uncertain save against the service before sending it again. Offer blocking, reporting and account deletion |
| Settings | Reopen setup, change sound and snooze, customize the ringing screen, or practice challenges | Manage reminders, language where Android supports it, privacy and group terms. Each detail returns to Settings, then Back goes to Alarms |

The four visible names stay with their icons. Narrow screens and large type get two rows. Wide screens use a navigation rail. English and Spanish follow the same paths. A heading, status text and an action accompany meaningful icons. The animations are finite and follow the system motion scale.

## State and boundaries

MainActivity routes external actions and takes a fresh DeviceStatus snapshot on return. SetupPolicy selects the missing alarm steps. SetupAccess holds the explanation paired with its Android action. Setup renders the current step with saved navigation history. The only durable first-run decision is dismissal. Permission flags belong to Android. Closing the program during a first run may restart the guide, and granted steps are rechecked. Settings uses the same access checks. The bottom bar and rail share the Destination list.

Room stores local schedules. The scheduling worker serializes writes, selects the first 128 eligible alarms and promotes waiting rows when a slot opens. Failed reads preserve the last schedule. The main time reflects ARMED only. A failed or queued row never gets a confirmed countdown. A late calendar lead can move the ring to the event start. Preview and confirmation re-read the current events before committing a rule. A cancellation writes nothing. A failed editor save keeps the draft.

Local alarms and practice require no internet. Personal calendar names and event titles stay on the device unless the user explicitly shares supported details. A shared alarm requires the remote service and each phone must confirm its own schedule. Without an available service, explain the limitation before signup and retain personal functions. Credentials, real account data and production calendars stay out of screenshots and test logs.

## Alternatives considered

| Approach | Advantage | Reason for the decision |
| --- | --- | --- |
| Keep setup cards above or below the next alarm | Easy to find after denial | Cards compete with the next time and repeatedly distract people who choose personal alarms. Use a settings entry and targeted scheduling errors. |
| Require all permissions before showing Alarms | Fewer partially configured users | This would block silent practice and request unrelated calendar access. Allow skipping and verify each result. |
| Launch every Android permission in a sequence | Fewer taps | Returning from special system settings is asynchronous. A denial could be mistaken for a grant, and a prompt could appear without context. Pair each action with an explanation. |
| Play a short sound inside setup | Immediate feedback | This cannot test lock-screen delivery. Offer a cancellable real alarm and a separate silent challenge. |
| Add a permanent fifth challenge destination | One tap to practice | Small screens lose space for translated labels. Offer practice on empty Alarms, saved alarms and in Settings. |

## Failure cases and acceptance

- On a blank profile decline or skip all access, recreate the activity, leave setup and reopen it from Settings. Check that no permission was silently requested, no alarm was saved and no routine permission card appears on Home.
- Grant only exact alarms, then finish the personal path with calendar access denied. Check registration in Android, cancel the test and verify the previous alarm clock is restored. A denied permission must never appear as on.
- Start a test, lock the offline emulator and end the app process without force-stopping it. Observe one alarm audio stream, stop it by solving the phrase, verify silence and leave hearing unanswered. Test failure to start the playback service separately. A blocked backup channel or Do Not Disturb may prevent sound.
- Interrupt a calendar read, move an event, cancel a timing edit, and reopen an old notification. Check that existing alarms survive failed reads, that moves preserve identity and that a receipt retrieves the current time. For an 08:00 event with 15 minutes of notice, verify 07:45 only after Android accepts it.
- Check the four labels, badge and Back behavior on a narrow screen, a tablet layout, Spanish at 200 percent text, dark mode and reduced motion. Verify no cropped primary action or forced waiting.
- Before distribution, verify with actual Android hardware under lock, reboot and power restrictions. A powered-off or force-stopped phone cannot deliver an alarm. Confirm real calendar sync and group delivery on separate phones against the deployed service. Keep device, provider and Play review evidence separate.
