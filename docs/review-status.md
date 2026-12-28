# Android review coverage

## Android changes for 0.5.19

The [release notes](releases/0.5.19-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.19 (30) (demo preview 3001). The Room schema stays at version 15. No new permission or service change is needed. `server/guide.mjs` was regenerated to match the updated help text.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Spotify speaker routine bridge & Samsung `.rtn` import | `SpotifyPolicyTest` covers trigger conditions, `OptionStore` defaults/persistence and ZIP/version-2.0 validation of both bundled `.rtn` assets. `AudioOutputSettingsTest` (`2/2`, including `spotifySpeakerRoutineToggleAndAlternativesWorkInEnglishAndSpanish`), `SpotifyAlarmTest` (`11/11`) and `SpotifyPickerTest` (`2/2`) passed on silent Android 16 (API 36) emulators, including `FileProvider` URI resolution, English/Spanish Samsung-only wording, other-Android alternatives and localized routine status feedback. | Importing `.rtn` files in real Samsung Modes and Routines (One UI 7+ / Routines+), Bluetooth turning off before Spotify opens and back on after stopping, real Spotify playback, audible sound, and non-Samsung phones were not tested: follow the checklist in [verification](verification.md). |

## Android changes for 0.5.18

The [release notes](releases/0.5.18-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.18 (29) (demo preview 2901). The Room schema stays at version 15. No new permission is needed. Publish the updated [privacy policy](../server/legal/privacy-en.txt) (English and Spanish, dated December 27, 2026) on the hosted site before Play submission.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Spotify stop persistence & embedded previews | `SpotifySoundTest` covers embed URLs, origin checks and localized item labels. `SpotifyAlarmTest` (`11/11`, including `completedAlarmKeepsSpotifyStoppedAfterFocusReturns` and `stubbornPlayerStaysStoppedAfterAlarmCompletes`), `SpotifyPickerTest` (`2/2`, including offline preview cards, remove/re-add, and large Spanish text), `AudioSessionTest` (`3/3`), and `LiveChallengesTest` (`11/11`) passed on silent Android 16 (API 36) emulators with `MusicApp`. Server `pages.test.mjs` verifies the updated English and Spanish privacy texts. | Real Spotify playback, audible sound, online Spotify embed rendering in an Android `WebView` with internet, Samsung and other physical phones, and locked-screen behavior were not tested: follow the checklist in [verification](verification.md). |

## Android changes for 0.5.17

The [release notes](releases/0.5.17-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.17 (28) (demo preview 2801). The Room schema stays at version 15. No service change or new permission is needed.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Spotify alarm sound | `SpotifyPolicyTest` covers active media output routing, Alarms-only Do Not Disturb, stored fallback reasons and distinct EN/ES messages. `SpotifySoundTest` covers regional `intl-*` links and `open.spotify.com` fallback URLs. `SpotifyWatchTest` covers Play firing before returning to the challenge and `BackupCause` tracking. `SpotifyAlarmTest` and `SpotifyPickerTest` passed on a silent Android 16 (API 36) emulator with the stand-in `MusicApp`, including stored `SILENT` and `NOT_INSTALLED` reasons and large Spanish text. | Real Spotify playback, audible sound, Samsung and other physical phones, and locked-screen behavior were not tested: follow the checklist in [verification](verification.md). |

## Android changes for 0.5.16

The [release notes](releases/0.5.16-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.16 (27) (demo preview 2701). The Room schema stays at version 15. Apply [migration 006](../server/migrations/006-push-messages.sql) and deploy the service before the app, with the updated privacy policy. It answers versions up to 0.5.15 as before.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Signed out | The server's `auth.test.mjs` and `restore.test.mjs` renew a sign-in while it is used, also after changing phones, and still ask for a fresh one to delete an account. `SignInEndTest` covers the notification, a restart, Spanish and signing out on purpose. `LostAlarmsTest`, `LostGroupTest` and `UnseenLossTest` cover a group, an alarm or a shared calendar that is gone, also while an alarm rings or without notification access. | Use two phones and one account against the deployed service. |
| Quiet phones | The server's `quiet.test.mjs` covers when each phone looks again and how long its report counts. `quiet-contract.test.mjs` compares the examples that `QuietPhonesTest` reads with real answers. `QuietPhoneTest` counts requests on an emulator: none without news, one for each result, one a day, and another try once there is a connection. `BrokenVisitTest` breaks the connection in the middle of a visit, of a change and of a first sign-in, and ends the app halfway. | Leave two physical phones alone for two days and count how often the database wakes. |
| Group news | The server's `quiet.test.mjs` checks who gets a message and when an address ends. `push.test.mjs` checks that a message says nothing else, and that Google being slow, out of reach or refusing never fails a change. `PushMessagesTest` hands messages and addresses to Google's library on an emulator, and covers phones without Google Play services and signing out offline. Google's side is a stand-in in both. | Send real messages to two physical phones, overnight and in Battery Saver. |
| Old group news | `GroupNoticesTest` covers which notice is shown. `OldNoticesTest` signs in while the service still has a week of news, also when the connection breaks, and answers an invitation before the phone could show it. | Sign out and in again on a physical phone. |
| Windows with a typing field | `AccountProfileFlowTest#typingWindowsKeepTheirButtonsAboveTheKeyboard` opens the keyboard in eight windows, and `StudioBackupTest` in the one for the backup. The window has to keep its place and size, with its buttons above the keyboard. `AccountProfileFlowTest#onlyATapBesideTheCardClosesATypingWindow` taps and swipes on the card and beside it. | Repeat with another keyboard, such as Samsung’s. |

## Android changes for 0.5.15

The [release notes](releases/0.5.15-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.15 (26) (demo preview 2601). The Room schema stays at version 15. Answers and bubble reminders from the assistant, and the updated privacy policy, need the service deployed from the same version. Deploy it before the app: it still answers 0.5.14 as before.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Spotify as the sound | `SpotifyWatchTest` covers when to press Play, when the backup rings and when the challenge comes back. `SpotifySoundTest` covers links, old choices and backups. `SpotifyAlarmTest` rings real alarms on a sleeping emulator with a stand-in music app: one that plays, one that waits for Play, one that stays silent and none at all. It checks volume, pauses while someone answers and that the media volume returns, unless someone changed it since. With several alarms in a row the challenge stays in front, and Home can’t leave a strict alarm once its challenge is back from the music app. `SpotifyPickerTest` covers pasting, short links and large Spanish text. On December 25, 2026, `SpotifyAlarmTest` also passed on an Android 9 emulator, and every phone test on Android 17. | An Android 16 emulator with a PIN let a stand-in app start music behind the challenge while locked. Spotify itself was not tried: follow the checklist in [verification](verification.md) on a physical phone. |
| Assistant | The server’s `ai.test.mjs` covers both versions of the request, lists, pages and limits. `AssistantAnswersTest`, `AiAssistTest`, `AiAnswersTest` and `AiAssistFlowTest` cover drafts, lists made on the phone, the page behind an answer and going back. `AiAssistSpanishTest` checks large Spanish text. The answers in these tests are invented. | Use a premium account against the deployed service, in both languages. |
| Letter colors | `TypingMarksTest` covers accents, extra letters and contrast. `CompleteChallengeTest#copiedLettersTurnGreenOrRedWhileTyping` types a phrase with a mistake, with the phrase, the answer and the button above the keyboard. | Read the colors on a physical phone in daylight. |
| Alarm name | `AlarmNameTest` covers the switch, codes, phrases chosen to hide a title, a missing calendar rule and group alarms. `RingNameTest` rings real alarms on a sleeping emulator with the switch on and off, and unlocks it. `SceneNameTest` shows a long Spanish name on every background, on a small phone and with large text, and checks that Stop stays on the screen. | Ring one on a physical phone with a PIN or a fingerprint. |
| Tabs | `HomeTabTest` and `InterfaceTest` open a page from Alarms and check that its tab stays selected. | None. |
| Categories | `CategoryPageTest`, `CalendarNamesTest` and `BridgeFlowsTest` cover the button without calendar access and a category with personal alarms only. | Repeat with TalkBack. |
| Customize | `BubblePresetsTest` opens the new button in English and in large Spanish text. | None. |
| Windows with a typing field | `AccountProfileFlowTest#typingWindowsKeepTheirButtonsAboveTheKeyboard`, `StudioBackupTest` and `EditorLayoutTest` open the keyboard in the profile, private message, color, phone number, backup and alarm windows. | Repeat with another keyboard, such as Samsung’s. |
| Large text | Every phone test that takes a picture also fails when a line on it ends inside a word. `DisplayTest` does this in Spanish at the largest size, and checks that a window's buttons stand apart and inside it. | Use the largest text size on a physical phone. |

## Android changes for 0.5.14

The [release notes](releases/0.5.14-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.14 (25) (demo preview 2501). Room upgrades additively from version 14 to version 15. Better AI phrases and the updated privacy policy need the service deployed from the same version.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Home | `HomeCardsTest` drags a category, folds **Recent** and compares the next alarm with the screen it will ring with. `CategoryOrderTest` and `NextBackdropTest` cover the order and the color of the text. | A bright photo behind the next alarm was looked at on a foldable emulator. Drag with TalkBack’s **Move up** and **Move down** on a physical phone. |
| After an alarm | `AfterActionsTest` covers links, limits, old drafts and when nothing may start. `AfterTest` keeps the choices through an edit, posts the routine notice without sound, goes on after the phone is turned, explains a missing app and waits for the camera before using the light. | Unlocking with a PIN, upright and on its side, and backing out of it were tried by hand on an Android 16 emulator, where the light also went off after one minute. Open Spotify, an app and a website from a locked physical phone. Hear the spoken time. Start a routine in Modes and Routines. Snooze, and stop one of two alarms. |
| Bubble shapes, paths and light | `BubbleFeaturesTest`, `BubbleFeaturesDeviceTest` and `BubbleLightingTest` cover the text area of each shape, every direction, large text and the opacity after the light. | On an Android 16 emulator a diagonal bubble crossed another app, lit up every 2 seconds and let a tap through. Repeat on a physical phone. |
| Bubbles today widget | `BubbleFeaturesDeviceTest` draws four sizes in light and dark, with large counts and text. | It was added to the Android 16 emulator’s launcher, resized, opened and left past midnight. Repeat on a Samsung home screen. |
| Appearance, emoji and calendar color | `AppearanceTest` checks that options stand out from a card and a dialog. `AppearanceFlowTest`, `EmojiPickerTest` and `CalendarColorTest` cover the switch, a choice made before an Android update, one emoji and its color form, and a changed or pale calendar color. | An emoji category was made by hand in Spanish at 200% text on Android 9. Compare a real Google calendar’s color. |
| AI phrasing | `RingPhrasesTest` covers codes that stay on the phone, repeats and phrases in another tone. `AiPhrasingTest`, `AiRingsTest` and `AiAssistFlowTest` cover examples, failures, consent, reports and late answers. The server’s `ai.test.mjs` drops a phrase about nothing in its title when others name it. The answers in these tests are invented. | Use a premium account against the deployed service, across several days and offline. |
| Large text | `ButtonShapeTest` keeps the outer letters of wrapped text buttons. `InterfaceTest` and `DisplayTest` keep controls in reach in Spanish. | Use the largest text size on a physical phone. |

## Android changes for 0.5.13

The [release notes](releases/0.5.13-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.13 (24) (demo preview 2401). The Room schema stays at version 14. New AI phrases need the service deployed from the same version.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| GIFs that move | `MediaLibraryTest` and `SceneWebpTest` cover older still GIFs and animated WebP files. `GifSceneTest` samples the picture in Battery Saver, with Android’s animations off and after adding a file again, and checks that the clock stays readable on a light GIF. `LiveChallengesTest#liveGif` rings one. | Update an install that has a GIF from 0.5.11 on a physical phone. |
| New AI phrase every ring | `RingPhrasesTest` covers order, repeats, limits and what a title may reveal: one that seems to hold a code or password is never sent. `AiRingsTest` covers the switch, its consent, a calendar series, assistant drafts, reports and forgetting the phrase of a finished ring. `LiveChallengesTest#liveAiPhrases` rings two alarms and a calendar event with three phrases. The service answers in these tests are invented. | Use a premium account against the deployed service, across several days and offline. |
| Premium badge | `AccountProfileFlowTest#onlyPremiumAccountsShowTheBadge` and `AiAssistSpanishTest` cover premium and free accounts and large Spanish text. | Sign in with a premium account on a physical phone. |

## Android changes for 0.5.11

The [release notes](releases/0.5.11-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.11 (22) (demo preview 2201). Room upgrades additively from version 13 to version 14. Verify the version and signature of each built artifact separately before distribution.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Daily and hourly repeats, quiet hours and DST/zone handling | `PhaseThreeTest` and `AllMigrationsTest#schema13` cover finite/indefinite rules, quiet-hour draft recovery, snooze/reboot bypass, skip cursors, eastward/westward zone reanchoring, DST gaps and the 13 → 14 migration. | On physical phones verify hourly quiet hours across sleep, snooze and reboot, plus real timezone travel. |
| Calendar span sync and Birthdays discovery | `PhaseThreeTest`, `BirthdayDiscoveryTest` and `SharedPlanTest` cover `DTEND`/`DURATION` (`P3600S`), unknown-end preservation, moved picked all-day events, >45-day picks, non-PII diagnostics and shared feed deduplication. | Confirm a real Google Birthdays calendar and recurring multi-day edits on hardware. |
| Simple dismiss | `PhaseThreeTest` checks exclusions from Random, default, strict locks and groups; `LiveChallengesTest#liveSimple` rings and stops a real `Task.SIMPLE` alarm. | Verify TalkBack focus/merge announcement and keyboard dismissal on a physical phone. |
| Shared on-device media library | `MediaLibraryTest`, `CategorySceneTest`, `GifSceneTest`, `LiveChallengesTest` and `StudioSceneTest` cover deduplication, resilient per-file migration, quotas, static thumbnails, GIF approval and custom section ordering. | Test large legacy GIF upgrades under low free space and live GIF playback on hardware. |
| UI stability and reliability fixes | `DeliveryLedgerTest`, `SoundReadinessTest`, `PolishFlowsTest` and `AlarmJourneyTest` cover fixed-position choices, unified Ring early, delete confirmation, duplicate-as-draft, dated receipts, sound readiness checklist, overdue ledger and `UnsupportedBackupVersionException`. | Confirm audible output, vendor Do Not Disturb changes and real clock corrections on physical devices. |

## Android changes for 0.5.10

The [release notes](releases/0.5.10-alarmoment.md) and [Gradle](../app/build.gradle.kts) both declare 0.5.10 (21) (demo preview 2101). Verify the version and signature of each built artifact separately before distribution.

The [Android workflow](../.github/workflows/android.yml) shares one offline APK pair from `build-apks` across fresh emulators, one for each part. [The shard checker](../scripts/check-emulator-shards.py) compares Kotlin `@Test` methods against `run_cases`, rejects stale exceptions and checks segment order and matrix membership. This inventory includes conditional upgrade tests. See [verification](verification.md) for the separate fixtures and hardware checks.

| Area | Automated coverage | Separate verification |
| --- | --- | --- |
| Strict accountability and protocol 1 | `EditLockTest`, `AccountabilityFlowTest`, `StrictCheckEditorTest` and [server tests](../server/test/accountability.test.mjs) cover edit locks, the seven-day bypass notice and partner deadlines. | On two staging phones verify code release, partner confirmation and a penalty-free timeout, cancellation or 72-hour cap. |
| Device guards | `DeviceOwnerLockTest` and `GuardWindowClassifierTest` cover commands and window rules. | Inspect the Play manifest for absence of the accessibility service and admin receiver. Play offers only copyable Doze and app-ops reliability commands. Check the optional Accessibility Guard and native Device-Owner Lock Task on disposable Demo or Debug phones. |
| Alarm output | `AudioOutputPolicyTest` and `AudioOutputSettingsTest` check routing policy and saved choices. | Listen to Default, Speaker and Bluetooth, including speaker fallback after disconnect. |
| Local profiles and encrypted transfers | `AccountProfileTest` and `AccountProfileFlowTest` cover local photos, names and `AMPRIV1:` cards. | Confirm direct exchange through a chosen app without storing profile or message content in the server database. |
| Tips and the [PR #24](https://github.com/Shigakuresama/Alarmoment/pull/24) redo | `TipsTest` covers topic filters, examples and navigation. `AlarmDisplayChoiceTest` and `AlarmDisplayTest` check the upgrade decision. | Verify that a saved off choice or on-screen bubbles prevent an automatic opt-in, and that an eligible upgrade preserves full-screen opening. |
| All-day calendar events | `AllDayCalendarTest`, `AllDayCalendarFlowTest` and `AllMigrationsTest#schema12` cover UTC-to-local conversion, extreme timezones, `Mode.SELECT` sharing isolation, EN/ES UI at 200% text, and the 12 → 13 upgrade. | Confirm recurring all-day exceptions and vendor calendars on a physical phone. |

Before deploying the updated service, apply outstanding migrations in order through [003-accountability.sql](../server/migrations/003-accountability.sql) for `cheated_until`. Follow the [server guide](../server/README.md) and keep deployment evidence separate from tests.

## Earlier review

The supplied review describes Beta 9. The [Beta 10](releases/0.5.0-beta10.md) follow-up keeps the earlier iPhone pilot separate. This table maps the changes and the tests that exercise them. The [verification guide](verification.md) covers device and hosted checks that code tests cannot establish.

| Review | What changed on Android | How to check |
| --- | --- | --- |
| 1 · Playback failure | A separate Android alarm notification can sound if normal playback fails to start. Snooze, stop and player recovery clear it. Muted notifications cannot guarantee a backup. | `AlarmDeliveryTest` disables the service on an asleep, offline emulator. Check one alarm stream, cleanup and denied notifications. Repeat on physical phones. |
| 2 · Scheduling order | The first 128 eligible ring times take priority across personal and shared alarms. A cancellation opens a slot. | `DeliveryPolicyTest` checks 127–129 entries, ties, exclusions and promotion. |
| 3 · Existing alarms | Changing text, sound or a challenge preserves a skipped day, a paused alarm and an active snooze when timing stays the same. | `DeliveryPolicyTest`, `SkipOnceTest` and the rename journey in `AlarmJourneyTest`. |
| 4 · Empty calendar | This finding concerns iPhone. Android users can complete the alarm guide before an event appears. | The iPhone permission lifecycle remains outside this Android revision. |
| 5 · Next time | The headline and countdown require a confirmed alarm. Earlier pending rows have reasons and recovery actions. Old receipts look up current rows by ID. | `AlarmHomeTest` exercises mixed states and stale receipts. `AlarmJourneyTest` checks the denied-access path. |
| 6 · Calendar confirmation | Choose a synced source, generate a matching example, verify the actual event, rule and accepted alarm, or include one event explicitly. | `CalendarPreviewTest` and `AlarmJourneyTest` use a synthetic calendar. A real assistant request still depends on the user's calendar setup and sync. |
| 7 · Review before saving | Preview counts, exclusions, event starts, actual alerts and timing changes. Read again on confirmation. Interrupted reads keep existing alarms. | `CalendarPreviewTest`, `MoveTest`, `CalendarProviderTest` and `BridgeFlowsTest`. |
| 8 · First run | Animated welcome, skippable alarm permissions, separate calendar access, cancellable two-minute test and a question about hearing the result. | `SetupPolicyTest`, `SetupJourneyTest` and `AlarmJourneyTest`. See the [workflow](Android-workflow.md) for denial, upgrade and lock-screen cases. |
| 9 · Destinations | Alarms, Calendars, Groups and Settings keep labels and invitation counts across phone and wide layouts. Practice belongs with each alarm and in the challenge library. | `NavigationTest` and `DisplayTest` cover resizing and large Spanish text. |
| 10 · Corrections | Phrase comparison accepts equivalent Unicode spellings, preserving accents, case and internal spaces. A mistake keeps the draft and moves the cursor to the first difference. | `DeliveryPolicyTest` and silent practice in `AlarmJourneyTest`. |
| 11 · Saving | Failed saves retain the draft. A lost group response is checked before retrying. A changed revision requires a new review. | `GroupDraftTest`, `GroupReviewTest`, `AlarmJourneyTest` and [PostgreSQL tests](../server/test/hosted.test.mjs). |
| 12 · iPhone status | Agenda freshness and pending check-ins after a system stop concern iPhone only. | Deferred with the iPhone pilot. |
| 13 · Sharing | A local age screen and safety notice precede the hosted connection check. Only adults can proceed to account entry. Each guest consents independently. The organizer sees how many phones scheduled the current revision and actual time. A group can include ten adults. | `SharingAccessTest`, `FamilyModeTest`, `GroupConnectionTest`, `TeamGroupTest` and `GroupReviewTest`. Run [two phones on staging](verification.md#two-android-phones-and-hosted-staging) before advertising the feature. |
| 14 · Maintainability | The personal editor, scheduling policy, receipts, setup, navigation, review, refresh and backup alert are separate. Alarm mutations still run on one serialized queue. | `AllMigrationsTest`, `DeliveryPolicyTest` and `BetaUpgradeTest`. Cross-package upgrades do not transfer app data. |
| 15 · Automation | The [Android workflow](../.github/workflows/android.yml) runs named synthetic journeys and fails on missing, failed or skipped cases. | [Run the same script](../scripts/emulator-check.sh) and inspect its reports. A local result and a GitHub-hosted run are separate. |
| 16 · Tester guide | The [README](../README.md) leads with Android screenshots and separates offline and online requirements. The report form avoids private alarm content. | Check the screenshot descriptions and [contributor guide](../CONTRIBUTING.md). |
| 17 · Shared ordering | Rank alerts by actual ring time, including when a missed early warning falls back to event time. | The [shared fixture](../contracts/fixtures/alert-order.json) feeds `SharedScheduleTest` and [the service](../server/test/schedule.test.mjs). The iPhone reader remains separate. |

The [Android 0.5.1 notes](releases/0.5.1-alarmoment.md) cover the follow-up requests. [Verification](verification.md#tools-and-larger-groups) includes hidden calendars, independent reminders, the offline assistant, practice challenges, a three-phone alarm and encrypted restore.

The [Play checklist](play-release.md) covers signing, public links, store declarations and distribution. No automated test can substitute for a real provider login, two phones using the hosted service or a person hearing the alarm.
