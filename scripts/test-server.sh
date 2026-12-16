#!/usr/bin/env bash
# A disposable Postgres instance with a random loopback port, never the app's database.
set -euo pipefail
cd "$(dirname "$0")/../server"
unset DATABASE_URL POSTGRES_URL GOOGLE_CLIENT_ID VERCEL
POSTGRES_PASSWORD=$(node -e "process.stdout.write(require('node:crypto').randomBytes(24).toString('hex'))")
export POSTGRES_PASSWORD

if [[ ${GITHUB_ACTIONS:-false} == true ]]; then
  # Hosted runners already include PostgreSQL. Make a fresh private cluster instead of
  # relying on shared container registry quotas or starting the machine's own database.
  unset PGDATA PGHOST PGHOSTADDR PGPORT PGUSER PGSERVICE PGDATABASE PGPASSWORD
  pg=$(pg_config --bindir)
  port=$(node -e "require('node:net').createServer().listen(0, '127.0.0.1', function () {
    console.log(this.address().port)
    this.close()
  })")
  cluster=$(mktemp -d)
  cleanup_cluster() {
    if [[ -f "$cluster/postmaster.pid" ]]; then
      "$pg/pg_ctl" -D "$cluster" -w -m fast stop
    fi
    rm -rf -- "$cluster"
  }
  trap cleanup_cluster EXIT
  "$pg/initdb" -D "$cluster" -U postgres --locale=C -E UTF8 \
    --auth=scram-sha-256 --pwfile=/dev/stdin <<<"$POSTGRES_PASSWORD"
  "$pg/pg_ctl" -D "$cluster" -l "$cluster/server.log" -o "-h 127.0.0.1 -p $port -k ''" -w start
  PGPASSWORD="$POSTGRES_PASSWORD" "$pg/createdb" -h 127.0.0.1 -p "$port" -U postgres alarmoment_test
else
  id=$(docker run -d --rm --tmpfs /var/lib/postgresql/data:rw -e POSTGRES_PASSWORD \
    -e POSTGRES_DB=alarmoment_test -p 127.0.0.1::5432 postgres:17-alpine)
  cleanup_container() { docker stop -t 1 "$id" >/dev/null; }
  trap cleanup_container EXIT
  for _ in {1..60}; do
    if docker exec "$id" pg_isready -U postgres -d alarmoment_test -h 127.0.0.1 >/dev/null; then break; fi
    sleep .25
  done
  port=$(docker port "$id" 5432/tcp | sed -n 's/^127\.0\.0\.1://p')
fi
[[ "$port" =~ ^[0-9]+$ ]]
export ALARMOMENT_TEST_PORT="$port"
npm run test:isolated
