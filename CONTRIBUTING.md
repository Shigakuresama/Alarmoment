# Working on Alarmoment for Android

Use JDK 17, Android SDK platform 36, Build Tools 36.0.0 and the checked-in Gradle wrapper. On macOS, set `JAVA_HOME` to a JDK 17 directory first. The environment script respects `ANDROID_HOME`. Keep signing material and `local.properties` outside Git.

```sh
source scripts/env.sh
./scripts/ci.sh --bundle
(cd app/build/ci && shasum -a 256 -c SHA256SUMS.txt)
```

If the shell lacks `shasum`, use `sha256sum -c SHA256SUMS.txt`. Run `./scripts/ci.sh` without the option for debug only. The full run builds both test and release configurations. It checks unit results, lint, the Room schema, test APK signatures and bundle packaging. The release bundle leaves signing to the owner.

| Gradle variant | Application ID | Intended use |
| --- | --- | --- |
| `demo` | `com.alarmoment.myapp.preview` | Side-by-side APK with optional unlocked-screen alarm access, no app usage access, and a separate signing identity |
| `release` | `com.alarmoment.myapp` | Google Play bundle, no checkout, ads, cross-app overlays or usage access |
| `debug` | `app.bridgealarm.dev` | Legacy development upgrades, synthetic calendar, optional cross-app reminders, Pro preview, device tests |
| `beta` | `app.bridgealarm` | Earlier beta identity with the development features, unsigned by default |

The internal Kotlin namespace remains `app.bridgealarm`. Android associates user data with the package ID. Updating an existing install also requires its signing identity. Never uninstall someone’s working alarm app to resolve a signing conflict.

## Exercise the app

Install `app/build/ci/Alarmoment-preview.apk` on a spare phone. For automation, install the Google APIs system image for API 36 matching your CPU, Command-line Tools and Android Emulator. Hardware virtualization must be available. The emulator script creates its own empty device, runs the named cases and removes the temporary device when finished.

```sh
# Keep synthetic journeys separate from the hosted release.
./gradlew -PalarmomentOrigin= :app:assembleDebug :app:assembleDebugAndroidTest
./scripts/emulator-check.sh
```

For one test, or only those that a change can break, use [qa.py](docs/verification.md#while-you-work).

Tests use a synthetic *Studio* calendar. They do not sign in to a real Google account. [Verification](docs/verification.md) covers manual alarm delivery, upgrades, two-device tests and what each result means. Keep private calendar data, codes, usernames, tokens, full device logs and signing keys out of reports.

## Find the code

Android has one module. Sources live in `app/src/main/java/app/bridgealarm/`.

- `MainActivity.kt`, `Navigation.kt` and `Setup*.kt` handle first run, permissions and the four destinations.
- `Home.kt` and `AlarmHome.kt` present local schedule status. `ManualAlarmEditor.kt` edits personal alarms. `SchedulingPolicy.kt` orders the available slots.
- `CalendarFeed.kt` reads selected calendars. `RuleReview.kt` previews the changes. A failed read must preserve existing alarms. Include tests for repeated reads and moved events.
- `Engine.kt` serializes schedule mutations. `Store.kt` owns Room migrations. Commit matching `app/schemas/` changes with each migration. `AndroidBridge.kt`, `BackupAlert.kt` and `RingActivity.kt` handle delivery.
- `GroupService.kt` coordinates HTTPS and local state. `GroupDraft.kt` tracks confirmation. Android and Node read the same fixture in `contracts/fixtures/`.
- `server/legal/` supplies the English and Spanish policy and terms in Android and on the website. Use `tr(en, es)` or the nearby resource convention for interface text.

Use four-space Kotlin indentation and JUnit 4 tests in `app/src/test/java/app/bridgealarm/`. Keep changes scoped. Describe the effect on users and evidence in each PR. Attach screenshots made with fictional events.

## Sharing and artwork

Follow [the hosted service guide](server/README.md) for Node 24, Neon Functions, PostgreSQL, Google sign-in and isolated service tests. Blank build settings intentionally keep network registration off. Configure an approved public origin and contact before building a connected release. Never use production data in a test suite.

To regenerate the icon, Android vectors, sunrise and Play feature graphic, install ImageMagick 7. From the repository root on macOS or Linux, run

```sh
npm install --prefix build/art-tools --no-save --no-audit --no-fund @resvg/resvg-js@2.6.2
NODE_PATH="$PWD/build/art-tools/node_modules" node scripts/artwork.cjs
```

Check [the Play release guide](docs/play-release.md) before submitting. The iPhone pilot remains a separate project under `ios/`. Its existing build and logic check is `./ios/check.sh`.
