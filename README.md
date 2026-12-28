# Alarmoment

Set an alarm, follow several calendars or wake up together. Try the challenge in silence before you go to bed. Personal alarms run offline on Android 9 and later.

<table>
<tr><td width="33%"><img src="docs/screenshots/alarm.png" alt="A daily 7 AM alarm confirmed by Android"></td><td width="33%"><img src="docs/screenshots/tools.png" alt="Tools with illustrated shortcuts and the language selector"></td><td width="33%"><img src="docs/screenshots/memory.png" alt="Find the matching pairs of red pandas and capybaras"></td></tr>
<tr><td>Check the next alarm</td><td>Choose a tool</td><td>Practice a challenge</td></tr>
</table>

[Android preview 0.5.16](https://github.com/Shigakuresama/Alarmoment/releases/tag/v0.5.16-preview.2701) · [Changes in 0.5.19](docs/releases/0.5.19-alarmoment.md) · [Help](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/) · [Ayuda](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/es/) · [Privacy](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/privacy) · [Delete an account](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/delete-account)

These screens use fictional data. The preview can update the previous signed Alarmoment preview. It installs alongside Bridge Alarm and the Play app. Each app keeps separate alarms. Check the other installation before setting the same wake-up twice. To participate in closed testing, join and install through Google Play.

### Join the closed Android test

This test is for invited adults with a Google Play account in **Argentina, Colombia, the United States or Venezuela**.

1. [Join the test](https://play.google.com/apps/testing/com.alarmoment.myapp) in your browser with the invited account. If Play says you're a tester, go straight to step 2.
2. [Install or update Alarmoment](https://play.google.com/store/apps/details?id=com.alarmoment.myapp) with the same account in Play Store. Check **Settings → About & privacy** for the installed version.

Share the first link with invited testers. If a chat browser shows a network error, open it in Chrome and check the account in both Chrome and Play Store.

[Instrucciones en español](docs/releases/0.5.3-alarmoment.md#prueba-cerrada-de-android)

### Android changes for 0.5.19

See the [0.5.19 guide in English and Spanish](docs/releases/0.5.19-alarmoment.md) for full details.

- **Spotify on speaker with Bluetooth (optional routine bridge)**: under **Settings → Sound & snooze → Alarm output**, Alarmoment can send a silent `Alarmoment Speaker` notification and wait up to 3 seconds for Bluetooth to turn off before opening Spotify (falling back to the backup sound using your chosen alarm output if Bluetooth stays active), and optionally send `Alarmoment Bluetooth` once the alarm completes and Spotify stops.
- **Ready-to-import Samsung `.rtn` routines + alternatives for other Android phones**: bundles `Alarmoment-Speaker.rtn` and `Alarmoment-Bluetooth.rtn` explicitly labeled for **Samsung Modes and Routines** only, alongside Samsung's **Separate app sound** option, **Tasker / MacroDroid** setup instructions, and manual alternatives.
- **Clearer Spotify fallback notice**: **Sounds → Spotify** explains why the backup sound rang instead when Android routed media to Bluetooth or headphones.

### Android changes for 0.5.18

See the [0.5.18 guide in English and Spanish](docs/releases/0.5.18-alarmoment.md) for full details.

- **Spotify stays stopped after completing the last ringing alarm**: requests permanent audio focus while the alarm screen is still visible, sends a direct media pause command when clearing a transient pause or if a player stays active, and keeps delayed post-release pauses scoped to Spotify. If another alarm is already ringing with the same Spotify links, playback can continue for that alarm.
- **Embedded Spotify previews in Sounds → Spotify**: valid links turn into Spotify's embedded preview player when online (with open and remove buttons, plus **Enter link manually**), and show a compact offline card with **Retry** when disconnected.

### Android changes for 0.5.17

See the [0.5.17 guide in English and Spanish](docs/releases/0.5.17-alarmoment.md) for full details.

- **Spotify opens more reliably as an alarm sound**: checks active media outputs on Android 13+, launches from the visible alarm screen with explicit package queries and a web-link fallback inside Spotify, releases alarm audio focus first, unmutes media volume when raising it, presses Play before returning to the challenge, accepts regional links, and recognizes Alarms-only Do Not Disturb.
- **Clear fallback reasons**: **Sounds → Spotify** now tells you why the backup sound had to ring (headphones or Bluetooth routing, Do Not Disturb, muted Bluetooth media volume, **Open over other apps** off while unlocked, lock screen, recent restart, active call, or launch failure).

### Android changes for 0.5.16

See the [0.5.16 guide in English and Spanish](docs/releases/0.5.16-alarmoment.md) for full details.

- **You stay signed in** while your phone keeps connecting. A notification says when a sign-in ends, or when a group or one of its alarms is gone.
- **Group news arrives on its own** through Firebase Cloud Messaging. A message says only that something changed. Phones without Google Play services look every three hours.
- **Phones stay quiet**: they contact the service when they have something to tell, and about once a day.
- **Windows with a text box** stay above the keyboard, and signing in no longer repeats old group news.

### Android changes for 0.5.15

See the [0.5.15 guide in English and Spanish](docs/releases/0.5.15-alarmoment.md) for full details.

- **Spotify is an alarm sound**: paste links of songs, playlists or podcasts. If Spotify stays silent, the backup sound rings. Links saved for after an alarm move to its sound.
- **Letters turn green or red** while a phrase or a code is copied.
- **The alarm screen shows the alarm's name.** A switch hides it on a locked phone.
- **Categories** can be created at the top of Calendars and can hold personal alarms without any calendar.
- **The assistant** answers questions about the app, lists saved alarms and reminders, and drafts bubble reminders, on premium accounts with AI suggestions on.
- **Customize** in a bubble reminder is a large button that lists what can be changed.

### Android changes for 0.5.14

See the [0.5.14 guide in English and Spanish](docs/releases/0.5.14-alarmoment.md) for full details.

- **A new look for Home**: the next alarm shows its own background, cards show the challenge and what an alarm follows, categories can be dragged into order and **Recent** folds away.
- **Do something after an alarm**: open Spotify, an app or a website, say the time, use the flashlight, set the media volume or start a phone routine.
- **Bubble reminders** have eight shapes, diagonal paths and a light that brightens them every few seconds, plus a **Bubbles today** widget.
- **Settings → Appearance** for light or dark, **emoji** as category pictures and calendars in their Google Calendar color.
- **?** on every page, with examples and tips. **Simple dismiss** is the default challenge.
- **AI phrasing** is one option with real examples, on premium accounts that turn it on.

### Android changes for 0.5.13

See the [0.5.13 guide in English and Spanish](docs/releases/0.5.13-alarmoment.md) for full details.

- **GIFs move**, including those added before the update, in Battery Saver and with Android's animations off. Animated WebP pictures play too.
- **New AI phrase every ring** for alarms and calendar events with smart phrases, on premium accounts that turn it on.
- **Premium badge** in the account section.

### Android changes for 0.5.12

See the [0.5.12 guide in English and Spanish](docs/releases/0.5.12-alarmoment.md) for full details.

- **Birthday alarms from your contacts**, off until you turn them on under **Calendars → Birthday alarms**. Names and birthdays stay on the phone.
- **Built-in assistant** keeps alarm titles, and "every 8 hours" drafts one daily alarm per time.
- **Compact cards with icons**, the earlier toolbar icons, a full category color picker and more category icons.
- **Fixes** for new GIFs on the full-screen alarm and for time-zone changes during a ringing repeat.
- **AI suggestions** for premium accounts only. Premium can't be bought yet.

### Android changes for 0.5.11

See the [0.5.11 guide in English and Spanish](docs/releases/0.5.11-alarmoment.md) for full details.

- **Daily and hourly repeating alarms** for personal and calendar-linked alarms (count, end date, indefinite, or every day of a multi-day event), synced cleanly with calendar edits, plus optional **Quiet hours for hourly alarms** that leave regular, daily, and calendar alarms ringing.
- **Simple dismiss** (hold to stop) selectable per alarm or calendar rule, excluded from Random, default, strict locks, and friend/group alarms.
- **Shared on-device media library** for reusable photos, GIFs, and custom sounds with a per-GIF playback switch, in-use delete warnings, and custom sections ordered below defaults.
- **Birthdays discovery** (**Can't find Birthdays?** help with counts-only diagnostics) and individual all-day picks beyond 45 days.
- **UI stability and reliability updates**: fixed-position sound and snooze controls (**System / Sistema**, **Posponer**), unified **Ring early**, confirm-before-delete, duplicate-as-draft, dated receipts, Home sound-readiness checklist, private missed-alarm ledger, and Room schema 14 (additive from 13).

### Android changes for 0.5.10

Check **Settings → About & privacy** for your installed version. See the [0.5.10 guide in English and Spanish](docs/releases/0.5.10-alarmoment.md).

- **Prevent last-minute edits** locks a personal alarm against changes, pauses, skips and deletion. Strict accountability also hides snooze. A detected bypass shows a seven-day notice on Home.
- **Strict friend check-ins** let two adults agree on a response schedule. Your partner can send a one-time code or confirm they’re still available. A missed response, partner cancellation or the 72-hour limit releases you without penalty.
- **Settings → Sound & snooze** lets alarms and previews follow Android, use the phone speaker or use Bluetooth. Bluetooth uses media volume. If the connection drops, the app falls back to the speaker at alarm volume. Test both volumes before relying on it.
- **Profiles and private cards** keep names and pictures on your phone. Share an encrypted note or profile card (`AMPRIV1:`) through a messaging app you choose. Alarmoment stores none of that content in its server database.
- **Settings → Tips** now groups illustrated examples by topic and links straight to each tool.
- **All-day calendar events** (off by default, Room schema 13) let each calendar ring all-day events at a chosen local time (default 9:00 AM), firing once on day 1 for multi-day events and staying out of shared feeds.
- **Open over other apps** stays on for eligible upgrades with setup complete, Android access already granted, no saved choice and no on-screen bubbles. Saved choices always win. New installs start off.

Play offers optional ADB or Wireless Debugging commands for alarm reliability. Only the standalone Demo and Debug builds offer the optional Accessibility Guard and native Device-Owner Lock Task mode. See the [Android workflow](docs/Android-workflow.md#state-and-boundaries) for the upgrade and device rules.

### Earlier changes in Android build 15

Calendar alarms can ask you to type the event title or calendar name. Expand an existing alarm and choose **Use event titles** to preview the change. **Settings → Alarm setup** checks lock screen access. When Android displays an alert, tap **Open challenge**.

Tap a category heading to collapse a long list. Keep the count and next time in view, or open all categories again with a single tap. Each reminder now has its own text opacity and animation speed. See the [illustrated guide in English](docs/releases/0.5.4-alarmoment.md#english) or [la guía en español](docs/releases/0.5.4-alarmoment.md#español). Check your installed build in **Settings → About & privacy**. Play availability depends on the closed test rollout.

## Set your first alarm

1. Tap **Set up alarms** and follow the Android prompts. In **Do Not Disturb**, allow alarms in the sound filters for any modes you use at night. Return to **Settings → Alarm setup** whenever you need to check access.
2. Tap **Test in 15 seconds** and lock the screen right away. Listen for the alarm and type the phrase. **Test in 2 minutes** checks that it also rings once the screen is asleep. Answer the hearing question on your phone. Check volume, battery restrictions and notification channels before relying on the alarm. A powered-off or force-stopped phone cannot ring.
3. Tap **+** to choose a time. For a suggestion, tap the sparkle button beside **+** (Alarm assistant) and type “Tomorrow at 7:30 am with memory” or “Mañana a las 7:30 con memoria”. Review the draft and save it. One request can also make several alarms, for example “Weekdays 6:00 with math, 6:15 with QR and 6:30 with memory”; review the list and tap **Create 3 alarms**. Look for **Scheduled on this phone**.
4. Open the **Bubbles** tab for floating reminders. **Settings** holds sound, challenges, the full-screen photo, the assistant, backup and language. Each quick guide can be skipped and replayed from **Settings → Tutorials**. The device language selects English or Spanish by default. You can also choose either language manually.

## Find a daily alarm you already stopped

A repeating alarm you stopped today stays in the list at its next time, marked **Stopped today · Next: …**. Tap the pencil to edit it. You can also use **Filter alarms → Completed today** or search by name. In build 13, expand the upcoming row first. **Ring early** lets you enter hours, minutes and seconds and check the next ring time before saving.

Switch between cards and compact rows, group them by category and sort by next ring time or name. Calendar alarms grouped by event are in **Calendars → By event**. The filter only changes what you see. In **Settings → Alarm screen**, assign a background to one category or keep the default for all alarms.

## Choose your calendars

On **Calendars**, connect each calendar synced to Android and give it a rule. Use **Manage calendars** to hide calendars from the list and Agenda. Hidden calendars keep ringing. **Hidden** lets you show them again. Disconnecting removes the rule and its alarms. Alarmoment never edits events. Adding an account to Android and signing in to Alarmoment are separate choices.

Try asking Gemini to create “Focus Walk” in your Studio calendar for tomorrow at 8 AM. In **Settings → Tutorials → Test a Gemini request** (an optional voice-assistant check), check the calendar, title and confirmed time. With a 15-minute warning, the alarm is at 7:45. If sync finishes between 7:45 and 8:00, the alarm can fall back to 8:00. The built-in alarm assistant works locally and needs no external AI key. Premium accounts can also turn on [optional AI suggestions](server/README.md#premium-ai).

## Share an alarm or back up your settings

Alarmoment is designed for ages 13+. People under 18 and anyone who skips the on-device age question keep personal alarms, local calendar rules and practice. Groups, accounts, backups and friend codes are adult tools. Turn off Groups before lending a signed-in phone to a child.

- **Sign in.** Adults can create an Alarmoment username with a password or use Google in the connected beta. Google sign-in is in testing. Use a separate account and phone for each person.
- **Alarm groups.** Choose **New group**, enter a username and tap **Add another person** for each additional guest. Review up to nine guests. Only the organizer sees the whole list and manages a larger group’s alarms. Each guest accepts separately. Check how many phones scheduled the same time. Everyone snoozes or stops independently.
- **Two-person groups.** Use a separate pair to share selected calendar times or request a friend check-in. Only the requesting phone rings for a check-in. The helper accepts in advance and supplies a single-use six-digit code when due.
- **Manual backups.** Under **Settings → Cloud backup**, save an encrypted copy of personal alarms and reminders to your account or to a file. Keep the passphrase. It cannot be recovered. Review the restored items and turn them on when ready. Your calendars, groups, imported sounds and photos stay out of the copy.

This Android revision builds on [Beta 10](docs/releases/0.5.0-beta10.md). The iPhone source pilot remains separate. Builds without an HTTPS service still support the personal tools.

For contributors, `./scripts/qa.py` runs the checks that a change needs on this computer. Android CI builds the offline APKs once in `build-apks` and shares them across its emulator parts. Run `python3 scripts/check-emulator-shards.py --list` to check instrumented `@Test` coverage and see each part.

[Contribute](CONTRIBUTING.md) · [Test](docs/verification.md) · [Android workflow](docs/Android-workflow.md) · [Hosting and Google](server/README.md) · [Play checklist](docs/play-release.md) · [Review coverage](docs/review-status.md)

Use the **Missed alarm** issue form to report a problem. Keep names, personal calendar details, login information, phrases and codes private.
