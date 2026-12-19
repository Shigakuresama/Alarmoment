#!/bin/bash
# ui.sh : one line per visible node -> text|content-desc|bounds|package
# uiautomator cannot see other apps' overlay windows (bubbles); use `dumpsys window windows` for those.
D=$(dirname "$0")
"$D/e.sh" exec-out uiautomator dump /dev/tty 2>/dev/null | python3 -c '
import sys,re,html
x=sys.stdin.read()
for m in re.finditer(r"<node [^>]*>",x):
    n=m.group(0)
    g=lambda k:(re.search(k+r"=\"([^\"]*)\"",n) or [None,""])[1]
    t,d=html.unescape(g("text")),html.unescape(g("content-desc"))
    if t or d: print("|".join([t,d,g("bounds"),g("package")]))'
