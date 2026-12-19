---
name: alarmoment-gemini-review
description: Use when asked to work with, consult or get a review from Gemini ("Gemini neon", Antigravity, agy) on an Alarmoment design, diagnosis or diff. Gives the headless agy invocation that works, the prompt scaffold, the tool-permission failure and how to triage Gemini's findings.
---

# Second opinion from Gemini (`agy`)

"Gemini neon" means the model `gemini-4-neon-high` in the Antigravity CLI (`agy`, at `~/.local/bin/agy`; `agy models` lists the others).

## The invocation that works

Headless mode cannot approve tools. Gemini tries to read files or run commands, and the run then returns **nothing** or:
`jetski: no output produced — a tool required the "command" permission that headless mode cannot prompt for…`
So inline everything it needs and forbid tools. Never use `--dangerously-skip-permissions`, and never give it write access.

```sh
D=$(mktemp -d)
{
  echo "Do not use any tools or commands; everything you need is inline below. Answer in text only."
  echo
  echo "Review this Android (Kotlin/Compose, targetSdk 36) diff for real bugs only."
  echo "Goal: <what the change must achieve and the rules it must keep>."
  echo "Check: <specific risks, e.g. state after returning from Android settings, process death>."
  echo "Be concrete and brief; say none if none."
  git show HEAD -- app/src/main        # or: git diff main...HEAD; or source files with ===== path ===== headers
} > $D/p.txt
cd $D && agy -p "$(cat p.txt)" --model gemini-4-neon-high --mode plan --sandbox --print-timeout 900s > out.txt 2>&1; cat out.txt
```

Give the Bash call a long timeout (about 16 minutes), or run it in the background for large prompts. About 76 KB inline worked and took 1–3 minutes.

## When to use it

1. **Design or diagnosis, before building.** Example: "every part of the takeover is gated on X; is that the cause, and what else could block it on Samsung Android 14–16?" This found real P0 issues: hidden windows that should be removed rather than made transparent, keyboard insets, and a Play declaration conflict.
2. **Diff review, before pushing or merging**, alongside the PR's CodeRabbit review.

## Triage: verify every claim

Gemini is often right and sometimes confidently wrong. For each point, check the code or the platform docs, then adopt or reject it. Tell the owner which points were adopted, which were rejected, and why.

| Claim | Outcome |
|---|---|
| Drop the full-screen-intent gate from the over-apps takeover | Real. It was the bug. |
| Add `FLAG_ACTIVITY_NO_USER_ACTION` so a video app's picture-in-picture doesn't cover the alarm | Real. Adopted. |
| The new test fails before Android 14 | Real. Added `Assume`. |
| The setup page's Continue must record "off" | Real. Adopted. |
| The Home prompt doesn't save the choice after the settings return | Wrong. It already did. |
| `isVisible` mask semantics and a 15-second lag | Rejected after checking. |
