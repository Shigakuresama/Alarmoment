// Who has premium, and what was reported. Grants are operator data, never part of the app or repository.
import { day, handle, requireThat } from './clock.mjs'

export const reportRetention = 30 * day

export async function hasPremium(tx, name, now) {
  return Boolean(await tx.one('SELECT 1 FROM premium WHERE name=$1 AND (until IS NULL OR until > $2)', name, now))
}

export async function grantPremium(store, account, now, until = null) {
  const row = await store.one(`INSERT INTO premium(name, since, until)
    SELECT name, $2::bigint, $3::bigint FROM accounts WHERE name = $1
    ON CONFLICT (name) DO UPDATE SET since = excluded.since, until = excluded.until
    RETURNING name`, handle(account), now, until)
  requireThat(row, 'closed')
  return { premium: true }
}

export async function revokePremium(store, account) {
  requireThat(await store.one('DELETE FROM premium WHERE name=$1 RETURNING name', handle(account)), 'closed')
  return { premium: false }
}

// Review needs the generated words, not who received them.
export function aiReports(store, now = Date.now()) {
  return store.all('SELECT id, kind, reason, content, at FROM ai_reports WHERE at > $1 ORDER BY at, id LIMIT 100',
    now - reportRetention)
}
