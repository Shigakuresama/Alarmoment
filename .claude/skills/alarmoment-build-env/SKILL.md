---
name: alarmoment-build-env
description: Use when building, unit-testing or linting the Alarmoment Android app, or when Gradle, Java, adb or the Android SDK "isn't found". Gives the exact environment setup, Gradle task sets, build variants and the pitfalls that broke builds before.
---

# Build, unit tests and lint

## Environment (every new shell)

A session hook runs this for you, and so does `scripts/qa.py`. In a shell without them:

```sh
source scripts/env.sh   # JAVA_HOME, ANDROID_HOME, platform-tools, emulator, build-tools 36.0.0, cmdline-tools
```

There is no system Java. Without `env.sh`, Gradle says "SDK location not found" or "Unable to locate a Java Runtime".
`local.properties` and every signing file stay out of Git (`.gitignore` covers them).

## Task sets

`./scripts/qa.py quick` runs the unit tests, lint and script checks, and skips them when the same files already passed. See `alarmoment-quick-loop`. For anything else:

```sh
# Fast compile check
./gradlew --console=plain -q :app:compileDebugKotlin

# Unit tests + lint (what "Tests, lint and build" checks first)
./gradlew --console=plain -q :app:testDebugUnitTest :app:lintDebug

# APKs for instrumented tests. A blank origin keeps synthetic tests off the hosted service.
./gradlew --console=plain -q -PalarmomentOrigin= :app:assembleDebug :app:assembleDebugAndroidTest

# Same checks GitHub runs (schema check, signature checks, SHA256SUMS in app/build/ci)
./scripts/ci.sh            # debug
./scripts/ci.sh --bundle   # adds demo APK + unsigned release bundle
```

Read results instead of trusting the exit code:

```sh
grep -l "<failure" app/build/test-results/testDebugUnitTest/*.xml   # empty = no failing unit test
grep -c 'severity="Error"' app/build/reports/lint-results-debug.xml
```

## Variants and package IDs

| Variant | Package | Used for |
|---|---|---|
| `debug` | `app.bridgealarm.dev` (tests: `app.bridgealarm.dev.test`) | emulator tests |
| `demo` | `com.alarmoment.myapp.preview` | GitHub preview APK |
| `release` | `com.alarmoment.myapp` | Google Play bundle |
| `beta` | `app.bridgealarm` | legacy beta upgrade path |

They are different installed apps: permissions such as Display over other apps are per package.
Version: `app/build.gradle.kts` `versionCode`/`versionName`. The demo build's code is `versionCode × 100 + demoRevision` (for example 17 → 1701). Reset `demoRevision` to 1 when the Play code changes.
The release build needs `ALARMOMENT_ORIGIN` and `ALARMOMENT_SUPPORT` exported (see the `alarmoment-play-submission` skill).

## Pitfalls that happened

- **Stale test APK.** If one Gradle task fails (for example a unit test), Gradle stops before rebuilding the androidTest APK. Instrumented runs then use the old APK and report `OK (0 tests)` or false failures. Rebuild after every fix, then reinstall both APKs.
- Room schema changes must be committed under `app/schemas/`, or `ci.sh` fails.
- Lint `NewApi`: guard API-30 calls even in `onDestroy` (`if (Build.VERSION.SDK_INT >= 30)`).
- Inside `TextView.apply { }`, `id` means `View.id`. Rename your own property.
- zsh: never name a variable `path` (it clobbers `PATH`). `--include=*.kt` globs error with "no matches found", so quote them. `set -- $var` does not word-split, so use a function with arguments.
- Installing over a build with another signer or a higher version fails. Uninstall the *test* packages only, or use a fresh emulator. Never uninstall someone's real alarm app.
- A transient CI download failure (for example a KSP plugin): `gh run rerun <run-id> --failed`.
