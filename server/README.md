# Alarmoment sharing on Neon

Personal alarms do not require a server. For adults who choose Groups, a [Neon Function](https://neon.com/docs/compute/functions/deploy) serves the website and API over HTTPS in the same region as a dedicated PostgreSQL database. No computer at home needs to stay on. Each Android phone registers its own alarms. The service coordinates consent, changes, acknowledgments and one-use codes.

The Android client starts with Groups disconnected. It checks a date locally and discards it. The app remembers only the access mode on that device. Skipping the question or being under 18 leaves personal tools available without a network request to the sharing service. The adult path displays safety information before it connects. This is a self-declared age screen. It cannot verify a person's identity or protect an unlocked adult session left open for another user.

## Hosting and cost

[Neon Free](https://neon.com/pricing) includes 100 compute unit hours per project per month. Continuous activity at 0.25 compute units for 30 days would use 180 hours. Keep scale to zero enabled and check the project's compute, storage, transfer and function limits before expanding a test. What counts is how often the database wakes, not how many requests arrive, because it stays active for five minutes after the last one. Phones with nothing to report therefore look for changes within the same ten minutes: once a day with [messages](#messages-when-something-changes), every three hours without. Versions up to 0.5.15 keep asking every 15 minutes. If capacity runs out, codes and updates can be delayed. Previously registered alarms can still ring on each phone. Do not upgrade the project automatically.

## Connect a hosted environment

1. Select the intended project, branch, database and role in Neon. Give staging its own data. In an **empty** database, run [001-init.sql](migrations/001-init.sql) once. The transaction creates the schema and the private value used for friend codes. Never replay it in an initialized database or on cold start.
   Apply [002-cloud-backups.sql](migrations/002-cloud-backups.sql) for account-owned encrypted backups, [003-accountability.sql](migrations/003-accountability.sql) for the account’s `cheated_until` timestamp, [004-premium-ai.sql](migrations/004-premium-ai.sql) for premium AI and [006-push-messages.sql](migrations/006-push-messages.sql) for the time and address of each signed-in phone before deploying this version. Existing databases need only the outstanding migrations in order. Never re-run the bootstrap on existing accounts.
2. Use Node.js 24 from this directory. Set `ALARMOMENT_SUPPORT` to the public support address. Leave `GOOGLE_CLIENT_ID` unset for password-only access. The bundle contains the public pages and function code. It excludes the database connection, operator tool and tests.

   ```sh
   npm ci --ignore-scripts --no-audit --no-fund
   npm run bundle
   ```

3. Deploy only `dist/neon/index.mjs` to the linked project as a Node 24 Neon Function. The Neon CLI equivalent for the prebuilt folder is `neon functions deploy alarmoment --src dist/neon --no-bundle --wait`. Check the target first. Neon supplies `DATABASE_URL` at runtime. Use the same Google setting at build and runtime. If enabling Google, configure the Web ID in the function environment as well. Redeploy after changes.
4. Check `GET /health` anonymously and after an idle period. Expect HTTP 200, `ok=true`, `protocol=1`, the matching terms version and the intended `google` flag. The app waits for a successful check before showing registration. The API limits requests across instances and by account or session. It does not trust caller-supplied client address headers.
5. Open `/privacy`, `/terms`, `/delete-account` and the same paths under `/es`. Check the support address, deletion flow, retention, backup settings and moderation process. Test only with designated accounts. Use the public links in Play Console.
6. Set the Android values below, build, and run the [two-phone checklist](../docs/verification.md#two-android-phones-and-hosted-staging) against staging. Repeat on a release track with designated accounts. The client requires the exact HTTPS origin without redirects. A host change needs a new build and a fresh sign-in.

| Value | Where it goes | Purpose |
| --- | --- | --- |
| `DATABASE_URL` | Neon runtime only | Private PostgreSQL connection supplied by Neon. The function validates the TLS certificate. |
| `ALARMOMENT_SUPPORT` | Function build and Android build | The same public address in both languages. |
| `GOOGLE_CLIENT_ID` | Optional function build and runtime | The public Web OAuth client ID. Leave unset to disable Google. |
| `ANTHROPIC_API_KEY` | Optional function runtime only | Private Claude API key for premium AI. Without it the AI actions answer that they are off. Give it its own workspace with a spend limit. |
| `FIREBASE_ACCOUNT` | Optional function runtime only | Private service account key, as JSON, that may send messages. Without it phones look for changes more often. |
| `FIREBASE_APPS` | Optional function runtime only | The public values a phone needs to register with that project. See [Messages](#messages-when-something-changes). |
| `ALARMOMENT_ORIGIN` | Android build | Exact public HTTPS origin, lowercase with no path, port or trailing slash. Leave blank for a personal preview. |

Android also accepts `-PalarmomentOrigin` and `-PalarmomentSupport`. Keep database credentials, signing keys and OAuth secrets out of Android and public assets.

## Google sign-in

Use one Google Cloud project for the Android and Web clients. If the cloud project changes, existing Google associations need a continuity plan.

1. Configure the Google Auth Platform app name, audience, support email, homepage, privacy policy, terms and developer contacts. Start with designated test users. [Verify the production brand and authorized domains](https://developers.google.com/identity/protocols/oauth2/production-readiness/brand-verification) as Google requires. Confirm ownership of any production domain. An automatically assigned hosting URL alone cannot prove domain ownership.
2. Create an **Android** OAuth client for `com.alarmoment.myapp`. Use the **SHA-1 fingerprints of the Play app signing certificates** for Play-delivered installs. Register one client per package and certificate pairing. For [quantum-ready signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en), use both current keys and the earlier classical certificate for older devices. Register additional test packages and signing certificates separately. The side-by-side preview uses `com.alarmoment.myapp.preview`, and development uses `app.bridgealarm.dev`. See [Google’s client authentication guide](https://developers.google.com/android/guides/client-auth).
3. Create a **Web application** OAuth client. Add the exact HTTPS site origin for the browser deletion flow under [Authorized JavaScript origins](https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid). Configure its public ID as `GOOGLE_CLIENT_ID`. Use no secret in the browser or app.
4. [Android Credential Manager](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation) receives the Web ID and a fresh challenge from the service. The function [verifies the ID token](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token), including the signature, issuer, audience, time and single-use challenge. It stores a fingerprint of the Google account identifier. It does not use email for account matching. Calendar access stays a separate Android permission. No Google Calendar API key is required.
5. Test a first registration, cancellation, return sign-in, linking from an existing password account, switching phones, reauthentication and deletion from Android and the browser. Use a Play-installed build for the final check. The automated identity tests use synthetic keys and cannot attest to a real OAuth configuration.

### When someone changes phones

Android uses [Restore Credentials](https://developer.android.com/identity/sign-in/restore-credentials-implementation) for a supported device transfer or encrypted backup. The app writes a single-use transfer credential using the `largeBlob` extension. The service stores a fingerprint. It can be redeemed only while the original session is valid. The new session is renewed by use like any other, but it does not replace a fresh login for deleting the account, linking Google or the online backup. An offline former phone can keep an old schedule. Sign out while online before handing over a device.

This extension requires Google Play services 26.43 or newer on Android 9 or later. Check an actual phone-to-phone transfer and an encrypted cloud restore for both sign-in methods. Confirm ordinary login still works with unavailable services, an old transfer or an expired session. Check that a signed-out account stays signed out and that no calendar permission or personal alarm transfers through the service.

## Messages when something changes

With a Firebase Cloud Messaging key, the service tells the phones of the other members that something changed ([push.mjs](push.mjs)). The message holds no name, title, time or code. The phone then asks this service what is new. A message that cannot be sent never fails the change behind it. Cloud Messaging is free and needs no billing account.

1. Use a Firebase project without Google Analytics, and check that its Firebase Cloud Messaging API (V1) is on.
2. Add an Android app for each package that should get messages: `com.alarmoment.myapp` and `com.alarmoment.myapp.preview`. No `google-services.json` belongs in the app or in this repository. A signed-in phone receives the public values from the service, so nothing contacts Firebase before an adult signs in.
3. Create a service account with only the role **Firebase Cloud Messaging API Admin**, and a JSON key for it. Set the whole JSON as `FIREBASE_ACCOUNT` in the function environment.
4. Set `FIREBASE_APPS` to the public Android API key and app IDs of that project: `{"key":"…","apps":{"com.alarmoment.myapp":"1:…:android:…","com.alarmoment.myapp.preview":"1:…:android:…"}}`.
5. Redeploy. A mistake in either value turns messages off and leaves a line in the function log. That includes a key that does not look like one from Firebase, because the app cannot register with it.

The service keeps one address for each signed-in phone. While it has none, its replies carry the public values, and once it has one they say `push: true`. Only then does the app promise that changes arrive on their own. The address ends at sign-out, when the account moves to another phone, and with the account. An address that Firebase no longer knows, or that was made for another project, is removed too, and its phone receives the settings again.

A phone that sends `next: true` learns when to look for changes again. Its reports count as scheduled until two hours after that time, and replies carry this as `until`. Versions up to 0.5.15 do not ask. They count a report for 30 minutes, so for them a phone that keeps its times always looks recent.

## Sharing an alarm

An organizer can invite up to nine other adults by username. Each person uses a separate account, accepts the terms and decides whether to join. An invitation alone schedules nothing. In a larger group the organizer controls the alarms and sees each response. A guest sees the organizer and their own status. Guests can leave independently. The organizer can remove a guest. Each phone registers the time with Android, then reports the outcome. Check the count of scheduled phones for the same time and revision before relying on the alarm. Each person controls their own snooze and stop. A disconnected phone may keep an earlier alarm until it reconnects.

- **Two-person groups.** The creator controls Add, Connect, Edit and Delete permissions. Either person can leave. Wait for **Scheduled on both**. Shared calendar feeds send matching times, lead intervals and group-specific keys. Calendar titles, names, locations, participants and challenge answers stay on the device.
- **Standard friend check-in.** Only the requesting phone rings. The helper accepts ahead of time and can send the six-digit code when due. The code expires after use or 30 minutes. Five verification attempts are allowed. The backup challenge opens after two minutes and the safety exit remains available.
- **Strict friend check-in (protocol 1).** A two-person group can opt in with `strict: true`, `checkinIntervalMs`, `responseWindowMs` and optional `lockEditsBeforeMs` on `requestCheck`. The partner can reset the interval with `confirmPartner`, share the code or cancel. A missed response window releases the requester without penalty. The check lasts at most 72 hours. The standard backup and skip actions are unavailable. A requester’s `reportCheat` shares the reason with the partner and sets the requester's own `cheatedUntil` to at least seven days after the report. Account snapshots include this epoch timestamp in milliseconds, initially zero.
- **Delivery.** A phone with Google Play services gets a message when something changes, usually within a minute, if [messages](#messages-when-something-changes) are set up. Any other phone looks every three hours. Both depend on Android power and network conditions. Open Groups on both phones to refresh invitations, times and status at once. That page checks frequently during a due check-in and slows down to about once a minute on an idle screen. Do not rely on instant delivery, particularly for last-minute changes.

## Premium AI

An account with a premium grant can ask for alarm and bubble reminder drafts and for answers about the app (`aiAssist`), typeable phrases (`aiPhrases`) and a wake-up suggestion (`aiDay`), and report a result (`aiReport`). With **AI phrasing** on, the phone asks for the phrases its next alarms need, and for those of the titles someone is looking at (`aiRings`): up to 10 titles per request, each with the phrases to avoid. Claude is asked to name what each title is about. Phrases that don’t give way to the ones that do, and those with a time or number missing from the title are dropped, so a title can get fewer than it asked for, or none. When no phrase shares a word with its title they all stay, because the title may be in another language. An older deployment rejects that action, and the phone keeps using its own phrases. The function sends the request to Claude ([model.mjs](model.mjs)) outside any database transaction and stores only a daily request count, with a limit of 60 per account. Sync replies carry `premium: true` for granted accounts.

`aiAssist` answers questions from [guide.mjs](guide.mjs), which `python3 scripts/app-guide.py` writes from the app’s own help, tips and tutorials. Run it after changing one of those. The checks fail while the guide is out of date. A phone that sends `version: 2` can receive reminders, a list to show (`list`, `day`) or a page to open (`open`). Lists hold no alarms: the phone fills them. Phones up to 0.5.14 send no version and get only alarms and a short note.

Grants are operator data. On the operator machine, `node operator.mjs grant NAME --apply` and `revoke NAME --apply` change them, and `ai-reports` lists reported results without account names for 30 days.

## Encrypted backups

Adults can save one current encrypted copy per account or choose a file provider. Encryption happens on the phone with a separate passphrase. The service stores ciphertext, the revision and date. There is no passphrase recovery. Restored alarms and reminder bubbles start paused. The copy excludes group state, calendar rules, imported media and login credentials. The user can delete the online copy independently. Deleting the account also removes it. A separately exported file remains under the user’s control.

## Operating the service

Native clients use `POST /v1` with JSON and an opaque bearer session after login. The same-origin browser form uses `/api/deletion` and fresh credentials. Password accounts use a username of 3–24 characters starting with a letter, followed by letters, digits or underscores, and a 12–128 character password. Password verifiers use salted scrypt. There is no email reset flow. A confirmed new login replaces a previous phone session. Each use renews a session, with one write a day at most, and it ends after 90 days without use. In-app deletion requires a login within the preceding ten minutes.

The service keeps operation IDs and fingerprints for seven days. Reconcile a lost response before replay. Retry only the identical request with the same ID while still within that window. A stale revision requires a new review. Rescheduling cannot undo a recorded stop. Limit access to database records, logs and backups. Never log request bodies, authorization headers, passwords or friend codes. See the [privacy text](legal/privacy-en.txt) and [group terms](legal/terms-en.txt) for retention and member controls.

**Report and block** immediately ends the relationship and prevents new invitations between those accounts. A human operator must monitor the report queue and the support inbox, investigate within the 30-day retention period and handle appeals. There is no public administrator route. On an authorized operator machine, supply the database connection privately and run these read commands from this directory.

```sh
node operator.mjs list
node operator.mjs inspect "$CASE_ID"
```

Only after an individual decision, `review CASE_ID dismiss --apply` records dismissal or `review CASE_ID restrict --apply` restricts the account and ends its active groups. These are arguments to `node operator.mjs`. Keep case information private. For an approved appeal, `restore ACCOUNT_ID SINCE_MS --apply` checks the matching restriction timestamp. It never reopens closed groups. Personal alarms, sign-in and account deletion remain available. With `FIREBASE_ACCOUNT` and `FIREBASE_APPS` in the environment as well, the phones concerned hear about a decision or a premium grant at once. Otherwise they see it the next time they look.

## Isolated verification

With Node 24 and Docker available, run from this folder.

```sh
npm ci --ignore-scripts --no-audit --no-fund
npm test
npm run build
```

Tests create temporary PostgreSQL storage, discard it on exit and ignore production connection settings. No local sharing service is used by the Android app. [Hosted tests](test/hosted.test.mjs) exercise independent function instances, service checks, lost responses, expiry, moderation and deletion. [Schedule tests](test/schedule.test.mjs) use the [same fixture as Android](../contracts/fixtures/alert-order.json). The public files are generated from [legal](legal) and [site](site). A static build by itself cannot enable sharing or Google sign-in.
