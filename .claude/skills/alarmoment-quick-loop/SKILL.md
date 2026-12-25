---
name: alarmoment-quick-loop
description: Use when changing Alarmoment code and choosing what to build, test or wait for next - after an edit, before a push, while GitHub checks run, when a phone test fails, or when testing feels slow. Also for scripts/qa.py.
---

# The quick loop

`scripts/qa.py` answers each question with one command. It finds Java and Android, starts its own silent phones and prints only what failed.

| Question | Command | Takes about |
|---|---|---|
| Do the unit tests, lint and scripts pass? | `./scripts/qa.py quick` | 30 to 90 s |
| Do these phone tests pass? | `./scripts/qa.py test HomeViewsTest AlarmDisplayTest#turnedOnOpensTheChallengeOnce` | 1 min for one class, 2 min for three |
| Which phone tests can this change break? | `./scripts/qa.py affected`, and `--run` to run them | 1 s, then as above |
| Would every part on GitHub pass? | `./scripts/qa.py all` | 23 min, and twice that while the computer does something else. GitHub needs about 15 min for the same after a push |
| Does it work on Android 17? | `ALARMOMENT_ANDROID=37.0 ./scripts/qa.py test …`, or `all` before a release. "Android 17" in `docs/verification.md` has the setup | as above |
| Done with the phones | `./scripts/qa.py stop` | 20 s |

## The order

1. Write every edit of one behavior, and its test, before the first build. A build costs the same for one line as for ten files.
2. `qa.py test <its test>` until it passes. Put every test you need in one command: three phones share them.
3. `qa.py affected --run` once, when the behavior works.
4. Commit everything, then push. A hook of Claude Code runs `qa.py quick` first and stops the push when it fails. It checks the files in the folder, so a fix that you forgot to commit makes it pass too. The result is remembered, so running it yourself first costs nothing twice.
5. Start the next piece of work while GitHub tests. Run long commands in the background and let them report back.

`qa.py` tests a copy of the apps, so you can edit while it runs, and also build beside `test`. Don't build beside `all`: its four phones already need the whole computer, and slower ones fail tests that wait for a real alarm.

## What GitHub repeats

- It tests pull requests to `main` and `main` itself. A branch without a pull request, or with one to another branch, is not tested.
- The parts are skipped once these exact app and test files have passed: after a merge, or when a later push only changes documents, skills, `server/`, `ios/` or unit tests.
- Push when the work is ready to be judged. Every push that changes the app or its phone tests starts all the parts again.

## When a phone test fails

| What you see | Do |
|---|---|
| `Never saw “…”` and what the app showed instead | Read that list first. The picture of that moment is `app/build/reports/emulator/failed-<test>-<port>.png` |
| Another reason and lines of the app or test | Fix it. `app/build/reports/qa/<segment>-<class>.log` has everything else |
| It passes with its whole segment and fails alone | It relies on an earlier test. Start it with `openHome()`, or `connectStudio()` |
| It fails on GitHub only | "Flaky CI test triage" in `alarmoment-emulator-qa` |
| `another session is testing` or a command that waits | Another session has the phones. It goes on by itself |
| `The computer slept`, or a run that takes far longer than the table above | Nobody touched the code: closing the lid stops the phones. `pmset -g log \| grep -E ' (Sleep\|Wake) '` shows when. Run it again |

Look at a phone by hand only for what a test can't tell you, such as how a page looks. Put `shot("name")` in the test instead of tapping your way to the page again.
