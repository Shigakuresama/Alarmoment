---
name: alarmoment-product-rules
description: Use before changing Alarmoment's UI copy, onboarding, permissions, alarm display (full screen / over other apps), challenges, bubble reminders, calendar handling or saved settings, and when reporting results to the owner. Lists the behaviors the owner asked for and the invariants that must not regress.
---

# Product rules and owner preferences

## Working with the owner

- The owner is not a developer, and is often remote with no way to click on the Mac. Do everything yourself, including emulator, browser, GitHub and Play Console work. Never ask them to drag files or tap through dialogs on the computer.
- "Think before you act. Verify before you act." Investigate and reproduce before fixing, and confirm the fix on an emulator before claiming it works.
- Report in plain language: lead with what changes for the person using the app. Say what was **not** tested (physical phones, Samsung, audible sound).
- Merging, releasing and Play submission are approved per version (`alarmoment-pr-workflow`).
- Ask when a request is ambiguous only if it changes what you build. Otherwise state your assumption and go on.

## Always

- **English and Spanish together:** every user-visible string goes through `tr("English", "Español")`. Release notes and docs have both languages. Test Spanish layouts, including at 200% font size.
- **Fictitious data** in tests, screenshots and videos (for example "Bring the water" or a "Studio" calendar). No real names, calendars or accounts.
- **Settings survive updates:** never reset a saved choice on upgrade or when Android access changes. Keep Room migrations and schemas, and test upgrade paths (`BetaUpgradeTest`).
- Testing is silent (see `alarmoment-emulator-qa`).

## Look and help (0.5.14)

- **No pill or chip buttons and no stock icons.** The owner has asked for this more than once. Use `MainButton`, `SoftButton`, `PlainButton`, `Choices` and `ChoiceTile`, `FoldButton` for options that start folded (0.5.15: it lists what is inside, because a bare title was easy to miss), and pictures from `Artwork`. Material icons stay only for small standard controls, such as back, close, expand, play, send and show password.
- **A "?" explains every page**, both editors and an open group, with examples and tips. A new page needs its own help in `PageHelpContent.kt`, and a new editor in `EditorHelp.kt`. The AI assistant answers from the same texts: after changing help, tips or tutorials run `python3 scripts/app-guide.py`. The quick checks fail until you do. Name buttons exactly as the screen does.
- **A window with a text field is a `TypingDialog` (0.5.16).** It keeps the buttons above the keyboard. Its own height never changes: a window that grew with the keyboard could stop with its buttons still covered.
- The next alarm on Home uses the background it will ring with, so its text must stay readable on any picture.
- **Settings → Appearance** has phone setting, light and dark. Check new screens in both. Widgets follow the phone.
- Premium stands out in gold, but what makes an alarm work is never behind it.

## Alarms opening full screen

- The owner wants the alarm to take over the screen like Alarmy or Samsung's clock, not just post a notification.
- **Locked or asleep:** the full-screen notification (`USE_FULL_SCREEN_INTENT`) opens the challenge.
- **Unlocked, using another app:** the challenge opens over that app only when **all** of these hold:
  - **Open over other apps** is on (`AlarmDisplay.PREFERENCE`), and
  - Android allows **Display over other apps** (`SYSTEM_ALERT_WINDOW`), and
  - the phone is unlocked and interactive, notifications and the alarm channel are on, and no call is active unless the person separately opted into opening during calls.
- **Full-screen notification access is not required for this.** Play installs on Android 14+ often lack it; requiring it was the 0.5.7 bug.
- **New installs start off.** Granting Display over other apps for bubble reminders must never turn on the alarm takeover. An explicit "off" ("Notifications only", "Keep off") survives later grants.
- **0.5.10 upgrade (PR #24 redo).** Preserve explicit choices. On an in-place update from 0.5.9 or earlier, settle an unset choice to on only with setup complete, Android access already granted and no on-screen bubble reminders. Defer the decision until credential storage is readable. Continue must preserve on. With access granted but the switch off, explain the switch.
- First-run setup has an **Over your other apps** page that explains the shared permission, with two independent switches (alarms, bubble reminders), both starting off. Turning one on must never turn the other on.
- The takeover launch uses `FLAG_ACTIVITY_NO_USER_ACTION`, so a video app does not float a picture-in-picture window over the challenge.
- Settings → Alarm setup shows Android's real state; never show "on" while Android has it off.

## Ringing and challenges

- With **Pause sound during challenges**, the alarm goes quiet the moment the answer box is tapped or focused, before any letter is typed. Leaving the challenge brings the sound back.
- The challenge types are code, phrase, math, combo, random, photo, QR and memory. Calendar-based phrases relate to the event or calendar name.
- **GIFs always move (0.5.13).** A GIF or animated WebP someone added plays on the alarm, in the preview and in the selected tile, also in Battery Saver and with Android's animations off. Only **Play this GIF**, **Animate backgrounds**, the pause button and an open keyboard hold it still. Aurora and Coast follow Battery Saver and Android's setting.
- **Simple dismiss is the default challenge (0.5.14)**, also for the assistant and new calendars. Someone who starred another one keeps it.
- **AI phrasing (0.5.14, premium).** One option, with a different phrase each ring that names what the alarm is for. Never call it smart or show a phrase that would fit any alarm. Its examples come from the person's own next events or the alarm's name. It has its own switch and consent because titles are sent without a tap. An alarm never waits for the network: phrases wait on the phone, and its own suggestions are the fallback. The phrase on screen is the one that will ring.
- **What the AI may read.** Every title goes through `PhraseNeeds.topic` or `TitleWords.mayHoldCode` first: one that may hold a code or password stays on the phone. Groups, friends and contact birthdays are never sent.
- **The AI assistant (0.5.15, premium)** drafts alarms and bubble reminders and answers questions. It never acts on its own: a draft is saved only with its button. It answers from the app's help, and says so when the help doesn't cover something. Saved alarms and reminders are listed by the phone and never sent. Without AI the built-in assistant stays as it was. The server must keep answering the version that testers have, so deploy it before the app.
- **Copied letters light up (0.5.15).** In phrases and codes, green for right, red and underlined for wrong. Never for math, which would give the answer away.
- **The alarm screen says the alarm's name (0.5.15)**, under the time. **Show the name on a locked phone** is on by default. Off, the name waits until the phone is unlocked. A locked phone never shows a name that may hold a code, or one whose phrase is Private or, in a calendar, By topic: both promise that titles stay hidden. The alarm's notification stays generic.
- **Spotify is an alarm sound (0.5.15)**, not something that opens after an alarm. Only links, no SDK or API: Spotify's policy bans alarm functions built on its platform without written approval. The link opens once per alarm, while the challenge is in front, and the challenge comes back over Spotify. The alarm only vibrates for up to about 10 seconds, the screen says what is happening, and the backup sound rings if no music plays or nobody could hear it. Media volume follows the alarm volume and returns afterwards. Android can't confirm that Spotify plays, so never promise it on a locked phone.
- **After an alarm (0.5.14).** An app, a website and phone actions start only after a confirmed stop, from a visible screen. Never on snooze, while another alarm rings, or for group and friend alarms. Turning or unlocking the phone must not cut them off, and a missing app is explained, not offered again.
- **Sound & snooze** routes alarms and previews. Default and Speaker use alarm volume. Bluetooth uses audible media output and falls back to speaker at alarm volume when unavailable or disconnected. Test audibility on hardware.

## Strict accountability and sharing (0.5.10)

- Keep personal edit locks separate from strict ringing. Protect edits, pause, skip and deletion in the lock window. Strict ringing hides snooze and may reopen when allowed. A detected bypass shows a non-dismissible seven-day Home banner.
- Protocol 1 strict partner checks require two consenting adults. Keep the response window (1–60 minutes) shorter than the chosen interval (up to 24 hours). The partner can share the one-time code once due or confirm availability to reset the interval. A missed window, partner cancellation or the 72-hour cap releases the requester without penalty.
- Play release (`STRICT_DEVICE_GUARD=false`) offers optional copyable ADB / Wireless Debugging reliability commands for Doze and app-ops. Keep the accessibility service and admin receiver out of its manifest. Demo and Debug alone offer the opt-in Accessibility Guard after disclosure and separately provisioned native Device-Owner Lock Task mode. Preserve emergency, dialer and lock-screen access.
- Display names and cropped photos for the account and friends stay on device. Encrypt `AMPRIV1:` private notes and cards locally and share through the user's chosen app. Keep profile and message content out of the server database.
- **Settings → Tips** has illustrated topics, examples and direct actions. All restores every topic. Back from a Settings detail returns to Tips. Tab actions switch tabs. Keep occasional tips independently optional.

## Bubble reminders

- They appear over the **phone screen**, never inside Alarmoment on Android 11+ (Android 9–10 keep an in-app fallback).
- **Pause in full-screen apps** is on by default; it detects hidden status and navigation bars. Bubbles also hide while the keyboard is open, with the screen locked or off, and during calls.
- When hidden, **remove the window** rather than making it transparent.
- The foreground service is `specialUse`, with a silent notification and **Pause reminders**. It never starts at boot.
- Home shows today's count: a circle in the bubble's color with its first letter and `×N`.
- **Persistent bubble (0.5.8):** after a bubble disappears, a small movable circle stays, showing the letter and `×N` at the same opacity. Tapping it shows the text and a ✕ to close it. The circle can be placed in 9 positions. It takes taps and drags, so the Play special-use description and the consent copy must say so. Releasing 0.5.8 needs explicit approval.

## Calendar

- **Categories (0.5.15).** **Create a category** sits at the top of Calendars in every state, also without calendar access. A category can hold personal alarms, calendars or both.
- A failed or partial read never erases alarms. Time-only edits keep dates that are already scheduled. A daily alarm completed today stays editable.
- **All-day events (0.5.10, Room schema 13):** off by default (`Source.allDayMinutes = -1`). Each calendar can opt in to ring all-day events at a chosen local time (default 9:00 AM, extracted from UTC midnight first before applying the phone timezone). Multi-day events ring once on day 1, and shared feeds exclude all-day events (including `Mode.SELECT` picks).

## Test coverage

Register new instrumented `@Test` methods in `scripts/emulator-check.sh`. Run `python3 scripts/check-emulator-shards.py --list` to check coverage, stale exceptions and matrix assignments. Report hosted checks and physical-device results separately.
