#!/usr/bin/env bash
# Runs the quick checks before a push. GitHub would report the same mistake many minutes later.
set -uo pipefail
input=$(cat)
command=$(jq -r '.tool_input.command // ""' <<<"$input")
grep -qE '(^|[;&|(]|[[:space:]])git([[:space:]]+-[Cc][[:space:]]+[^[:space:]]+)*[[:space:]]+push([[:space:]]|$)' <<<"$command" || exit 0
grep -qE '[[:space:]]push[[:space:]].*(--delete|--dry-run|-d[[:space:]])' <<<"$command" && exit 0

cd "$(jq -r '.cwd // "."' <<<"$input")" || exit 0
# The push can be for another checkout: "cd <folder> && ..." or "git -C <folder> push".
folder=.
if [[ $command =~ git[[:space:]]+-C[[:space:]]+[\"\']?([^\"\'[:space:]]+) ]] ||
  [[ $command =~ ^[[:space:]]*cd[[:space:]]+[\"\']?([^\"\'[:space:]\;\&]+) ]]; then
  folder=${BASH_REMATCH[1]/#\~/$HOME}
fi
root=$(git -C "$folder" rev-parse --show-toplevel 2>/dev/null) || exit 0
[[ -x $root/scripts/qa.py ]] || exit 0
if ! said=$("$root/scripts/qa.py" quick 2>&1); then
  # Exit code 2 stops the push and shows this to Claude.
  printf 'Not pushed: scripts/qa.py quick failed in %s. Fix this, then push again.\n%s\n' "$root" "$(tail -n 60 <<<"$said")" >&2
  exit 2
fi
