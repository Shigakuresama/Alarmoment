# Bridge Alarm sharing service

This server coordinates two-person groups. Phones fetch upcoming times, set their own alarms and report back. The service never plays sound, silences another phone or connects to a calendar. Personal alarms work with the server off.

## Run on this computer

Use Node.js 26 with its built-in SQLite and Temporal support. No dependency install, Google account or cloud project is needed. From this directory, run

```sh
node --test
node index.mjs
```

Open another terminal and run `curl --noproxy '*' http://127.0.0.1:8787/health`. A local run should report `{"ok":true,"protocol":1,"google":false}`. Stop with Control+C. By default the database lives in `data/bridge.sqlite` under the starting directory. The Mac launcher chooses a separate per-user location. Keep the same database between starts.

The iPhone simulator uses the Mac’s loopback interface. For a dedicated Android emulator or approved USB test phone, use the provided launcher or `adb -s SERIAL reverse --no-rebind tcp:8787 tcp:8787`. Remove that specific forward after testing. Only use sample data and fresh test passwords. An Android installation on a different machine cannot reach this Mac by entering its own loopback address.

## Run as a container

Build from this directory. The first stage runs the complete service test suite. The second contains only the service, runs as the unprivileged `node` user and checks its own health.

```sh
docker build --network=none -t bridge-alarm:local .
docker run --rm --name bridge-local --read-only \
  --mount type=volume,source=bridge-alarm-local,target=/state \
  -p 127.0.0.1:8787:8787 bridge-alarm:local
```

A fresh volume is initialized with the container’s file ownership. Reuse the same volume to keep accounts. Use one process per database. Set `BRIDGE_DB` to a private, writable local file if changing the location. `BIND` and `PORT` select the internal listener. The container listens on all interfaces inside its network namespace, so keep the host port binding explicit. Stop the service before copying the entire data directory, including any SQLite companion files. Test restores to a different isolated directory.

## Connection and delivery

* `GET /health` returns protocol and Google capability. `POST /v1` accepts a JSON object with an `action`. After registration or sign-in the client sends its opaque session in the Bearer header. Use a different username for each person. A new login invalidates the previous phone’s session. Readiness resets, while previous stops for that account and occurrence are retained until cleanup. An outdated schedule cannot reverse a recorded stop. The old phone may retain alarms until it reconnects.
* `register` and `login` take a username starting with a letter, 3–24 ASCII letters, digits or underscores in total, and a 12–128 character password. Server checks use salted scrypt. A session lasts up to 90 days. Account deletion requires a sign-in within ten minutes. There is no email or password reset service in the local beta.
* `invite`, `join`, `rights`, `add`, `edit`, `remove`, `connect` and other shared changes require affirmative confirmation and a unique operation ID. Updates to an existing group include its reviewed revision. If a response is lost, retry only the identical request with the same ID. On a stale revision, refresh, show the changes and review again. An opt-out tied to the same immutable membership can proceed despite a newer schedule.
* The creator assigns Add, Connect, Edit and Delete independently. Per-alarm permissions can restrict another user further. Delete off also applies to a member’s own group alarms. Both members can always leave. A member can disconnect their own calendar.
* `sync` returns the signed-in user’s current groups and recent notices. Receipts record the device, occurrence, revision, local outcome and instant. Schedules are evaluated in the rule’s time zone. A daily schedule includes the current date through seven days ahead as applicable. Open both apps to replenish the window, receive invites and reconcile changes. A late or offline phone may still ring at an old time.
* `publish` accepts a complete scan of a previously approved feed, with matching generation and rule. Up to four feeds per pair and 60 entries per feed are supported. The phone supplies times and opaque group-specific identifiers. Titles, descriptions, account labels, guests, locations and private challenge text are excluded. Shared manual labels and friend-check labels are visible to both people and the server.
* Friend checks need separate consent. Only the requester rings. A six-digit code is available to the helper when due. It expires on completion or after 30 minutes. Verification permits five attempts. A backup can be recorded after two minutes and a safety exit immediately. These outcomes stay distinct.

See `test/bridge.test.mjs` for executable request sequences, `test/auth.test.mjs` for identity and persistence tests, and `test/http.test.mjs` for the native HTTP boundary. No remote push provider is configured. The app shows updates after sync, and phones can schedule due notifications in advance.

## Privacy and deployment boundaries

The database holds credentials in verifier form, session fingerprints, membership, time zones, labels, alarm times, receipts, a secret used for check-in codes, and limited activity. The operator can read shared information. Protect the disk and backups. Never log bodies, authorization headers or codes. Pending invitations expire after seven days. Cleanup runs on requests, retaining up to 12 recent changes per group within seven days, recent outcomes and receipts for up to seven days and reports for up to 30 days. A report stays with this server. No third party receives it.

The supplied configuration is for a local pilot. Before any external deployment, terminate HTTPS at a trusted proxy, keep the service port private, set appropriate request limits there, verify clock synchronization and test recovery. The application limits requests by socket address and ignores forwarded identity headers. Review capacity and abuse handling before adding users behind a proxy. Do not expose the development HTTP endpoint to a public network.

For an independently configured HTTPS service, the Android client includes a Google identity adapter. `GOOGLE_CLIENT_ID` takes a Google **web client ID** for the token audience. A compatible Android OAuth registration must also match the application ID and signing certificate. Server-issued nonces, signature, issuer, expiry and audience are checked. The Google subject is fingerprinted. Signing in grants no calendar access. Leave the variable unset for local use. The Mac launcher clears it. Tests use generated keys, with no live Google login or external requests. The iPhone pilot uses Bridge credentials.
