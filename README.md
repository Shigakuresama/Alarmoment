# Bridge Alarm for Android

[![Android checks](https://github.com/Shigakuresama/BridgeAlarm-Public/actions/workflows/android.yml/badge.svg)](https://github.com/Shigakuresama/BridgeAlarm-Public/actions/workflows/android.yml)

Bridge Alarm turns selected Google Calendar events into alarms on your phone. You can also set an alarm by hand. Type a phrase, copy a code, or solve a calculation to dismiss it. The app supports English and Spanish.

<img src="app/src/main/res/drawable-nodpi/horizon.png" width="580" alt="The Bridge Alarm sunrise illustration">

## Try it

Download the development APK from a successful [Android workflow run](https://github.com/Shigakuresama/BridgeAlarm-Public/actions/workflows/android.yml) on `main`. Sign in to GitHub to download the build artifact. Unzip the archive, check the SHA-256 file, and use a test device.

The development app uses the package `app.bridgealarm.dev`. It installs alongside the regular app, with separate alarms and storage. Hosted runners generate fresh debug keys. A later build may require removing the previous development app, which erases its data. Avoid relying on test builds for time-critical alarms.

For calendar alarms, enable calendar sync on the device, grant calendar read access and choose a calendar in the app. Check notification, exact alarm and full-screen permissions. An event must reach the phone before Bridge Alarm can schedule it. Once scheduled, an alarm can ring offline. Always test the device with the screen locked.

## Build and verify

Use JDK 17, Android SDK Platform 36, Build Tools 35.0.0 and 36.0.0, Bash, Git and Python 3.9 or newer. Set `ANDROID_HOME` and `JAVA_HOME` if needed. Run these commands from a clean checkout.

```sh
./scripts/ci.sh
cd app/build/ci && shasum -a 256 -c SHA256SUMS.txt
```

The [workflow](.github/workflows/android.yml) validates the Gradle wrapper and runs Android unit tests, lint and a debug build on pull requests and pushes to `main`. It also checks the Room database schemas, test counts, APK signature and package name. See the test and lint reports on each run for details.

| Trigger | Files available in Actions |
| --- | --- |
| Pull request to main | Test and lint reports for three days |
| Push to main | Reports plus a development APK and SHA-256 checksums for five days |
| Run workflow manually | The same files plus an unsigned Android App Bundle for inspection |

Run `./scripts/ci.sh --bundle` locally to include that bundle. The public build has no store signing configuration. Publishing and store uploads are separate steps. Purchases are disabled. The development APK includes a Pro preview.

## Privacy

Use invented calendars and labels in test cases and issue reports. Calendar titles and challenge text can appear on a locked screen. Keep personal screenshots, credentials, signing keys and private logs out of contributions. Read the in-app disclosures in [English](app/src/main/assets/privacy-en.txt) or [Spanish](app/src/main/assets/privacy-es.txt).
