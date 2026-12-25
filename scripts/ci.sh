#!/usr/bin/env bash
# The development and side-by-side preview APKs use the debug signer. The Play bundle stays unsigned.
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=scripts/env.sh
. scripts/env.sh

tasks=(:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest)
case "$*" in
  "") ;;
  --bundle) tasks+=(:app:assembleDemo :app:testReleaseUnitTest :app:lintRelease :app:bundleRelease) ;;
  *) echo "Usage: $0 [--bundle]" >&2; exit 2 ;;
esac

# Every emulator test case must belong to exactly one CI part.
python3 scripts/check-emulator-shards.py
# The assistant answers from the app's own help.
python3 scripts/app-guide.py --check

./gradlew --no-daemon --console=plain "${tasks[@]}"

if [[ -n "$(git status --porcelain --untracked-files=all -- app/schemas)" ]]; then
  echo "Review and commit Room schema changes before publishing a test build." >&2
  git status --short --untracked-files=all -- app/schemas
  exit 1
fi

apk=app/build/outputs/apk/debug/app-debug.apk
apksigner verify "$apk"
badging=$(aapt2 dump badging "$apk")
grep -q "^package: name='app.bridgealarm.dev'" <<<"$badging"

if [[ "$*" == "--bundle" ]]; then
  version_code() {
    sed -n "s/^package: .*versionCode='\([0-9][0-9]*\)'.*/\1/p"
  }
  base_code=$(version_code <<<"$badging")
  demo=app/build/outputs/apk/demo/app-demo.apk
  apksigner verify "$demo"
  badging=$(aapt2 dump badging "$demo")
  grep -q "^package: name='com.alarmoment.myapp.preview'" <<<"$badging"
  demo_code=$(version_code <<<"$badging")
  if [[ -z "$base_code" || -z "$demo_code" ]] || (( demo_code / 100 != base_code || demo_code % 100 == 0 )); then
    echo 'Expected a preview revision above the matching base code.' >&2
    exit 1
  fi
  # Keep the distinguishing word visible even when a launcher truncates the label.
  grep -Fxq "application-label:'Demo · Alarmoment'" <<<"$badging" || {
    echo 'Expected a distinct launcher label for the side-by-side preview.' >&2
    exit 1
  }
  # Demo and Play both offer the opt-in alarm screen over another app.
  # verify-play.py enforces the release allowlist on the actual bundle.
  grep -Fq "uses-permission: name='android.permission.SYSTEM_ALERT_WINDOW'" <<<"$badging" || {
    echo 'Missing the optional alarm presentation permission in Demo.' >&2
    exit 1
  }
  if grep -Eq 'PACKAGE_USAGE_STATS|com.android.vending.BILLING|permission.AD_ID' <<<"$badging"; then
    echo 'A development permission leaked into the standalone preview.' >&2
    exit 1
  fi
fi

python3 - "$@" <<'PY'
from hashlib import sha256
from pathlib import Path
from shutil import copyfile
import sys
from xml.etree import ElementTree
from zipfile import ZipFile

build = Path("app/build")
variants = ["Debug", "Release"] if "--bundle" in sys.argv else ["Debug"]
for variant in variants:
    reports = build / "test-results" / f"test{variant}UnitTest"
    suites = [ElementTree.parse(p).getroot() for p in reports.glob("TEST-*.xml")]
    count = sum(int(s.attrib["tests"]) for s in suites)
    if not count or any(int(s.attrib[k]) for s in suites for k in ("errors", "failures", "skipped")):
        sys.exit(f"Expected a nonempty {variant} suite without failures, errors or skips.")
    print(f"{count} {variant} unit tests passed.")
print("Debug APK signature and package verified.")

outputs = {"Alarmoment-dev.apk": build / "outputs/apk/debug/app-debug.apk"}
if sys.argv[1:] == ["--bundle"]:
    aab = build / "outputs/bundle/release/app-release.aab"
    with ZipFile(aab) as archive:
        archive.getinfo("base/manifest/AndroidManifest.xml")
        if archive.testzip() or any(n.upper().startswith("META-INF/") and
                                    n.upper().endswith((".RSA", ".DSA", ".EC", ".SF"))
                                    for n in archive.namelist()):
            sys.exit("Expected an intact, unsigned release bundle.")
    outputs["Alarmoment-preview.apk"] = build / "outputs/apk/demo/app-demo.apk"
    outputs["Alarmoment-unsigned.aab"] = aab
    print("Unsigned release bundle checked.")

dest = build / "ci"
dest.mkdir(exist_ok=True)
# A local debug-only rerun must never include a bundle from a previous check.
for obsolete in ("Bridge-Alarm-dev.apk", "Bridge-Alarm-unsigned.aab", "Alarmoment-preview.apk", "Alarmoment-unsigned.aab"):
    (dest / obsolete).unlink(missing_ok=True)
with (dest / "SHA256SUMS.txt").open("w", encoding="ascii") as sums:
    for name, source in outputs.items():
        path = copyfile(source, dest / name)
        sums.write(f"{sha256(path.read_bytes()).hexdigest()}  {name}\n")
PY
