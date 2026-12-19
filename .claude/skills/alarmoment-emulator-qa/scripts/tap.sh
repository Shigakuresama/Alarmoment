#!/bin/bash
# tap.sh "<exact text or content-desc>" : taps the center of the first matching node.
D=$(dirname "$0")
xy=$("$D/ui.sh" | python3 -c '
import sys,re
q=sys.argv[1]
for l in sys.stdin:
    t,d,b,p=l.rstrip("\n").split("|")
    if q in (t,d):
        a=list(map(int,re.findall(r"\d+",b))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break' "$1")
[ -z "$xy" ] && { echo "NOT FOUND: $1"; exit 1; }
"$D/e.sh" shell input tap $xy; echo "tapped $1 at $xy"
