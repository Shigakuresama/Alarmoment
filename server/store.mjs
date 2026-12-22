import { createHash, createHmac, randomBytes } from 'node:crypto'
import { setTimeout as wait } from 'node:timers/promises'
import pg from 'pg'
import { day, minute, requireThat } from './clock.mjs'

export const random = () => randomBytes(32).toString('base64url')
export const digest = value => createHash('sha256').update(value).digest('hex')

// Millisecond timestamps are BIGINT in PostgreSQL. Do not lose precision at the JSON boundary.
function safeInteger(raw) {
  const value = Number(raw)
  if (!Number.isSafeInteger(value)) throw new RangeError('Invalid integer')
  return value
}

// Ten phones can commit to the same schedule at once. Spread out fresh
// transactions instead of sending everyone back in the same narrow interval.
function conflictDelay(code, attempt) {
  const retries = code === '40001' ? 9 : code === '40P01' ? 3 : 0
  if (attempt >= retries) return 0
  const base = Math.min(192, 8 * 2 ** attempt)
  return base + Math.floor(Math.random() * base)
}

function queries(client) {
  const run = (sql, ...values) => client.query(sql, values)
  const all = async (...args) => (await run(...args)).rows
  const one = async (...args) => (await all(...args))[0]
  return { run, all, one }
}

export function database(options) {
  const types = {
    getTypeParser(oid, format) {
      return oid === pg.types.builtins.INT8 && format !== 'binary' ? safeInteger : pg.types.getTypeParser(oid, format)
    }
  }
  const pool = new pg.Pool({
    ...options, types, max: 4, idleTimeoutMillis: 5000, connectionTimeoutMillis: 6000,
    query_timeout: 10000, allowExitOnIdle: true
  })
  pool.on('error', () => console.warn('An idle database connection closed'))
  const { run, all, one } = queries(pool)
  let codeKey
  async function ready() {
    if (!codeKey) codeKey = (await one("SELECT value FROM config WHERE key='codeKey'"))?.value
    requireThat(codeKey?.length >= 32, 'unavailable', 503)
    return codeKey
  }

  // Retry only a transaction that Postgres has explicitly aborted. Never repeat a write
  // after an unknown network outcome. Member, revision, operation and notice commit together.
  async function transaction(action) {
    const secret = await ready()
    const retryUntil = performance.now() + 3000
    for (let attempt = 0; ; attempt++) {
      const client = await pool.connect()
      let discard = false
      let delay
      try {
        await client.query('BEGIN ISOLATION LEVEL SERIALIZABLE')
        const result = await action({ ...queries(client), codeKey: secret })
        await client.query('COMMIT')
        return result
      } catch (error) {
        try { await client.query('ROLLBACK') } catch { discard = true }
        delay = conflictDelay(error.code, attempt)
        if (!delay || performance.now() + delay > retryUntil) throw error
      } finally {
        client.release(discard)
      }
      await wait(delay)
    }
  }

  // Never put an account name, session or network address in a rate-limit row.
  async function limit(principal, kind, now) {
    const secret = await ready()
    const buckets = ['all']
    if (kind) {
      const key = createHmac('sha256', secret).update('limit/' + principal).digest('hex')
      buckets.push(kind + 'Total', kind + '/' + key)
    }
    const rows = await all(`INSERT INTO rate_limits (bucket, hits, expires)
      SELECT bucket, 1, $2::bigint FROM unnest($1::text[]) AS bucket
      ON CONFLICT (bucket) DO UPDATE SET
        hits = CASE WHEN rate_limits.expires <= $3 THEN 1 ELSE rate_limits.hits + 1 END,
        expires = CASE WHEN rate_limits.expires <= $3 THEN excluded.expires ELSE rate_limits.expires END
      RETURNING bucket, hits`, buckets, now + minute, now)
    const maximum = { all: 960, authTotal: 60, auth: 15, writeTotal: 300, write: 75 }
    for (const row of rows) requireThat(row.hits <= maximum[row.bucket.split('/')[0]], 'slow', 429)
  }

  return { run, one, all, pool, ready, transaction, limit, close: () => pool.end() }
}

export async function prune(tx, now) {
  const due = await tx.one("UPDATE maintenance SET due=$1 WHERE task='prune' AND due <= $2 RETURNING task",
    now + 15 * minute, now)
  if (!due) return false
  await tx.run('DELETE FROM sessions WHERE expires <= $1', now)
  await tx.run('DELETE FROM challenges WHERE expires <= $1', now)
  await tx.run('DELETE FROM rate_limits WHERE expires <= $1', now)
  await tx.run('DELETE FROM invitations WHERE at <= $1', now - day)
  await tx.run('DELETE FROM reports WHERE at <= $1', now - 30 * day)
  await tx.run('DELETE FROM notices WHERE at < $1', now - 7 * day)
  await tx.run('DELETE FROM operations WHERE at < $1', now - 7 * day)
  await tx.run('DELETE FROM receipts WHERE seen < $1', now - 7 * day)
  await tx.run('DELETE FROM ai_usage WHERE day <= $1', Math.floor(now / day) - 31)
  await tx.run('DELETE FROM ai_reports WHERE at <= $1', now - 30 * day)
  return true
}
