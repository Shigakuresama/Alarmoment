import { createPublicKey, randomBytes, randomUUID, scrypt, timingSafeEqual, verify } from 'node:crypto'
import { promisify } from 'node:util'
import { day, handle, minute, Problem, requireThat } from './clock.mjs'
import { digest, random } from './store.mjs'

const derive = promisify(scrypt)
const encode = buffer => buffer.toString('base64url')

// The only externally contacted endpoint, used exclusively for explicitly configured Google sign-in.
async function keySet() {
  const response = await fetch('https://www.googleapis.com/oauth2/v3/certs', {
    redirect: 'error', signal: AbortSignal.timeout(6000)
  })
  if (!response.ok) throw new Error('Google keys unavailable')
  const { keys } = await response.json()
  const age = Number(response.headers.get('cache-control')?.match(/max-age=(\d+)/)?.[1] ?? 60)
  return { keys, ttl: Math.min(age * 1000, 6 * 60 * minute) }
}

export function googleVerifier(clientId, getKeys = keySet) {
  const pending = new Map()
  let cached = [], expiry = 0, refresh = null
  const requireEnabled = () => requireThat(clientId, 'google_off', 403)
  const decode = encoded => JSON.parse(Buffer.from(encoded, 'base64url').toString('utf8'))
  return {
    challenge(forUser, now) {
      requireEnabled()
      for (const [id, challenge] of pending) if (challenge.until <= now) pending.delete(id)
      requireThat(pending.size < 2000, 'slow', 429)
      const nonce = random()
      pending.set(nonce, { forUser, until: now + 5 * minute })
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
        const challenge = pending.get(token.nonce)
        requireThat(challenge && challenge.until > now && challenge.forUser === forUser &&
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
        requireThat(pending.delete(token.nonce))
        // A stable Google subject is sufficient. Neither email addresses nor ID tokens are retained.
        return digest('google:' + token.sub)
      } catch { throw new Problem('google_failed', 401) }
    }
  }
}

export function identity(store, { clientId = '', getKeys, cost = 2 ** 17 } = {}) {
  const google = googleVerifier(clientId, getKeys)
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

  function user(token, now) {
    requireThat(typeof token === 'string' && token.length === 43, 'session', 401)
    const row = store.one(`SELECT a.name, a.uid, a.google IS NOT NULL AS linked,
      s.created AS signedIn, s.expires FROM sessions s JOIN accounts a ON a.name = s.name
      WHERE s.hash = ? AND s.expires > ?`, digest(token), now)
    requireThat(row, 'session', 401)
    return row
  }

  function register(name, password, subject, now) {
    requireThat(!store.one('SELECT 1 FROM accounts WHERE name=?', name), 'name_used', 409)
    store.run('INSERT INTO accounts VALUES(?,?,?,?,?)', name, randomUUID(), password, subject, now)
  }

  function issue(name, now, confirm) {
    const active = store.one('SELECT 1 FROM sessions WHERE name=? AND expires>?', name, now)
    requireThat(!active || confirm === true, 'replacement', 409)
    const token = random()
    // A handle has one active phone. A fresh sign-in invalidates the previous session and its readiness.
    store.run("DELETE FROM receipts WHERE name=? AND state <> 'stopped'", name)
    store.run('INSERT OR REPLACE INTO sessions VALUES(?,?,?,?)', digest(token), name, now + 90 * day, now)
    return { token, user: user(token, now) }
  }

  return { user, enabled: Boolean(clientId),
    async execute(input, token, now) {
      switch (input.action) {
        case 'register': {
          const name = handle(input.name)
          const password = await hash(input.password)
          return store.transaction(() => {
            register(name, password, null, now)
            return issue(name, now)
          })
        }
        case 'login': {
          const name = handle(input.name)
          const account = store.one('SELECT uid,pass FROM accounts WHERE name=?', name)
          const old = account?.pass || fake
          const match = await hash(input.password, old.split('.')[0])
          requireThat(timingSafeEqual(Buffer.from(old), Buffer.from(match)) && account &&
            store.one('SELECT 1 FROM accounts WHERE uid=? AND pass=?', account.uid, old), 'login', 401)
          return store.transaction(() => issue(name, now, input.confirm))
        }
        case 'googleChallenge':
          return google.challenge(token ? user(token, now).uid : '', now)
        case 'google': {
          const current = token ? user(token, now) : null
          const subject = await google.subject(input.credential, current?.uid ?? '', now)
          return store.transaction(() => {
            const existing = store.one('SELECT name FROM accounts WHERE google=?', subject)
            if (current) {
              requireThat(user(token, now).uid === current.uid && input.confirm === true, 'confirm')
              requireThat(!existing && !current.linked, 'linked', 409)
              store.run('UPDATE accounts SET google=? WHERE uid=?', subject, current.uid)
              return { user: user(token, now) }
            }
            if (existing) return issue(existing.name, now, input.confirm)
            const name = handle(input.name)
            register(name, null, subject, now)
            return issue(name, now)
          })
        }
        default: return null
      }
    }
  }
}
