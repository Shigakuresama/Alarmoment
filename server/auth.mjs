import { createPublicKey, randomBytes, randomUUID, scrypt, timingSafeEqual, verify } from 'node:crypto'
import { promisify } from 'node:util'
import { day, handle, minute, Problem, requireThat } from './clock.mjs'
import { digest, random } from './store.mjs'

const derive = promisify(scrypt)
const encode = buffer => buffer.toString('base64url')

// Used exclusively for explicitly configured Google sign-in.
async function keySet() {
  const response = await fetch('https://www.googleapis.com/oauth2/v3/certs', {
    redirect: 'error', signal: AbortSignal.timeout(6000)
  })
  if (!response.ok) throw new Error('Google keys unavailable')
  const { keys } = await response.json()
  const age = Number(response.headers.get('cache-control')?.match(/max-age=(\d+)/)?.[1] ?? 60)
  return { keys, ttl: Math.min(age * 1000, 6 * 60 * minute) }
}

export const termsVersion = '2026-12-15-adults'

// A sign-in ends after 90 days without use. The last use can be up to a day later than its last write.
const lifetime = 91 * day

export function googleVerifier(store, clientId, getKeys = keySet) {
  let cached = [], expiry = 0, refresh = null
  const requireEnabled = () => requireThat(clientId, 'google_off', 403)
  const decode = encoded => JSON.parse(Buffer.from(encoded, 'base64url').toString('utf8'))
  return {
    async challenge(tx, forUser, now) {
      requireEnabled()
      const nonce = random()
      await tx.run('INSERT INTO challenges(fingerprint, principal, expires) VALUES ($1,$2,$3)',
        digest(nonce), forUser, now + 5 * minute)
      return { clientId, nonce }
    },
    async subject(jwt, forUser, now) {
      requireEnabled()
      try {
        requireThat(typeof jwt === 'string' && jwt.length < 12000)
        const [head, payload, sig, ...rest] = jwt.split('.')
        requireThat(sig && !rest.length && /^[\w-]+\.[\w-]+\.[\w-]+$/.test(jwt))
        const { alg, kid } = decode(head)
        requireThat(alg === 'RS256' && typeof kid === 'string')
        const token = decode(payload)
        requireThat(typeof token.nonce === 'string' && token.nonce.length === 43 &&
          token.aud === clientId &&
          ['https://accounts.google.com', 'accounts.google.com'].includes(token.iss) &&
          Number.isSafeInteger(token.exp) && token.exp * 1000 > now &&
          Number.isSafeInteger(token.iat) && token.iat * 1000 <= now + minute &&
          typeof token.sub === 'string' && token.sub.length > 0 && token.sub.length <= 255)
        if (expiry <= now) {
          refresh ??= getKeys().finally(() => { refresh = null })
          const { keys, ttl } = await refresh
          cached = keys
          expiry = now + ttl
        }
        const key = cached.find(k => k.kid === kid && k.kty === 'RSA' && k.alg === 'RS256' && k.use === 'sig')
        requireThat(key && verify('RSA-SHA256', Buffer.from(head + '.' + payload),
          createPublicKey({ key, format: 'jwk' }), Buffer.from(sig, 'base64url')))
        // A second function can redeem the challenge. Exactly one caller can consume it.
        const consumed = await store.one(
          'DELETE FROM challenges WHERE fingerprint=$1 AND principal=$2 AND expires>$3 RETURNING expires',
          digest(token.nonce), forUser, now)
        requireThat(consumed)
        // A stable Google subject is sufficient. Neither email addresses nor ID tokens are retained.
        return digest('google:' + token.sub)
      } catch { throw new Problem('google_failed', 401) }
    }
  }
}

export function identity(store, { clientId = '', getKeys, cost = 2 ** 17 } = {}) {
  const google = googleVerifier(store, clientId, getKeys)
  const fake = encode(randomBytes(16)) + '.' + encode(randomBytes(64))
  let hashing = 0
  async function hash(password, salt = encode(randomBytes(16))) {
    requireThat(typeof password === 'string' && password.trim().length >= 12 &&
      password.length <= 128 && password.isWellFormed(), 'password')
    requireThat(hashing < 2, 'slow', 429)
    hashing++
    try {
      const key = await derive(password, Buffer.from(salt, 'base64url'), 64,
        { N: cost, r: 8, p: 1, maxmem: 256 * 1024 * 1024 })
      return salt + '.' + encode(key)
    } finally { hashing-- }
  }

  async function user(tx, token, now) {
    requireThat(typeof token === 'string' && token.length === 43, 'session', 401)
    const hash = digest(token)
    const row = await tx.one(`SELECT a.name, a.uid, a.google IS NOT NULL AS linked, a.restricted_since IS NOT NULL AS restricted,
      a.cheated_until AS "cheatedUntil", s.created AS "signedIn", s.expires, s.restored, s.push, s.due
      FROM sessions s JOIN accounts a ON a.name = s.name
      WHERE s.hash = $1 AND s.expires > $2`, hash, now)
    requireThat(row, 'session', 401)
    // Every use counts from now again, with one write a day at most, also when two requests come at once.
    // The date of the sign-in stays as it is, because deleting the account asks for a recent one.
    const due = now + lifetime - day
    if (row.expires < due) {
      row.expires = now + lifetime
      await tx.run('UPDATE sessions SET expires=$1 WHERE hash=$2 AND expires<$3', row.expires, hash, due)
    }
    return row
  }

  async function register(tx, name, password, subject, now, terms) {
    requireThat(terms === termsVersion, 'terms', 400)
    const account = await tx.one(`INSERT INTO accounts(name,uid,pass,google,created,terms)
      VALUES($1,$2,$3,$4,$5,$6) ON CONFLICT DO NOTHING RETURNING uid`,
      name, randomUUID(), password, subject, now, termsVersion)
    requireThat(account, 'name_used', 409)
  }

  // The phone that is signed in now. Its address ends with its sign-in, so it hears about that one last time.
  const current = (tx, name, now) => tx.one('SELECT push FROM sessions WHERE name=$1 AND expires>$2', name, now)

  async function issue(tx, name, now, confirm, restored = false) {
    const active = await current(tx, name, now)
    requireThat(!active || confirm === true, 'replacement', 409)
    const token = random()
    await tx.run("DELETE FROM receipts WHERE name=$1 AND state <> 'stopped'", name)
    await tx.run(`INSERT INTO sessions(hash,name,expires,created,restored) VALUES($1,$2,$3,$4,$5)
      ON CONFLICT(name) DO UPDATE SET hash=excluded.hash, expires=excluded.expires, created=excluded.created,
        restored=excluded.restored, restore_hash=NULL, push=NULL, due=NULL`,
      digest(token), name, now + lifetime, now, restored)
    return { token, user: await user(tx, token, now), former: active?.push }
  }

  // Do expensive password derivation and Google's key fetch outside transactions. Recheck the
  // exact account/session inside the transaction before creating, linking or deleting anything.
  async function prepare(input, token, now) {
    switch (input.action) {
      // Android's encrypted Restore Credential carries a single-use transfer value.
      // It cannot authorize ordinary requests, and it ends together with the sign-in it came from.
      case 'prepareRestore':
        return async tx => {
          await user(tx, token, now)
          const transfer = random()
          await tx.run('UPDATE sessions SET restore_hash=$1 WHERE hash=$2', digest('restore/' + transfer), digest(token))
          return { transfer }
        }
      case 'restore': {
        const { transfer } = input
        requireThat(!token && typeof transfer === 'string' && /^[a-zA-Z0-9_-]{43}$/.test(transfer),
          'restore_expired', 401)
        return async tx => {
          const session = await tx.one(`UPDATE sessions SET restore_hash=NULL
            WHERE restore_hash=$1 AND expires>$2 RETURNING name`, digest('restore/' + transfer), now)
          requireThat(session, 'restore_expired', 401)
          return issue(tx, session.name, now, true, true)
        }
      }
      case 'register': {
        const name = handle(input.name)
        const password = await hash(input.password)
        return async tx => {
          await register(tx, name, password, null, now, input.terms)
          return issue(tx, name, now)
        }
      }
      case 'login':
      case 'deleteWithPassword': {
        const name = handle(input.name)
        const account = await store.one('SELECT uid,pass FROM accounts WHERE name=$1', name)
        const old = account?.pass || fake
        const match = await hash(input.password, old.split('.')[0])
        requireThat(timingSafeEqual(Buffer.from(old), Buffer.from(match)) && account, 'login', 401)
        return async tx => {
          requireThat(await tx.one('SELECT 1 FROM accounts WHERE uid=$1 AND pass=$2', account.uid, old), 'login', 401)
          if (input.action === 'deleteWithPassword') return { remove: name, former: (await current(tx, name, now))?.push }
          return issue(tx, name, now, input.confirm)
        }
      }
      case 'googleChallenge': {
        // Account lookup and insertion must commit together with respect to account removal.
        return async tx => {
          const principal = token ? (await user(tx, token, now)).uid : ''
          return google.challenge(tx, principal, now)
        }
      }
      case 'google':
      case 'deleteWithGoogle': {
        const known = token ? await user(store, token, now) : null
        const subject = await google.subject(input.credential, known?.uid ?? '', now)
        return async tx => {
          const existing = await tx.one('SELECT name FROM accounts WHERE google=$1', subject)
          if (input.action === 'deleteWithGoogle') {
            requireThat(!known && existing && existing.name === handle(input.name), 'login', 401)
            return { remove: existing.name, former: (await current(tx, existing.name, now))?.push }
          }
          if (known) {
            const actor = await user(tx, token, now)
            requireThat(actor.uid === known.uid && input.confirm === true, 'confirm')
            requireThat(!actor.restored, 'recent_login', 403)
            requireThat(!existing && !actor.linked, 'linked', 409)
            await tx.run('UPDATE accounts SET google=$1 WHERE uid=$2', subject, known.uid)
            return { user: await user(tx, token, now) }
          }
          if (existing) return issue(tx, existing.name, now, input.confirm)
          const name = handle(input.name)
          await register(tx, name, null, subject, now, input.terms)
          return issue(tx, name, now)
        }
      }
      default: return null
    }
  }

  return { user, enabled: Boolean(clientId), prepare }
}
