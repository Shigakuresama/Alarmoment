#!/usr/bin/env bash
# Public builds use the Android debug signer only for the development APK.
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=scripts/env.sh
. scripts/env.sh

tasks=(:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest)
case "$*" in
  "") ;;
  --bundle) tasks+=(:app:bundleRelease) ;;
  *) echo "Usage: $0 [--bundle]" >&2; exit 2 ;;
esac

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

python3 - "$@" <<'PY'
from hashlib import sha256
from pathlib import Path
from shutil import copyfile
import sys
from xml.etree import ElementTree
from zipfile import ZipFile

build = Path("app/build")
suites = [ElementTree.parse(p).getroot() for p in
          (build / "test-results/testDebugUnitTest").glob("TEST-*.xml")]
count = sum(int(s.attrib["tests"]) for s in suites)
if not count or any(int(s.attrib[k]) for s in suites for k in ("errors", "failures", "skipped")):
    sys.exit("Expected a nonempty test suite without failures, errors or skips.")
print(f"{count} unit tests passed. Debug APK signature and package verified.")

outputs = {"Bridge-Alarm-dev.apk": build / "outputs/apk/debug/app-debug.apk"}
if sys.argv[1:] == ["--bundle"]:
    aab = build / "outputs/bundle/release/app-release.aab"
    with ZipFile(aab) as archive:
        archive.getinfo("base/manifest/AndroidManifest.xml")
        if archive.testzip() or any(n.upper().startswith("META-INF/") and
                                    n.upper().endswith((".RSA", ".DSA", ".EC", ".SF"))
                                    for n in archive.namelist()):
            sys.exit("Expected an intact, unsigned release bundle.")
    outputs["Bridge-Alarm-unsigned.aab"] = aab
    print("Unsigned release bundle checked.")

dest = build / "ci"
dest.mkdir(exist_ok=True)
# A local debug-only rerun must never include a bundle from a previous check.
(dest / "Bridge-Alarm-unsigned.aab").unlink(missing_ok=True)
with (dest / "SHA256SUMS.txt").open("w", encoding="ascii") as sums:
    for name, source in outputs.items():
        path = copyfile(source, dest / name)
        sums.write(f"{sha256(path.read_bytes()).hexdigest()}  {name}\n")
PY
