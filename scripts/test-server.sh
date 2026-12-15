#!/usr/bin/env bash
# A disposable Postgres instance with a random loopback port, never the app's database.
set -euo pipefail
cd "$(dirname "$0")/../server"
unset DATABASE_URL POSTGRES_URL GOOGLE_CLIENT_ID VERCEL
POSTGRES_PASSWORD=$(node -e "process.stdout.write(require('node:crypto').randomBytes(24).toString('hex'))")
export POSTGRES_PASSWORD
id=$(docker run -d --rm --tmpfs /var/lib/postgresql/data:rw -e POSTGRES_PASSWORD \
  -e POSTGRES_DB=alarmoment_test -p 127.0.0.1::5432 postgres:17-alpine)
cleanup() { docker stop -t 1 "$id" >/dev/null; }
trap cleanup EXIT
for _ in {1..60}; do
  if docker exec "$id" pg_isready -U postgres -d alarmoment_test -h 127.0.0.1 >/dev/null; then break; fi
  sleep .25
done
port=$(docker port "$id" 5432/tcp | sed -n 's/^127\.0\.0\.1://p')
[[ "$port" =~ ^[0-9]+$ ]]
export ALARMOMENT_TEST_PORT="$port"
npm run test:isolated
