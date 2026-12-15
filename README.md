# Bridge Alarm

Bridge turns selected calendar events into alarms. Set personal alarms without an account, or invite one person and schedule alarms on two phones. Android and iPhone have separate native apps and use the same optional local service. Both interfaces support English and Spanish.

<img src="app/src/main/res/drawable-nodpi/horizon.png" width="600" alt="Sunrise over the Bridge Alarm suspension bridge">

**This branch contains a local development beta.** The Android download on another branch may be an earlier release. The Mac starter uses this computer for sharing. No cloud accounts, store signing or Google credentials are bundled. Test on spare devices before relying on any alarm.

## Try the local beta

If you have the Mac kit, unzip it, open **Start here.html** in the **Bridge Alarm Local** folder and double-click **Start Bridge.command** in Finder. Leave that window open. Choose **1** for Android and iPhone or **2** for two Androids. You can also launch a single app and use personal features with the service off.

| Try | What to look for |
| --- | --- |
| Calendars | Choose **C** in the Mac starter to try six sample events on an empty Android A. Give a category a name, icon and color. Select a calendar and type a literal Prefix such as `Focus`. Review which alarms change and confirm. Use Agenda to see the results in order. |
| Personal alarm | Use Smart with “Call Mom”, or set an exact answer with Fixed. Preview and practice it. Private avoids putting the topic in the answer. |
| Groups | Create a different test username on each phone. Invite by username and accept on the other phone. Joining once covers all group alarms. Use the one-minute test, then try snoozing only one phone. |
| Permissions | The creator can grant Add, Connect, Edit and Delete separately. With Delete off, the guest cannot remove their own shared alarms. A person reviews a change before it affects both schedules. |
| Calendar sharing | One phone publishes matching times. The other receives a neutral “Calendar reminder”. Titles, guests, locations, notes, rules and personal phrases stay on the source phone. |
| Bubble reminder | Choose a phrase, typeface, direction, opacity, time window and daily limit. Bubbles run inside the active app. Pause whenever you want. |
| Friend code | Request help with a specific alarm. If the other person accepts, only your alarm rings. They can reply with a one-use code. Backup and immediate safety stop are separate outcomes. |

**Open Groups on both phones when changing a schedule.** Wait for **Scheduled on both**. That means both phones reported the same time and revision. An offline phone can still ring at an old time until it syncs. The beta does not use FCM or APNs. Newly received invitations, changes and replies need synchronization. Already scheduled alarms use the local system clock.

## Build from source

### Android

Use JDK 17, Android SDK Platform 36, Build Tools 35.0.0 and 36.0.0, Bash, Git and Python 3.9 or newer. Set `ANDROID_HOME` and `JAVA_HOME` if needed. Run from a clean Git checkout.

```sh
./scripts/ci.sh --bundle
(cd app/build/ci && shasum -a 256 -c SHA256SUMS.txt)
```

The development APK is `app.bridgealarm.dev`. It keeps its own alarms and can coexist with `app.bridgealarm`. A conflicting test signature requires a different device or a deliberate reset of the development app. Uninstalling erases that app’s data. The development build includes a Pro preview with checkout and ads disabled. The inspected release bundle is unsigned.

For calendar alarms, enable calendar sync on the test phone, grant read access and select a calendar in Bridge. Check notification, exact alarm and full-screen permissions. An event must reach the phone first. Check actual playback with the screen locked.

### Local groups and iPhone

Use Node 26 with SQLite and Temporal. The [service guide](server/README.md) describes the single-instance Docker deployment, data retention and optional Google verification. The local starter clears the Google client ID. Android includes the optional HTTPS sign-in integration. The [native iPhone pilot](ios/README.md) uses Bridge credentials, EventKit and AlarmKit on iOS 26 or later.

```sh
./scripts/start-local.sh --check
(cd server && node --test)
export DERIVED_DATA="$(mktemp -d)"
./ios/check.sh
export BRIDGE_SIM_APP="$DERIVED_DATA/Build/Products/Debug-iphonesimulator/BridgeAlarm.app"
./scripts/start-local.sh
```

With the Android and iPhone builds present, the starter offers matching virtual phones. The Android preview needs a Google APIs system image for API 36 and JDK 17. The iPhone preview needs Xcode with an installed iOS 26+ simulator. On a machine without simulators, `./scripts/start-local.sh --server` starts the loopback service alone.

To prepare a Mac kit, stop the starter and run the following in the same shell. The destination must be new. The archive contains the debug apps, service and instructions for local testing. Keep it out of source control.

```sh
./scripts/package-beta.sh "$DERIVED_DATA/LocalKit" "$BRIDGE_SIM_APP"
```

## Checks and distribution

[Android CI](.github/workflows/android.yml) validates the Gradle wrapper, runs unit tests and lint, compiles device tests, checks the Room schema and verifies the development package and signature. Pull requests produce reports. A push to main also produces a development APK with checksums. A manual workflow run includes an unsigned bundle. Hosted debug keys can vary per run.

[The iPhone and service workflow](.github/workflows/preview.yml) builds the server and runs isolated tests on Linux. The Mac job checks iPhone logic, the simulator target and the unsigned device build. Neither workflow submits an app, deploys a server or runs the physical-device checks. See [verification steps](docs/verification.md) for the two-phone scenarios.

Use invented accounts, events and labels. Keep personal screenshots, database files, credentials, signing material and private logs out of contributions. Read the in-app disclosures in [English](app/src/main/assets/privacy-en.txt) or [Spanish](app/src/main/assets/privacy-es.txt).
