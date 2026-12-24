---
name: alarmoment-pr-workflow
description: Use when committing, pushing, opening, reviewing or merging an Alarmoment pull request, or handling its CI checks and CodeRabbit comments. Covers branch and commit conventions, the docs to update with each feature, check names, and what needs the owner's approval.
---

# Commits, pull requests and merging

The repository is **public**. Never commit secrets, private emails, real calendar data, device logs or signing files.

## Approval rules

- Committing, pushing and opening a PR for agreed work is fine.
- **Merging, publishing a GitHub release and submitting to Google Play each need the owner's approval for that specific version.** Approval for one version does not cover the next. Never infer permission from having access.
- Merge only after every required check passes. If you merge despite an unrelated flaky check, say so explicitly, and wait for `main` CI to go green before any Play submission.

## Branches and commits

- Branch: `claude/<short-slug>` from an up-to-date `main`. Keep unrelated work on separate branches.
- Commit subject: imperative and sentence case, with no prefix and no trailing period. For example: "Open the alarm over apps without full-screen notification access".
- The body explains the user-visible effect and why. End it with the attribution trailer the harness provides; never include model names.
- Fix review findings in **new commits**, without amending or force-pushing shared history.

```sh
git switch -c claude/<slug>
git add -A && git commit -q -F - <<'EOF'
<Imperative subject>

<What changes for the person using the app, and why.>

<attribution trailer>
EOF
git push -u origin claude/<slug>
gh pr create --base main --title "<imperative>" --body-file /tmp/pr.md
```

The PR body covers what changes (user-visible), how it works, and test evidence (which emulator, which tests, screenshots with fictitious data). End it with the attribution line the harness provides.

## Update with every feature

- `docs/releases/<version>-alarmoment.md`: English **and** Spanish sections.
- `docs/play-release.md`: declaration impacts, such as new permissions or foreground-service behavior.
- `docs/verification.md`: manual checks.
- `scripts/emulator-check.sh`: register each instrumented Kotlin `@Test` in the appropriate segment with its screenshots and independent setup. Run `python3 scripts/check-emulator-shards.py --list`. It checks named methods, segment order, assignment and the matrix. Reserve `OFFLINE_EXCEPTIONS` for specific methods that require hosted accounts, a connected build or separate upgrade fixtures. Remove stale entries.
- `scripts/verify-play.py`: the REQUIRED permission and service lists, when the manifest changes.
- `app/build.gradle.kts`: `versionCode` + `versionName` once per release, not per PR.

## 0.5.11 review checklist

Gradle and the 0.5.11 (22) release notes are aligned at 0.5.11 (22) (demo preview 2201). Verify the actual package version and distribution before reporting a release. (See also `docs/releases/0.5.11-alarmoment.md` and `docs/releases/0.5.10-alarmoment.md`.)

- Check personal edit locks, the seven-day bypass notice and protocol 1 partner check-ins. Cover code delivery, confirmation, missed windows, partner cancellation and the 72-hour limit. Before deploying the updated service, apply outstanding migrations in order through `server/migrations/003-accountability.sql` for `cheated_until`.
- Inspect the Play release manifest. Exclude the accessibility service and device-admin receiver. Keep only optional copyable ADB / Wireless Debugging reliability commands for Doze and app-ops. Demo and Debug can offer the disclosed Accessibility Guard and native Device-Owner Lock Task mode.
- Test alarm and preview output (Default, Speaker, Bluetooth and speaker fallback), on-device profiles and direct `AMPRIV1:` card exchange without server database storage. Keep real profile data and private cards out of PRs.
- Verify illustrated Tips filters, examples and Back navigation in both languages. For the PR #24 redo, test the eligible in-place upgrade, explicit choices, new installs and bubbles-only access. See `docs/verification.md`.

## Checks

```sh
gh pr checks <N>
gh pr checks <N> --watch --interval 60
gh run rerun <run-id> --failed             # infrastructure failures only
```

| Check | Notes |
|---|---|
| Tests, lint and build | unit tests, lint, schema, signatures |
| Build test APKs | `build-apks` assembles the offline Debug and instrumentation APKs once for every part. When these exact files already passed, it says so and the parts are skipped |
| Android 16 journeys and offline alarm delivery | the one that counts: passes when every `Android 16 journeys, part N` passed, now or in an earlier run with the same files |
| Isolated accounts and schedule checks | server/accounts |
| Check Swift rules, simulator and unsigned iPhone builds | `ios/` |
| qlty check | style; can say "issues" and still pass |
| CodeRabbit | review comments; may show "skipping" |

Read CodeRabbit and other review comments:

```sh
gh api repos/Shigakuresama/Alarmoment/pulls/<N>/comments --jq '.[] | "\(.user.login) \(.path):\(.line)\n\(.body[0:900])\n---"'
gh pr view <N> --json reviews --jq '.reviews[] | "\(.author.login) \(.state)\n\(.body[0:1500])"'
```

Verify each comment against the code before changing anything. Some were real (a revoked permission leaving an opt-in on, stale "inside Alarmoment" copy), and some were not.

A class that fails gets one more try, except the ones that prove an alarm rings (`never_again` in `scripts/emulator-check.sh`). `gh run view <run-id>` lists every class that needed it under ANNOTATIONS. Name it in the PR, and look into it if it comes back.

## Merge

```sh
gh pr merge <N> --merge --match-head-commit "$(gh pr view <N> --json headRefOid -q .headRefOid)"
git switch main && git pull --ff-only
```

Before publishing anything built from it, confirm the build came from the merged tree (`git rev-parse HEAD^{tree}`).

## Harness quirks

- Some `git push` / `gh` calls are blocked once with "Repeat the identical Bash call". Repeat it exactly.
- `gh release create --target` needs the **full** 40-character SHA; a short one returns HTTP 422.
- To show a PR page in the owner's browser pane, ignore any failure of: `~/.config/iterm2/it2 session set-var --peer-name Browser user.browserURL '<URL>'`.
