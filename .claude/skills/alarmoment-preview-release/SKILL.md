---
name: alarmoment-preview-release
description: Use when publishing a signed Alarmoment preview APK as a GitHub pre-release so testers can download and install it. Covers version and tag naming, signing with the preview key from the macOS Keychain, checksums, bilingual notes and verifying the download.
---

# GitHub preview release

Publishing needs the owner's approval for this version (see `alarmoment-pr-workflow`). Build only from merged `main`.

## Conventions

| Item | Example |
|---|---|
| Tag | `v0.5.7-preview.1801` (Play code 18 × 100 + demo revision 1) |
| Title | `Alarmoment 0.5.7 · Android preview 1801` |
| APK asset | `Alarmoment-0.5.7-preview.apk` |
| Checksums | `SHA256SUMS.txt` |
| Optional | a demo `.mp4` (also usable as the Play declaration video link) |

Always pass `--prerelease`. The preview package is `com.alarmoment.myapp.preview`, signed with the same preview key every time so it **updates earlier previews in place and keeps alarms**. It cannot be installed over a Play build.

## Steps

```sh
set -eo pipefail
git switch main && git pull --ff-only
export JAVA_HOME=~/Library/BridgeAlarmTools/jdk PATH=$JAVA_HOME/bin:$PATH; source scripts/env.sh
# Groups need the sharing origin baked in. It lives only on this Mac (not in Git), in
# ~/.android/alarmoment/preview-origin. Stop if it is missing or empty.
ORIGIN=$(cat ~/.android/alarmoment/preview-origin)
[ -n "$ORIGIN" ] || { echo "Missing preview origin"; exit 1; }
export ALARMOMENT_ORIGIN="$ORIGIN"
# -PpreviewRelease makes the build itself refuse to run without the origin.
./gradlew -q -PpreviewRelease :app:assembleDemo
W=$(mktemp -d)
# Take the version from the build itself, never from an example.
V=$(aapt2 dump badging app/build/outputs/apk/demo/app-demo.apk | sed -nE "s/.*versionName='([0-9.]+)-preview'.*/\\1/p")
CODE=$(aapt2 dump badging app/build/outputs/apk/demo/app-demo.apk | sed -nE "s/.*versionCode='([0-9]+)'.*/\\1/p")
cp app/build/outputs/apk/demo/app-demo.apk $W/demo.apk

# Sign with the preview key. The password lives only in the Keychain, never printed or echoed.
umask 077; PF=$W/.p
/usr/bin/security find-generic-password -a com.alarmoment.myapp.preview -s com.alarmoment.myapp.preview -w > $PF
zipalign -c -P 16 4 $W/demo.apk
apksigner sign --ks ~/.android/alarmoment/alarmoment-preview.p12 --ks-type PKCS12 \
  --ks-key-alias alarmoment-preview --ks-pass file:$PF \
  --out $W/Alarmoment-$V-preview.apk $W/demo.apk
rm -f $PF
# Pass the file once: apksigner reads one line per password from the same file, and the
# PKCS12 key uses the keystore password. Repeating it as --key-pass fails with "end of file".

# Verify the signer and version
apksigner verify --print-certs $W/Alarmoment-$V-preview.apk | grep SHA-256
aapt2 dump badging $W/Alarmoment-$V-preview.apk | head -1     # versionCode=$CODE, package ...preview
(cd $W && shasum -a 256 Alarmoment-$V-preview.apk > SHA256SUMS.txt)
```

The preview signer's SHA-256 starts with `2e91378f` and ends `6b3016`. Stop if it differs: a different signer cannot update testers' installed copy.

Prove the in-place update on an emulator before publishing: install the previous preview, then the new one with `adb install -r`, and check that alarms survive. Also open **Groups** and check it does not say "Online sharing isn’t enabled in this build" (0.5.9 first shipped that way). A signed-out install shows sign-up; a signed-in one keeps its group view.

## Notes and publish

Write `$W/notes.md` with:
- a download link line
- "Android 9 and later · updates the previous preview in place and keeps your alarms"
- the English feature sections from `docs/releases/<version>-alarmoment.md`
- `---`
- the Spanish sections
- optional screenshots via `https://raw.githubusercontent.com/Shigakuresama/BridgeAlarm-Public/<tag>/docs/screenshots/<file>.png`

```sh
gh release create v$V-preview.$CODE --target "$(git rev-parse HEAD)" --prerelease \
  --title "Alarmoment $V · Android preview $CODE" --notes-file $W/notes.md \
  $W/Alarmoment-$V-preview.apk $W/SHA256SUMS.txt
curl -sIL "https://github.com/Shigakuresama/BridgeAlarm-Public/releases/download/v$V-preview.$CODE/Alarmoment-$V-preview.apk" | grep -iE "^HTTP|content-length" | tail -2
```

Expect `200` and the exact file size. Give the owner the release page link and say plainly what changed for them.

## Pitfalls

- `--target` must be the full SHA. A short one returns HTTP 422.
- A wrong Keychain account or service name returns nothing. `set -eo pipefail` makes that abort instead of signing with an empty password.
- `bundletool` rejects `env:` passwords; use `file:`. Delete password files immediately.
- The repository is public: no secrets, private emails or full device logs in notes or assets.
