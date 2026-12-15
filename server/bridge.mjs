import { createHmac } from 'node:crypto'
import { identity } from './auth.mjs'
import { minute, requireThat } from './clock.mjs'
import { database, digest } from './store.mjs'
import { pairs } from './pair.mjs'

// Mutations affecting another account require a new confirmation tied to a specific revision.
// A retry with the same request id returns current state without repeating the operation.
export function bridge({ file, clock = Date.now, ...options } = {}) {
  const store = database(file)
  const auth = identity(store, options)
  const groups = pairs(store)
  let pruned = -Infinity

  async function request(input, token = '') {
    const now = clock()
    requireThat(input && typeof input === 'object' && typeof input.action === 'string')
    if (now - pruned > 30 * minute) {
      store.transaction(() => {
        store.prune(now)
        groups.prune(now)
      })
      pruned = now
    }
    const result = await auth.execute(input, token, now)
    if (result?.nonce) return result
    return store.transaction(() => {
      const user = auth.user(result?.token ?? token, now)
      const name = user.name
      groups.expire(name, now)
      if (!result) {
        switch (input.action) {
          case 'sync':
            if (input.zone !== undefined) groups.zone(name, input.zone, now)
            if (input.receipts !== undefined) groups.acknowledge(name, input.receipts, now)
            break
          case 'publish':
            groups.publish(name, input, now)
            break
          case 'logout':
          case 'closeAccount':
            requireThat(input.confirm === true, 'confirm')
            if (input.action === 'closeAccount') {
              requireThat(now - user.signedIn < 10 * minute, 'recent_login', 403)
              groups.removeAccount(name, now)
            } else {
              store.run('DELETE FROM sessions WHERE hash=?', digest(token))
              store.run("DELETE FROM receipts WHERE name=? AND state <> 'stopped'", name)
            }
            return { signedOut: true }
          default: {
            requireThat(typeof input.op === 'string' && /^[a-zA-Z0-9_-]{16,80}$/.test(input.op), 'operation')
            const key = createHmac('sha256', store.codeKey).update('operation/' + JSON.stringify(input)).digest('hex')
            const old = store.one('SELECT fingerprint FROM operations WHERE name=? AND id=?', name, input.op)
            if (old) requireThat(old.fingerprint === key, 'stale', 409)
            else {
              groups.change(name, input, now)
              if (['invite','join'].includes(input.action) && input.phoneZone !== undefined)
                groups.zone(name, input.phoneZone, now)
              store.run('INSERT INTO operations VALUES(?,?,?,?)', name, input.op, now, key)
            }
          }
        }
      }
      const notices = store.all('SELECT seq,kind,gid,at FROM notices WHERE name=? AND seq>? ORDER BY seq DESC LIMIT 30',
        name, Number.isSafeInteger(input.after) ? input.after : 0).reverse()
      return { protocol: 1, now, name, uid: user.uid, linked: Boolean(user.linked), google: auth.enabled,
        expires: user.expires, ...(result?.token ? { token: result.token } : {}),
        muted: groups.muted(name), groups: groups.list(name, now), notices }
    })
  }
  return { request, google: auth.enabled, close: store.close }
}
