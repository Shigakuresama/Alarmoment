# Alarmoment sharing on Vercel

Personal alarms and calendar rules work without an account. For Groups, serve this folder over HTTPS on Vercel and keep records in a dedicated Neon PostgreSQL database. Each phone schedules its own alarms. The service coordinates consent, times, receipts and friend codes. It does not ring the phones directly. The app never needs an address entered by the user or a computer left running at home.

Start with the password option. Google sign-in can be enabled later. The repository contains no deployed address, provider credentials or default user accounts.

## Hosting and cost

An existing [Vercel Pro](https://vercel.com/docs/plans/pro-plan) team can usually add another project without another team subscription. Check account status, included credits, deployment seats and usage charges before proceeding. [Vercel's fair use terms](https://vercel.com/docs/limits/fair-use-guidelines) reserve Hobby for noncommercial personal use. A free download alone does not establish eligibility.

[Neon Free](https://neon.com/pricing) is a reasonable starting point for a small trial. Its published allowance includes 100 compute unit hours per project per month. Continuous demand at 0.25 compute units for 30 days would use 180 hours. Many signed-in devices refreshing in the background could keep it active. Monitor compute, connection count, storage, Vercel invocations, function duration and transfer. Agree on a spending limit and a response to exhausted quotas before inviting testers. A stopped database delays changes and codes. Already registered alarms still belong to each phone.

## Connect a hosted environment

1. Create an **empty** Neon project for Alarmoment in a region near the Vercel functions. Use one environment per database. Run [001-init.sql](migrations/001-init.sql) once in the database's SQL editor. This transaction creates tables and the private value used for friend codes. It is not a migration for an existing pilot or a script to run on cold starts.
2. In Vercel, set the project root to `server`, framework **Other**, with [Node.js 26](https://vercel.com/docs/functions/runtimes/node-js/node-js-versions). [vercel.json](vercel.json) installs the locked packages, builds the public pages in `dist` and maps the native API routes. Keep the functions behind Vercel's own HTTPS edge. The rate limiter relies on Vercel's client address header.
3. Configure the values below. Give preview builds their own database or leave the service disconnected. Use the stable HTTPS production domain after an approved deployment. A project’s assigned `.vercel.app` address can serve the API. Phone requests reject redirects. Choose the long-term address before releasing a connected build because a host change requires a new build and fresh sign-in.
4. Verify public access without dashboard login, redirects, challenges or access cookies. Check `GET /health` returns HTTP 200 with `ok=true`, `protocol=1`, the expected `terms` version and the intended `google` setting. Exercise a second request after an idle period. Missing configuration or a failed database check should return a service error. The Android form stays unavailable until the check succeeds.
5. Open `/privacy`, `/terms`, `/delete-account` and the same paths under `/es`. Check the public support address. Test deletion only on a designated staging account. Publish the privacy and deletion links in Play Console. Review retention, backups and the support process with the operator.
6. Set the Android values before building. Run the [two-phone checklist](../docs/verification.md#two-android-phones-and-hosted-staging) on the approved staging service. Repeat on the release track with designated accounts before opening access to users.

| Value | Where it goes | Purpose |
| --- | --- | --- |
| `DATABASE_URL` | Private Vercel variable | Neon’s pooled PostgreSQL connection string with credentials. The function verifies the TLS certificate. Never put this in the Android project or web assets. |
| `ALARMOMENT_SUPPORT` | Vercel build and Android build | Same monitored, public email in both languages. A blank address produces preview copy. |
| `GOOGLE_CLIENT_ID` | Optional Vercel variable | Web OAuth client ID. Leave unset to disable Google. Redeploy after changes so the form and the functions agree. |
| `ALARMOMENT_ORIGIN` | Android build | Exact public HTTPS origin, lowercase, without a path, port or trailing slash. Leave blank for a personal preview. |

The Android settings can also come from `-PalarmomentOrigin` and `-PalarmomentSupport`. Only the public origin and support address belong there. Never put a database password, private signing key or OAuth client secret in the app. Keep provider credentials in the provider’s environment settings.

## Google sign-in

Use one Google Cloud project for the Android and Web clients. If the cloud project changes, existing Google associations need a continuity plan.

1. Configure the Google Auth Platform app name, audience, support email, homepage, privacy policy, terms and developer contacts. Start with designated test users. [Verify the production brand and authorized domains](https://developers.google.com/identity/protocols/oauth2/production-readiness/brand-verification) as Google requires. Confirm ownership of any production domain. An automatically assigned hosting URL alone cannot prove domain ownership.
2. Create an **Android** OAuth client for `com.alarmoment.myapp`. Use the **SHA-1 fingerprints of the Play app signing certificates** for Play-delivered installs. Register one client per package and certificate pairing. For [quantum-ready signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en), use both current keys and the earlier classical certificate for older devices. Register additional test packages and signing certificates separately. The side-by-side preview uses `com.alarmoment.myapp.preview`, and development uses `app.bridgealarm.dev`. See [Google’s client authentication guide](https://developers.google.com/android/guides/client-auth).
3. Create a **Web application** OAuth client. Add the exact HTTPS site origin for the browser deletion flow under [Authorized JavaScript origins](https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid). Configure its public ID as `GOOGLE_CLIENT_ID`. Use no secret in the browser or app.
4. [Android Credential Manager](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation) receives the Web ID and a fresh challenge from the service. The function [verifies the ID token](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token), including the signature, issuer, audience, time and single-use challenge. It stores a fingerprint of the Google account identifier. It does not use email for account matching. Calendar access stays a separate Android permission. No Google Calendar API key is required.
5. Test a first registration, cancellation, return sign-in, linking from an existing password account, switching phones, reauthentication and deletion from Android and the browser. Use a Play-installed build for the final check. The automated identity tests use synthetic keys and cannot attest to a real OAuth configuration.

### When someone changes phones

Android uses [Restore Credentials](https://developer.android.com/identity/sign-in/restore-credentials-implementation) for a supported device transfer or encrypted backup. The app writes a single-use transfer credential using the `largeBlob` extension. The service stores a fingerprint. Redemption cannot extend the original session and does not replace a fresh login for account deletion. An offline former phone can keep an old schedule. Sign out while online before handing over a device.

This extension requires Google Play services 26.43 or newer on Android 9 or later. Check an actual phone-to-phone transfer and an encrypted cloud restore for both sign-in methods. Confirm ordinary login still works with unavailable services, an old transfer or an expired session. Check that a signed-out account stays signed out and that no calendar permission or personal alarm transfers through the service.

## What the two people do

Each uses a separate account and agrees to the group terms before joining. One invites the other by username. The recipient must accept. Changes to access, shared labels and times require review. The creator controls Add, Connect, Edit and Delete. Either person can leave. Calendar feeds send matching times, lead intervals and group-specific keys. Private calendar titles, names, locations, participants and challenge answers stay on the device.

- **Shared alarm.** Each phone registers the time with Android, then reports the outcome. Wait for **Scheduled on both** for the current time and revision. A disconnected phone may keep an earlier time until it reconnects. Schedule rules use their own time zone.
- **Friend check-in.** Only the requesting phone rings. The helper accepts ahead of time and can send the six-digit code when due. The code expires after use or 30 minutes. Five verification attempts are allowed. The backup challenge opens after two minutes and the safety exit remains available.
- **Delivery.** Open Groups on both phones to refresh invitations, times and status. The foreground checks frequently during a due check-in and slows down to about once a minute on an idle screen. The app also requests periodic background refresh subject to Android power and network conditions. There is no remote push provider. Do not rely on instant delivery, particularly for last-minute changes.

## Operating the service

Native clients use `POST /v1` with JSON and an opaque bearer session after login. The same-origin browser form uses `/api/deletion` and fresh credentials. Password accounts use a username of 3–24 characters starting with a letter, followed by letters, digits or underscores, and a 12–128 character password. Password verifiers use salted scrypt. There is no email reset flow. A confirmed new login replaces a previous phone session. A session lasts up to 90 days. In-app deletion requires a login within the preceding ten minutes.

The service keeps operation IDs and fingerprints for seven days. Reconcile a lost response before replay. Retry only the identical request with the same ID while still within that window. A stale revision requires a new review. Rescheduling cannot undo a recorded stop. Limit access to database records, logs and backups. Never log request bodies, authorization headers, passwords or friend codes. See the [privacy text](legal/privacy-en.txt) and [group terms](legal/terms-en.txt) for retention and member controls.

**Report and block** immediately ends the relationship and prevents new invitations between those accounts. A human operator must monitor the report queue and the support inbox, investigate within the 30-day retention period and handle appeals. There is no public administrator route. On an authorized operator machine, supply the database connection privately and run these read commands from this directory.

```sh
node operator.mjs list
node operator.mjs inspect "$CASE_ID"
```

Only after an individual decision, `review CASE_ID dismiss --apply` records dismissal or `review CASE_ID restrict --apply` restricts the account and ends its active groups. These are arguments to `node operator.mjs`. Keep case information private. For an approved appeal, `restore ACCOUNT_ID SINCE_MS --apply` checks the matching restriction timestamp. It never reopens closed groups. Personal alarms, sign-in and account deletion remain available.

## Isolated verification

With Node 26 and Docker available, run from this folder.

```sh
npm ci --ignore-scripts --no-audit --no-fund
npm test
npm run build
```

Tests create temporary PostgreSQL storage, discard it on exit and ignore production connection settings. No local sharing service is used by the Android app. [Hosted tests](test/hosted.test.mjs) exercise independent function instances, service checks, lost responses, expiry, moderation and deletion. [Schedule tests](test/schedule.test.mjs) use the [same fixture as Android](../contracts/fixtures/alert-order.json). The public files are generated from [legal](legal) and [site](site). A static build by itself cannot enable sharing or Google sign-in.
