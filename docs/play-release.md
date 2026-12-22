# Alarmoment on Google Play

The Android release uses **com.alarmoment.myapp**. The standalone APK appears as **Demo · Alarmoment**. The preview has its own signing key and storage. It cannot update an old Beta 10 installation. Existing alarms stay with the app that created them. Tell testers to check that app before scheduling a duplicate wake-up.

This is a working checklist for the release owner. Google reviews the actual bundle, listing, declarations, behavior and service. A local build or a passing checklist cannot establish approval.

## 1. Confirm the product and the service

- Use the correct Play Console draft. Check developer identity, contact details, account permissions and package registration in [Android developer verification](https://developer.android.com/developer-verification/guides/google-play-console). Decide where to distribute and confirm the owner's trader status if applicable. Never infer legal or audience answers from the source code.
- Choose a stable HTTPS origin and monitored support email. Use the [hosted service instructions](../server/README.md) for Neon Functions, PostgreSQL, Google clients, moderation and the two-phone protocol. The connected preview uses the live service. Keep automated fixtures and staging data separate. No local server is required by the app.
- The current connected product needs a working service. With no service the preview explains Groups and hides account entry. Do not promote live sharing or upload the offline preview as the connected release.
- Publish the [privacy policy](../server/legal/privacy-en.txt), [terms](../server/legal/terms-en.txt) and a working deletion form at `/privacy`, `/terms` and `/delete-account`. Check the Spanish versions under `/es`. Verify public access on a signed-out browser and on mobile, without a password wall, file download, region block or redirect to a dashboard. Use the matching privacy URL in Play and check Settings → About & privacy. See [User Data](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en).
- For [account deletion](https://support.google.com/googleplay/android-developer/answer/13327111?hl=en), test both Groups → Account → Delete account and the public deletion link without the app installed. Use separate designated accounts. Verify fresh sign-in, actual removal, what the partner sees, remaining offline copies, log retention, backups and support escalation. Keep the public developer identity and contact consistent with the listing.
- For [user-generated content](https://support.google.com/googleplay/android-developer/answer/9876937?hl=en), test acceptance of the rules before registration, invitation consent, leaving, report and block, and a human moderation response. Assign an operator to review the queue and support inbox before opening registration. Review any additional audience or social-app obligations for the countries and age groups selected.

### Mixed-age testing

Alarmoment is designed for ages 13–15, 16–17 and 18+. The closed test is limited to invited adults with a Google Play account in Argentina, Colombia, the United States or Venezuela. Confirm the [Play country](https://support.google.com/googleplay/android-developer/answer/7550024?hl=en) when troubleshooting availability. The test list, target age groups, content rating and access to online tools are separate decisions. Keep the listing, sample routines and screenshots consistent with the audience. For each region, review the [regional requirements](https://developer.android.com/distribute/age-appropriate-experiences/regional-protections) and applicable effective dates, including California in January 2027. Review representation and applicable privacy obligations before offering accounts in Europe.

Personal alarms require neither age entry nor sign-in. On a fresh phone, open Groups and Cloud backup. Neither date form should display an eligibility hint, an online tutorial or a preselected date. Skipping returns to alarms and a later visit asks again. A date indicating a minor locks both features across restarts. Neither path may sign in, restore a session, join a group, request a code or contact the Groups service. Check the in-app privacy notice offline at welcome and on the home screen. After an adult opts in, verify the skippable guides and family control. Before lending a phone, turn off Groups and stop any alarm already ringing. Reopening requires the device lock and a fresh age check. A self-declared date does not verify the person using the phone.

## 2. Produce the exact upload

From 0.5.5 (16), the Play build and the Demo can request Display over other apps (`SYSTEM_ALERT_WINDOW`). From 0.5.7 (18) the alarm screen can open over other apps. It stays off until the person turns on **Alarms open over apps** (first-time setup, Home or Alarm setup) and grants that access; granting it for bubble reminders never turns it on, which link to Android's settings page as [Google Play's permission requirements](https://support.google.com/googleplay/android-developer/answer/16558241?hl=en) ask. It opens the alarm's own challenge screen while the phone is unlocked.

From 0.5.6 (17), the same permission also lets bubble reminders float over other apps after the person turns on **Show on my phone screen** in Bubble reminder. A `specialUse` foreground service (`BubbleOverlayService`) runs only while at least one bubble is active, shows a silent notification with **Pause reminders**, and never starts at boot. Bubbles take no taps, skip calls and typing, and pause in full-screen apps unless the person allows them there. From 0.5.8 (19), a reminder with **Persistent bubble** on also leaves one small circle per reminder after it floats away. That circle takes only its own taps and drags (open, close, move); the floating bubbles still take none. Update the special-use description on the App content page and show a circle being opened and closed in the video. The app does not read the screen or check which app is open, so the build has no `PACKAGE_USAGE_STATS`. Declare the special-use service on the App content page with a short video of the setup, a bubble over the Home screen and the Pause action. Keep the listing and review videos consistent with the uploaded bundle.

From 0.5.9, a **Bubble reminders** Quick Settings tile pauses and resumes bubbles through the same pause as the notification's **Pause reminders**. Resuming from the tile is a direct user action: it can start the same `specialUse` service, and if Android refuses it opens the Bubble reminder screen instead. The tile never asks for or grants access; without a reminder or Display over other apps it only opens that screen. A home-screen widget shows the next alarm and today's bubble count from data already on the phone, with no network and no timer: it updates when the schedule, bubbles, day, time zone or language change. Neither adds a permission. If the review video or listing mentions pausing, the tile may appear next to the notification action.

Use JDK 17, SDK and Build Tools 36. See [build setup](../CONTRIBUTING.md). Confirm the version code exceeds any previously uploaded version for this package. The project uses API 36 and supports API 28 and later. Check the current [target requirement](https://support.google.com/googleplay/android-developer/answer/16561298?hl=en) and [16 KB page compatibility](https://developer.android.com/guide/practices/page-sizes) at submission time.

The standalone preview uses a separate version code. For a new APK based on the same Play build, increment `demoRevision` in `app/build.gradle.kts` from 1 through 99. The first demo of Play build 14 uses 1401. Reset the revision to 1 when moving to a new Play code. This keeps the previous demo updatable in place and lets Android refresh its launcher entry. Confirm the launcher names and the saved next alarm after updating.

Set `ALARMOMENT_ORIGIN` to the approved public service origin and `ALARMOMENT_SUPPORT` to the public support email before the release build. Check for overriding Gradle properties. Keep database credentials and secrets out of Android and Git. Point `BUNDLETOOL_JAR` to an official [bundletool](https://developer.android.com/tools/bundletool) release.

```sh
source scripts/env.sh
./scripts/ci.sh --bundle
# Keep synthetic journeys separate from the hosted release.
./gradlew -PalarmomentOrigin= :app:assembleDebug :app:assembleDebugAndroidTest
./scripts/emulator-check.sh
npm --prefix server ci --ignore-scripts --no-audit --no-fund
npm --prefix server test
npm --prefix server run build
scripts/verify-play.py app/build/ci/Alarmoment-unsigned.aab
```

Inspect the actual manifest, permissions, shrinker mapping and SDKs. The bundle check validates the merged package, target, permission list, foreground service, 16 KB layout, ELF segments and both languages of the legal documents. Install an APK set from the same bundle on a 16 KB device. Repeat the [manual tests](verification.md) on physical phones including Android 9 and a recent Android version. Reboot while locked and offline. Check volume, Do Not Disturb, vendor battery restrictions, revoked access, fallback audio, snooze, DST and cancellation. Record what a person actually heard.

[Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en) separates the owner's **upload** certificate from Google's **app signing** certificates. Confirm the expected upload certificate or arrange the first upload key with the owner. Store the key outside the checkout and keep a protected backup. Never use the debug signer to submit. Google sign-in uses the app signing fingerprints for Play installations, including the applicable older key and both current keys with quantum-ready signing.

Use Android Studio's [signed app bundle workflow](https://developer.android.com/studio/publish/app-signing) or an authorized signing process. One command-line option follows. Set `UPLOAD_KEYSTORE`, `UPLOAD_ALIAS` and the independently verified public `ALARMOMENT_UPLOAD_SHA256` in your shell first. Let the signing tool prompt privately. Use a new output filename for each release.

```sh
jarsigner -keystore "$UPLOAD_KEYSTORE" -signedjar "$HOME/Alarmoment-signed.aab" \
  app/build/ci/Alarmoment-unsigned.aab "$UPLOAD_ALIAS"
scripts/verify-play.py --submission "$HOME/Alarmoment-signed.aab"
```

The second command checks the signature, upload fingerprint, embedded contact and origin, live service protocol and public links. It does not test a provider login, moderation, deletion or phone delivery. Record the hash of the signed output, keep the matching R8 mapping and use the same tested artifact on Play tracks.

## 3. Complete the declarations

Copy these descriptions only if they still describe the submitted version. Confirm every applicable task under [App content](https://support.google.com/googleplay/android-developer/answer/9859455?hl=en).

| Item | Release behavior to declare and demonstrate |
| --- | --- |
| Exact alarms | A user schedules a specific alarm time. Android 12 and newer may require the user to allow Alarms & reminders. The app requests `SCHEDULE_EXACT_ALARM`, with no `USE_EXACT_ALARM` permission. Time-sensitive alarms use the platform alarm clock. Pending alarms are visibly separate. See [Android exact alarms](https://developer.android.com/develop/background-work/services/alarms/schedule). |
| Notifications | Android 13 and newer use a runtime request. Explain alerts and backup sound, handle denial, and test muted channels. The phone controls notification delivery. |
| Full-screen intent | Core purpose is an alarm clock. A due, user-scheduled alarm can display its challenge over the lock screen. No promotions or unrelated background activities use this permission. Complete the [full-screen declaration](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en) and check both granted and refused behavior on Android 14+. |
| Foreground service | `mediaPlayback` plays the alarm chosen by the user at the selected time, including when the screen is off. Deferral can cause a missed wake-up. The ongoing notification opens the alarm. Snooze or stop ends playback when no other alarm remains. Boot restores schedules. Only a due alarm starts playback. |
| Evidence | Follow [Google's service video requirements](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en). The [0.5.1 recording](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/sound-check) shows the initiating tap, confirmation, locked screen, alarm sound and dismissal. It labels the two-minute cut and restart. Verify playback in a signed-out browser. Repeat for any change to the feature. |
| Accountability Guard (demo/debug only) | **Not included in the Google Play `release` bundle** (`BuildConfig.STRICT_DEVICE_GUARD = false`). Only `demo` and `debug` declare `AccountabilityGuardService` (`android:isAccessibilityTool="false"`) and `AccountabilityAdminReceiver` (optional ADB Device-Owner Lock Task mode). Play builds offer only standard permissions plus optional copyable ADB/Wireless Debugging reliability commands (Doze whitelist and `appops`). |
| Calendar | Ask only after the person chooses a calendar feature. Explain the accounts, titles and times accessed, background checks, local use and voluntary sharing before asking. Show decline and the independent personal path. See [prominent disclosures](https://support.google.com/googleplay/android-developer/answer/11150561). |
| Contacts | `READ_CONTACTS` is asked only when the person turns on **Birthday alarms** (from 0.5.12). The app reads names and birthdays on the phone to schedule one alarm per birthday. Nothing is uploaded, shared with a group, backed up or sent to the AI service. The system contact picker is not enough: every contact's birthday must stay current without picking people one by one. Complete the Contacts permission declaration if Play asks. |
| AI-generated content | Premium AI (from 0.5.12) returns alarm drafts, typed phrases and a wake-up time from Claude (Anthropic). It is off until the person agrees, nothing is saved without confirmation, and each result has **Report suggestion**. Review reports with `node operator.mjs ai-reports`. Reviewers need an account with a premium grant. |
| App access | Give reviewers [durable, working access instructions in English](https://support.google.com/googleplay/android-developer/answer/15748846?hl=en). Personal alarms work signed out. For Groups, supply two dedicated accounts and a prearranged scenario privately in Console. Document invite, acceptance, scheduling, helper response and the one-active-phone rule. Keep logins valid internationally without one-time access barriers. |
| Listing | Use [English and Spanish listing drafts](Play-listing.md), the icon, feature graphic and language-matched screenshots. Check category, support contacts, short description, actual paid features and all required localizations. The release contains no advertising, paid checkout or usage-stat access. It requests Display over other apps only when the person taps **Allow** for full-screen alarms (from 0.5.7) or **Show on my phone screen** (bubble reminders, from 0.5.6). |
| Other forms | Confirm Ads, IARC content rating, target audience, government affiliation, financial features, health features and any region-specific forms against the actual business. Review the [Families requirements](https://support.google.com/googleplay/android-developer/answer/9893335?hl=en) before each submission and whenever marketing, access or monetization changes. |

### Accessibility declaration and demo video (demo/debug only; not shipped on Play)

Settings → Ringing & challenges → **Accountability Guard** shows the prominent disclosure **before** Android's Accessibility settings open. The disclosure appears in the app language (English or Spanish). It states that the feature is optional, when it acts, what it does and what it reads, that no data is collected, that emergency calls always work, and its limits. The person must tap **Agree and open Settings** (**Aceptar y abrir Ajustes**). **Not now** changes nothing. Turning the switch off stops the guard at once. While Android still lists the service as on, a **Turn off in Android Settings** button remains.

The demo video for the declaration must show these steps in order, using invented data:

1. The disclosure and the tap on **Agree and open Settings**, followed by Android's Accessibility page with the service turned on.
2. A strict accountability alarm ringing. Opening the power menu closes it, and opening App info → Force stop or Uninstall for Alarmoment returns to the challenge.
3. An emergency call from the lock screen or dialer that is **not** interrupted.
4. Solving the challenge, followed by ordinary use of Settings, which the guard leaves alone.

Use the same declaration text for every release that ships the service. Record a new video if its behavior changes. The guard cannot stop a hardware restart (holding power for 10–15 seconds). The app records a restart as a cheat unless the battery was nearly empty. Google may still reject an accessibility use that is not an accessibility tool. If it does, remove the service declaration from the manifest. Strict accountability still works without the guard, through cheat detection and the banner.

## 4. Reconcile Data safety with the live service

This worksheet identifies flows to check. The owner must reconcile provider settings, SDK behavior, definitions, exceptions, retention and all active Play versions with the [Data safety form](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en). A hashed identifier or optional feature can still involve collection.

| Flow | Information and purpose |
| --- | --- |
| Personal use | Personal alarms, custom audio, phrases and ordinary calendar reads remain on-device. Inspect any user-initiated exports separately. Never assume all calendar use is local if the person connects a shared schedule. |
| Challenges and pictures | The optional camera is used for a discarded photo or a local QR scan. A user-picked background stays private to the app. Verify there is no media upload, including in backups. |
| Backup | Adults can explicitly write an encrypted copy of personal alarms and reminder settings to one account slot or a chosen file provider. The app encrypts before transfer. Verify which fields the service can read, retained timestamps, deletion and the current end-to-end encryption definition. |
| Account and transfer | Username, account IDs, terms acceptance, password verifier or Google account fingerprint, session and one-use transfer fingerprints support optional account management. Check Google Identity and encrypted device-transfer behavior, including any optional email and name claims processed only while verifying a token. |
| Groups | Alarm labels, group names, selected event times, warning intervals, group-specific event identifiers, time zones, changes, receipts, check-in requests, codes and results enable sharing. Review user IDs, calendar events, other user content, messages and app interactions as applicable. Strict check-ins add their interval, response window, edit-lock lead, partner confirmations and, after an emergency exit, restart, force stop, clock change or revoked access, a cheat reason and a seven-day `cheatedUntil` date shared with the partner. Calendar names, private event titles, notes, locations, guests and personal phrases are excluded from the sharing payload. |
| Contact birthdays | Names and birthdays are read and used on the phone only. |
| Premium AI (opt-in) | The typed request or alarm title, the current time, the drafts being changed, and up to 5 (drafts) or 20 (wake-up) upcoming calendar event titles and times go to the service and to Anthropic, which processes them for the service. Private calendars send times only. Personal, group, hidden and contact-birthday rows are not sent as events. The service stores daily request and token counts, and reported suggestions for 30 days. |
| Operations | Hosting processes network metadata. The service limits abusive requests, handles reports, records blocks and enforces restrictions. Check identifiers, diagnostics, actual log and backup windows, provider contracts, data sharing with a chosen partner and applicable service-provider exceptions. |
| Accountability Guard | The optional accessibility service reads labels of the window in front only while a strict alarm rings, keeps them in memory for one decision and discards them. Nothing is stored, logged or transmitted. The cheat state (start time, boot count, reason) stays in on-device storage, and only the reason reaches the group service. |
| Control | Check encryption in transit, account deletion inside and outside the app, optional collection and user choices. Confirm the policy describes when expired records are cleaned and what an offline phone retains. |

## 5. Verify through Play

For the closed test, send the [opt-in link](https://play.google.com/apps/testing/com.alarmoment.myapp) first. The [Play Store listing](https://play.google.com/store/apps/details?id=com.alarmoment.myapp) is the second step. Both links stay the same across updates. A tester who sees **You are a tester** can go directly to the listing. When the dashboard says **In review**, the previous approved release can still appear in the store.

The [version-specific download](https://developer.android.com/guide/app-bundle/test) in the bundle explorer uses internal app sharing permissions. It does not enroll a tester. Keep internal sharing off for this closed test. Use the opt-in count on the Play dashboard to measure enrollment. Do not publish email lists, private review instructions or account-specific URLs.

1. Add the approved email list to the closed track. Submit the intended bundle and declarations for review. After publication, each tester opens the opt-in link using the Play account on their phone, joins and installs through Play. A listing in the email list does not constitute an opt-in. Check the signed package and Google login with the real Play certificates. Inspect pre-launch reports, app bundle warnings and Android vitals. Repeat two-phone, offline and account tests.
2. If the dashboard requires the [new personal account closed test](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en), run a closed track with at least 12 testers continuously opted in for 14 days. Collect genuine feedback, address problems and apply for production access. Internal testing does not satisfy that requirement.
3. Recheck [technical quality requirements](https://support.google.com/googleplay/android-developer/answer/17492799?hl=en). From February 15, 2027 check [Play memory and DEX metrics](https://support.google.com/googleplay/android-developer/answer/18852573) on the uploaded bundle. The app uses R8. Emulator memory snapshots cannot establish Play's 90th-percentile results. For the April 2027 sign-in restoration requirement, exercise both direct and encrypted cloud transfer with [Restore Credentials](https://developer.android.com/identity/sign-in/restore-credentials-implementation), including sign-out, account deletion and ordinary login fallback.
4. Only release after the owner approves the countries, declarations, support plan and final tested version, and Google grants the necessary access. Monitor missed-alarm feedback, crash and ANR rates, delivery failures, abuse reports, hosting limits and deletion requests.
