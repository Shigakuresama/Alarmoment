---
name: alarmoment-play-submission
description: Use when building the signed Alarmoment app bundle (AAB) and submitting it, its release notes or its policy declarations to Google Play closed testing through the Play Console in Chrome. Covers required environment, upload-key signing from the Keychain, verify-play.py, the large-file upload workaround and declaration pitfalls.
---

# Google Play submission

Submitting needs the owner's approval **for this version**. Submit only after the PR is merged and `main` CI is green. The owner is usually remote and can't click anything on the Mac, so the agent does the whole Play Console flow in Chrome itself (`mcp__claude-in-chrome__*`, where the owner is signed in).

## Facts

- Package `com.alarmoment.myapp`. The closed-testing track is **"Alpha"**, and managed publishing is off, so approved builds go live automatically.
- Release name: `Alarmoment <version> (<code>) · Closed beta`.
- Release-note languages: **en-US, es-419, es-ES, es-US**, each at most 500 characters.
- Testers join through `https://play.google.com/apps/testing/com.alarmoment.myapp`. Only that opt-in counts toward the production requirement of 12 testers for 14 days. Adding an email to a list is not an opt-in.

## Build, sign, verify

```sh
git switch main && git pull --ff-only
export JAVA_HOME=~/Library/BridgeAlarmTools/jdk PATH=$JAVA_HOME/bin:$PATH; source scripts/env.sh
export ALARMOMENT_ORIGIN=<approved public service origin> ALARMOMENT_SUPPORT=<public support address>   # BOTH, see docs/play-release.md
./gradlew -q :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease :app:bundleRelease

W=$(mktemp -d); V=0.5.7; CODE=18
set -eo pipefail; umask 077; PF=$W/.p
/usr/bin/security find-generic-password -a com.alarmoment.myapp -s com.alarmoment.myapp.upload -w > $PF
jarsigner -keystore ~/.android/alarmoment/alarmoment-upload.p12 -storetype PKCS12 -storepass:file $PF \
  -signedjar $W/Alarmoment-$V-$CODE.aab app/build/outputs/bundle/release/app-release.aab alarmoment-upload >/dev/null
rm -f $PF
jarsigner -verify $W/Alarmoment-$V-$CODE.aab | tail -1          # "jar verified."
ALARMOMENT_UPLOAD_SHA256=<public upload cert fingerprint> BUNDLETOOL_JAR=~/Library/BridgeAlarmTools/bundletool.jar \
  python3 scripts/verify-play.py --submission $W/Alarmoment-$V-$CODE.aab | tail -3
shasum -a 256 $W/Alarmoment-$V-$CODE.aab
```

`verify-play.py` checks the package, SDK levels, the **exact** permission and service sets, 16 KB page alignment, legal docs, the upload signature, the embedded origin and support address, and that the live service and policy pages respond. If you add a permission or service, update its REQUIRED lists in the same PR.
A bundle built without both environment variables fails with "Rebuild the bundle with the public service and contact".

## Upload in the Play Console (Chrome)

Steps: Alpha track → **Create new release** → upload the `.aab` → release name and notes → **Next** → fix errors → **Save** → Publishing overview → **Send changes for review**.

**The AAB is about 17 MB, but the browser file-upload tool takes at most 10 MB.** The working method:
1. `split -b 8500000 <aab> /tmp/p_`, and confirm `cat /tmp/p_* | shasum -a 256` matches.
2. With `javascript_tool`, add two hidden `<input type=file>` elements, and upload one part to each with `file_upload`.
3. In the page, join the parts into a `File` named like the AAB. Compute its SHA-256 with `crypto.subtle`, and **compare it with the local hash before continuing**.
4. Put it in the page's `.aab` input through a `DataTransfer`, then dispatch `change`.

Don't serve the file from localhost: it hung on a browser network prompt. Never create cloud storage or touch production infrastructure to host it.

**Release notes:** the textarea is pre-filled with a template, and leaving it causes "expected `</en-US>`" errors. Set the whole value with the native value setter, dispatch `input`, `change` and `blur`, and write one `<lang>…</lang>` block per language (Spanish text for all `es-*`). Confirm "Release notes provided for 4 of 4 languages". `document.querySelector('main')` is null on Play pages, so read `document.body.innerText`.

## Declarations (App content)

Keep these consistent with `docs/play-release.md`:
- exact alarms (`SCHEDULE_EXACT_ALARM`)
- full-screen intent (the core purpose is an alarm clock)
- foreground services: `mediaPlayback` for alarm sound, and `specialUse` for bubble reminders
- calendar disclosure
- `SYSTEM_ALERT_WINDOW`, described as opt-in only
- data safety

"You must let us know whether your app uses any Foreground Service permissions": open App content → Foreground service permissions. The special-use section appears only after a bundle with that service is uploaded. Fill it in:
- **Video link:** the demo `.mp4` attached to the GitHub preview release.
- **Description:** what it does, how the user turns it on, that it runs only while a reminder is active and never at boot, its silent notification with **Pause reminders**, why WorkManager can't do it, and that it never reads the screen or usage.

Re-check this text whenever bubble behavior changes. For example, persistent circles take taps and drags, so "taps pass through" is no longer true. A "missing native debug symbols" warning is expected and does not block.

## After submitting

The Publishing overview shows "Changes in review", and later "available to selected testers". Report the version, track and status to the owner in plain words. Device behavior, sound and Play pre-launch results are untested unless checked. Delete the temporary files (`$W`, split parts).
