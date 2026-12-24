# Working on Alarmoment

Android alarm app (Kotlin/Compose, single `:app` module, namespace `app.bridgealarm`). This repository is public: never commit secrets, signing files, private emails or real calendar data.

Project skills in `.claude/skills/` hold the working procedures. Use them:

| Skill | When |
|---|---|
| `alarmoment-product-rules` | before changing copy, permissions, alarm display, bubbles, calendar or saved settings; when reporting to the owner |
| `alarmoment-quick-loop` | what to run after an edit, before a push and while GitHub tests |
| `alarmoment-build-env` | building, unit tests, lint |
| `alarmoment-emulator-qa` | verifying behavior on an emulator, instrumented tests, screenshots |
| `alarmoment-pr-workflow` | commits, PRs, CI, merging |
| `alarmoment-gemini-review` | a second opinion from Gemini (`agy`) |
| `alarmoment-preview-release` | GitHub preview APK |
| `alarmoment-play-submission` | Google Play bundle, notes and declarations |

Essentials: verify before claiming; keep English and Spanish copy together with `tr(en, es)`; test silently with fictitious data; merging, releasing and Play submission need the owner's approval for each version.
