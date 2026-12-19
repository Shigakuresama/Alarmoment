#!/bin/bash
# waittap.sh "<text>" [seconds] : waits until the node exists, then taps it.
D=$(dirname "$0")
for i in $(seq 1 "${2:-15}"); do
  if "$D/ui.sh" | awk -F'|' -v q="$1" '$1==q||$2==q{f=1} END{exit !f}'; then exec "$D/tap.sh" "$1"; fi
  sleep 1
done
echo "TIMEOUT: $1"; exit 1
