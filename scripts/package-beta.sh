#!/bin/bash
# Prepare a local-only Mac kit. No git history, database, secrets or account data.
set -euo pipefail
if [[ $# -ne 2 ]];then
  echo "Pass a new destination directory and the path to BridgeAlarm.app from the simulator build."
  exit 2
fi
mkdir "$1"
out=$(cd "$1" && pwd)
app=$(cd "$2" && pwd)
cd "$(dirname "$0")/.."
kit="$out/Bridge Alarm Local"
mkdir -p "$kit/server/test" "$kit/scripts"
(cd app/build/ci && shasum -a 256 -c SHA256SUMS.txt)
cp app/build/ci/Bridge-Alarm-dev.apk "$kit/"
cp scripts/start-local.sh "$kit/Start Bridge.command"
cp scripts/android-preview.sh "$kit/Open Android.command"
cp scripts/iphone-preview.sh "$kit/Open iPhone.command"
cp scripts/check-local.mjs scripts/seed-emulator.sh "$kit/scripts/"
chmod +x "$kit/scripts/seed-emulator.sh"
cp server/*.mjs server/Dockerfile server/.dockerignore server/package.json server/README.md "$kit/server/"
cp server/test/*.mjs "$kit/server/test/"
cp app/src/main/res/drawable-nodpi/horizon.png "$kit/Horizon.png"
sed 's|../app/src/main/res/drawable-nodpi/horizon.png|Horizon.png|' docs/mac-kit.html > "$kit/Start here.html"
ditto --norsrc "$app" "$kit/BridgeAlarm.app"
chmod +x "$kit/"*.command
(
  cd "$kit"
  "./Start Bridge.command" --check
  "./Open iPhone.command" --check
  find . -type f ! -name .DS_Store -exec shasum -a 256 {} + | LC_ALL=C sort -k2 > ../kit-checksums.txt
  mv ../kit-checksums.txt SHA256SUMS.txt
  shasum -a 256 -c SHA256SUMS.txt >/dev/null
)
(
  cd "$out"
  COPYFILE_DISABLE=1 zip -Xqry "Bridge-Alarm-Local.zip" "Bridge Alarm Local" -x '*/.DS_Store' '*/._*'
  unzip -tq "Bridge-Alarm-Local.zip"
  shasum -a 256 "Bridge-Alarm-Local.zip" > SHA256SUMS.txt
)
echo "Local kit ready in $out"
