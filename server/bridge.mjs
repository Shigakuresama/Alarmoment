import { createHmac } from 'node:crypto'
import { aiActions, assistant } from './ai.mjs'
import { backupActions, backup } from './backups.mjs'
import { identity } from './auth.mjs'
import { day, minute, requireThat } from './clock.mjs'
import { digest, prune } from './store.mjs'
import { pairs } from './pair.mjs'
import { follow, tell } from './push.mjs'
import { hasPremium } from './premium.mjs'

// Stable fingerprints survive JSON member reordering during Android process recreation.
function canonical(value) {
  if (Array.isArray(value)) return value.map(canonical)
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.keys(value).sort().map(key => [key, canonical(value[key])]))
  }
  return value
}

async function operation(tx, name, input) {
  requireThat(typeof input?.op === 'string' && /^[a-zA-Z0-9_-]{16,80}$/.test(input.op), 'operation')
  const fingerprint = createHmac('sha256', tx.codeKey)
    .update('operation/' + JSON.stringify(canonical(input))).digest('hex')
  const old = await tx.one('SELECT fingerprint FROM operations WHERE name=$1 AND id=$2', name, input.op)
  requireThat(!old || old.fingerprint === fingerprint, 'stale', 409)
  return { applied: Boolean(old), fingerprint }
}

async function apply(tx, groups, user, input, token, now) {
  const name = user.name
  switch (input.action) {
    case 'sync':
      if (input.zone !== undefined) await groups.zone(name, input.zone, now)
      if (input.receipts !== undefined) await groups.acknowledge(name, input.receipts, now)
      break
    case 'operationStatus': {
      const { applied } = await operation(tx, name, input.candidate)
      return { applied }
    }
    case 'publish':
      requireThat(!user.restricted, 'restricted', 403)
      await groups.publish(name, input, now)
      break
    case 'logout':
    case 'closeAccount':
      requireThat(input.confirm === true, 'confirm')
      if (input.action === 'closeAccount') {
        requireThat(!user.restored && now - user.signedIn < 10 * minute, 'recent_login', 403)
        await groups.removeAccount(name, now)
      } else {
        await tx.run('DELETE FROM sessions WHERE hash=$1', digest(token))
        await tx.run("DELETE FROM receipts WHERE name=$1 AND state <> 'stopped'", name)
      }
      return { signedOut: true }
    default: {
      const { applied, fingerprint } = await operation(tx, name, input)
      if (!applied) {
        requireThat(!user.restricted, 'restricted', 403)
        const result = await groups.change(name, input, now)
        if (input.action === 'reportCheat' || (input.action === 'block' && result === true)) {
          user.cheatedUntil = Math.max(user.cheatedUntil || 0, now + 7 * day)
          await tx.run('UPDATE accounts SET cheated_until=$1 WHERE name=$2', user.cheatedUntil, name)
        }
        if (['invite','inviteMany','join'].includes(input.action) && input.phoneZone !== undefined)
          await groups.zone(name, input.phoneZone, now)
        await tx.run('INSERT INTO operations(name,id,at,fingerprint) VALUES($1,$2,$3,$4)', name, input.op, now, fingerprint)
      }
      return { applied: true }
    }
  }
  return {}
}

export function bridge({ store, clock = Date.now, model, aiDailyLimit, push, ...options }) {
  const auth = identity(store, options)
  const ai = assistant({ store, auth, model, limit: aiDailyLimit })
  let nextPrune = 0
  async function request(input, token = '') {
    requireThat(input && typeof input === 'object' && typeof input.action === 'string')
    const now = clock()
    const prepare = await auth.prepare(input, token, now)
    if (now >= nextPrune) {
      let names
      nextPrune = await store.transaction(async tx => {
        names = new Set()
        if (await prune(tx, now) && await pairs(tx, names).prune(now)) {
          await tx.run("UPDATE maintenance SET due=$1 WHERE task='prune'", now + minute)
          return now + minute
        }
        return now + 15 * minute
      })
      await tell(store, push, { names }, now)
    }
    if (aiActions.has(input.action)) return ai(input, token, now)
    let news
    const reply = await store.transaction(async tx => {
      // A repeated transaction starts its own list.
      news = { names: new Set(), addresses: [] }
      const groups = pairs(tx, news.names)
      const result = await prepare?.(tx)
      if (result?.former) news.addresses.push(result.former)
      if (result?.nonce || result?.transfer) return result
      if (result?.remove) {
        requireThat(input.confirm === true, 'confirm')
        await groups.removeAccount(result.remove, now)
        return { signedOut: true }
      }
      const user = result?.user ?? await auth.user(tx, token, now)
      const { name } = user
      if (!result && backupActions.has(input.action)) return backup(tx, user, input, now)
      await groups.expire(name, now)
      const outcome = result ? {} : await apply(tx, groups, user, input, token, now)
      if (outcome.signedOut) return outcome
      const timing = await follow(tx, push, user, input, now)
      const notices = await tx.all(`SELECT seq,kind,gid,at FROM notices WHERE name=$1 AND seq>$2
        ORDER BY seq DESC LIMIT 30`, name, Number.isSafeInteger(input.after) ? input.after : 0)
      // Only premium accounts carry the flag, so older replies stay the same.
      const premium = await hasPremium(tx, name, now) ? { premium: true } : {}
      news.names.delete(name)
      return { protocol: 1, now, name, uid: user.uid, restored: user.restored, restricted: user.restricted, linked: Boolean(user.linked), google: auth.enabled,
        cheatedUntil: user.cheatedUntil, expires: user.expires, ...(result?.token ? { token: result.token } : {}), ...premium, ...outcome, ...timing,
        muted: await groups.muted(name), groups: await groups.list(name, now, user.due != null), notices: notices.reverse() }
    })
    await tell(store, push, news, now)
    return reply
  }
  return { request, google: auth.enabled }
}
