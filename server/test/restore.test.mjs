import assert from 'node:assert/strict'
import test from 'node:test'
import { termsVersion as terms } from '../auth.mjs'
import { bridge } from '../bridge.mjs'
import { day, minute } from '../clock.mjs'
import { testDatabase } from '../testing/database.mjs'

const sample = { name: 'sample', password: 'illustrative test value', terms }
const invalid = (call, reason) => assert.rejects(call, error => error.message === reason)

async function setup(t) {
  const { store, connect } = await testDatabase(t)
  let now = Date.UTC(2026, 11, 15)
  const instance = pool => bridge({ store: pool, cost: 1024, clock: () => now })
  const first = instance(store)
  const initial = await first.request({ action: 'register', ...sample })
  const provision = async (token = initial.token) => {
    const reply = await first.request({ action: 'prepareRestore' }, token)
    assert.deepEqual(Object.keys(reply), ['transfer'])
    assert.match(reply.transfer, /^[\w-]{43}$/)
    return reply.transfer
  }
  const move = (transfer, server = first) => server.request({ action: 'restore', transfer })
  return { store, initial, first, other: instance(connect()), provision, move, tick: ms => { now += ms } }
}

test('Android transfer rotates sign-in once, stays valid while used and requires fresh authorization for deletion', async t => {
  const { initial, provision, move, first, other, tick, store } = await setup(t)
  const transfer = await provision()
  const record = await store.one('SELECT restore_hash FROM sessions')
  assert.ok(record.restore_hash && record.restore_hash !== transfer)
  assert.notEqual(transfer, initial.token)
  assert.equal(initial.restored, false)
  tick(80 * day)
  const next = await move(transfer, other)
  assert.equal(next.uid, initial.uid)
  assert.equal(next.restored, true)
  assert.notEqual(next.token, initial.token)
  assert.equal(next.expires, initial.expires + 80 * day)
  assert.equal(next.transfer, undefined)
  await invalid(move(transfer), 'restore_expired')
  await invalid(first.request({ action: 'sync' }, initial.token), 'session')
  assert.equal((await first.request({ action: 'sync' }, next.token)).uid, initial.uid)
  await invalid(first.request({ action: 'closeAccount', confirm: true }, next.token), 'recent_login')
  tick(80 * day)
  assert.equal((await first.request({ action: 'sync' }, next.token)).restored, true)
  await invalid(first.request({ action: 'closeAccount', confirm: true }, next.token), 'recent_login')
  const replacement = await provision(next.token)
  tick(90 * day)
  await invalid(move(replacement), 'restore_expired')
  await invalid(first.request({ action: 'sync' }, next.token), 'session')
})

test('competing devices cannot both consume an Android transfer', async t => {
  const { first, other, provision, move, store } = await setup(t)
  const transfer = await provision()
  const attempts = await Promise.allSettled([move(transfer, first), move(transfer, other)])
  assert.equal(attempts.filter(item => item.status === 'fulfilled').length, 1)
  assert.equal(attempts.find(item => item.status === 'rejected').reason.message, 'restore_expired')
  assert.equal((await store.one('SELECT count(*) n FROM sessions')).n, 1)
})

test('sign-out, new sign-in and account deletion invalidate earlier transfer material', async t => {
  const { first, initial, provision, move } = await setup(t)
  const login = () => first.request({ ...sample, action: 'login', confirm: true })
  const one = await provision()
  const two = await provision()
  await invalid(move(one), 'restore_expired')
  await first.request({ action: 'logout', confirm: true }, initial.token)
  await invalid(move(two), 'restore_expired')
  const signin = await login()
  const three = await provision(signin.token)
  const current = await login()
  await invalid(move(three), 'restore_expired')
  const four = await provision(current.token)
  await first.request({ action: 'closeAccount', confirm: true }, current.token)
  await first.request({ action: 'register', ...sample })
  await invalid(move(four), 'restore_expired')
})

test('a transfer never counts as a recent interactive login, even right after registration', async t => {
  const { first, initial, provision, move, tick } = await setup(t)
  await invalid(first.request({ action: 'prepareRestore' }), 'session')
  const next = await move(await provision())
  assert.equal(next.uid, initial.uid)
  await invalid(first.request({ action: 'closeAccount', confirm: true }, next.token), 'recent_login')
  tick(minute)
  const fresh = await first.request({ ...sample, action: 'login', confirm: true })
  assert.equal(fresh.restored, false)
  assert.equal((await first.request({ action: 'closeAccount', confirm: true }, fresh.token)).signedOut, true)
})
