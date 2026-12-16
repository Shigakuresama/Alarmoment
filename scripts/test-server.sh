#!/usr/bin/env bash
# A disposable Postgres instance with a random loopback port, never the app's database.
set -euo pipefail
cd "$(dirname "$0")/../server"
unset DATABASE_URL POSTGRES_URL GOOGLE_CLIENT_ID VERCEL
# Shared runners can exhaust Docker Hub's quota. Use the same official PostgreSQL 17
# image on either registry, and never retry a failed database startup as a download.
image="postgres:17-alpine@sha256:af0fdbc877fc571fd90e131fc083cd84b6ab35e2123a34192592c016cffb8428"
if ! docker image inspect "$image" >/dev/null 2>&1 && ! docker pull "$image" >&2; then
  image="public.ecr.aws/docker/library/$image"
fi
POSTGRES_PASSWORD=$(node -e "process.stdout.write(require('node:crypto').randomBytes(24).toString('hex'))")
export POSTGRES_PASSWORD
id=$(docker run -d --rm --tmpfs /var/lib/postgresql/data:rw -e POSTGRES_PASSWORD \
  -e POSTGRES_DB=alarmoment_test -p 127.0.0.1::5432 "$image")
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
