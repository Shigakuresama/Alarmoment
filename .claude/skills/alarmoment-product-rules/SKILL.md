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

## Alarms opening full screen

- The owner wants the alarm to take over the screen like Alarmy or Samsung's clock, not just post a notification.
- **Locked or asleep:** the full-screen notification (`USE_FULL_SCREEN_INTENT`) opens the challenge.
- **Unlocked, using another app:** the challenge opens over that app only when **all** of these hold:
  - the person turned on **Alarms open over apps** (`AlarmDisplay.PREFERENCE`), and
  - Android allows **Display over other apps** (`SYSTEM_ALERT_WINDOW`), and
  - the phone is unlocked and interactive, notifications and the alarm channel are on, and no call is active.
- **Full-screen notification access is not required for this.** Play installs on Android 14+ often lack it; requiring it was the 0.5.7 bug.
- **It stays off until the person turns it on.** Granting Display over other apps for bubble reminders must never turn on the alarm takeover. An explicit "off" ("Notifications only", "Keep off") survives later grants.
- First-run setup has an **Over your other apps** page that explains the shared permission, with two independent switches (alarms, bubble reminders), both starting off. Turning one on must never turn the other on.
- The takeover launch uses `FLAG_ACTIVITY_NO_USER_ACTION`, so a video app does not float a picture-in-picture window over the challenge.
- Settings → Alarm setup shows Android's real state; never show "on" while Android has it off.

## Ringing and challenges

- With **Pause sound during challenges**, the alarm goes quiet the moment the answer box is tapped or focused, before any letter is typed. Leaving the challenge brings the sound back.
- The challenge types are code, phrase, math, combo, random, photo, QR and memory. Calendar-based phrases relate to the event or calendar name.

## Bubble reminders

- They appear over the **phone screen**, never inside Alarmoment on Android 11+ (Android 9–10 keep an in-app fallback).
- **Pause in full-screen apps** is on by default; it detects hidden status and navigation bars. Bubbles also hide while the keyboard is open, with the screen locked or off, and during calls.
- When hidden, **remove the window** rather than making it transparent.
- The foreground service is `specialUse`, with a silent notification and **Pause reminders**. It never starts at boot.
- Home shows today's count: a circle in the bubble's color with its first letter and `×N`.
- **Persistent bubble (0.5.8):** after a bubble disappears, a small movable circle stays, showing the letter and `×N` at the same opacity. Tapping it shows the text and a ✕ to close it. The circle can be placed in 9 positions. It takes taps and drags, so the Play special-use description and the consent copy must say so. Releasing 0.5.8 needs explicit approval.

## Calendar

- A failed or partial read never erases alarms. Time-only edits keep dates that are already scheduled. A daily alarm completed today stays editable.
- **Backlog:** all-day events (for example Birthdays) are excluded today (`CalendarFeed`: all-day, cancelled or declined). The planned fix is a per-calendar "Ring all-day events at [9:00 AM]" option.

## Dropped

- The power-off guard (an Alarmy-style feature): the owner said to forget it.
