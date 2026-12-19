#!/bin/bash
# run-test.sh <Class> <method> [method...] : runs isolated instrumented cases one by one and
# verifies each with scripts/verify-instrumentation.py. Prints PASS/FAIL per case.
# Build and install both APKs first. Set permissions (pm grant / appops) before calling.
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
D=$(dirname "$0"); cls=$1; shift
app=app.bridgealarm.dev; out=$(mktemp -d); rc=0
for m in "$@"; do
  "$D/e.sh" shell am instrument -w -r -e isolated yes -e class "app.bridgealarm.$cls#$m" \
    "$app.test/androidx.test.runner.AndroidJUnitRunner" > "$out/$m.txt"
  if python3 "$ROOT/scripts/verify-instrumentation.py" "$out/$m.txt" "$cls" "$m" >/dev/null 2>&1; then
    echo "PASS $m"
  else
    rc=1; echo "FAIL $m  (log: $out/$m.txt)"
    grep -m4 -E "stack=|at app.bridgealarm|OK \(0 tests\)" "$out/$m.txt"
  fi
done
exit $rc
