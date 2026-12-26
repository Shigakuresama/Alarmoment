import { sign } from 'node:crypto'
import { setTimeout as wait } from 'node:timers/promises'
import { minute, nextCheck } from './clock.mjs'

const tokenPage = 'https://oauth2.googleapis.com/token'
const scope = 'https://www.googleapis.com/auth/firebase.messaging'
const encode = part => Buffer.from(JSON.stringify(part)).toString('base64url')

// Google learns that something changed, never what. The phone asks this service for the rest. A phone that
// was off gets one message for everything it missed.
const envelope = fid => JSON.stringify({ message: {
  fid, data: { sync: '1' }, android: { priority: 'high', ttl: '86400s', collapse_key: 'sync' } } })

// The person waiting for an answer never waits long for this, so everything here shares one time limit.
export function firebase(options, { request = fetch, clock = Date.now, limit = 6000, pause = 1000 } = {}) {
  if (!options) return
  const { project, email, key, keyId, settings } = options
  const url = `https://fcm.googleapis.com/v1/projects/${project}/messages:send`
  let token = '', ends = 0, refresh = null

  const post = (address, type, body, signal, headers) => request(address, {
    method: 'POST', redirect: 'error', signal, headers: { 'content-type': type, ...headers }, body })

  async function authorize(signal) {
    const now = Math.floor(clock() / 1000)
    const claim = encode({ alg: 'RS256', typ: 'JWT', kid: keyId }) + '.' +
      encode({ iss: email, scope, aud: tokenPage, iat: now, exp: now + 3600 })
    const assertion = claim + '.' + sign('RSA-SHA256', Buffer.from(claim), key).toString('base64url')
    const response = await post(tokenPage, 'application/x-www-form-urlencoded',
      new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }).toString(), signal)
    if (!response.ok) throw new Error('access ' + response.status)
    const reply = await response.json()
    ends = clock() + reply.expires_in * 1000
    return token = reply.access_token
  }

  async function access(signal) {
    if (clock() < ends - 5 * minute) return token
    refresh ??= authorize(signal).finally(() => { refresh = null })
    return refresh
  }

  async function deliver(fid, signal, retry = true) {
    const bearer = await access(signal)
    const response = await post(url, 'application/json', envelope(fid), signal, { authorization: 'Bearer ' + bearer })
    const reply = await response.json().catch(() => null)
    if (response.ok) return 'sent'
    // Google forgot this address, or it was made for another project. Asking again never helps.
    if (reply?.error?.details?.some(d => ['UNREGISTERED', 'SENDER_ID_MISMATCH'].includes(d.errorCode))) return 'gone'
    if (response.status === 401 && token === bearer) ends = 0
    if (retry && [401, 500, 503].includes(response.status)) {
      const asked = Number(response.headers.get('retry-after')) * 1000
      if (response.status !== 401) await wait(Math.max(pause, asked || 0), undefined, { signal })
      return deliver(fid, signal, false)
    }
    throw new Error('message ' + response.status)
  }

  return {
    settings,
    // Returns the addresses that no longer work. Anything else that goes wrong only leaves a short note.
    async send(addresses) {
      const signal = AbortSignal.timeout(limit)
      const results = await Promise.allSettled(addresses.map(address => deliver(address, signal)))
      const reasons = new Set(results.filter(r => r.status === 'rejected').map(r => r.reason.message))
      if (reasons.size) console.warn('Push messages not sent: ' + [...reasons].join(', '))
      return addresses.filter((_, index) => results[index].value === 'gone')
    }
  }
}

// When this phone looks for changes again, and how Google reaches it until then. Only phones that ask take
// part, so every older version keeps its own timer. Anything but a plausible address is left out.
export async function follow(tx, push, user, input, now) {
  if (input.next !== true) return {}
  let address = user.push
  if (push && input.push === '') address = null
  else if (push && typeof input.push === 'string' && /^[\w-]{16,64}$/.test(input.push)) address = input.push
  const due = nextCheck(user.uid, now, Boolean(push && address))
  // One address is one phone, and a phone has one account.
  if (address && address !== user.push)
    await tx.run('UPDATE sessions SET push=NULL WHERE push=$1 AND name<>$2', address, user.name)
  if (due !== user.due || address !== user.push)
    await tx.run('UPDATE sessions SET due=$1, push=$2 WHERE name=$3', due, address, user.name)
  user.due = due
  // Either how to register, or a plain yes: changes reach this phone on their own.
  return { next: due, ...(push ? { push: address ? true : push.settings } : {}) }
}

// Runs once a change is saved, so nothing that goes wrong here can undo it.
export async function tell(store, push, { names, addresses = [] }, now) {
  if (!push) return
  try {
    const rows = names.size ? await store.all(`SELECT push FROM sessions
      WHERE name = ANY($1::text[]) AND push IS NOT NULL AND expires > $2`, [...names], now) : []
    const phones = new Set([...rows.map(row => row.push), ...addresses])
    const gone = phones.size ? await push.send([...phones]) : []
    // Nothing reaches that phone now. Unless it comes back soon, it must not count as scheduled.
    if (gone.length) await store.run(`UPDATE sessions SET push=NULL, due=LEAST(due,$2)
      WHERE push = ANY($1::text[])`, gone, now)
  } catch { console.warn('Push messages not sent') }
}
