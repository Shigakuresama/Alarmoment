import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import test from 'node:test'
import { termsVersion } from '../auth.mjs'
import { changeCheck, publicCheck } from '../checks.mjs'
import { codeWindow, day, minute } from '../clock.mjs'
import { handler } from '../http.mjs'
import { testDatabase } from '../testing/database.mjs'

const at = Date.UTC(2026, 11, 15, 16)
const strict = { strict: true, checkinIntervalMs: 10 * minute, responseWindowMs: 2 * minute }
const invite = { action: 'requestCheck', at, title: 'Practice' }

test('strict requests reject missing, malformed or overlapping timing values', () => {
  const pair = { rev: 1, checks: [] }
  const request = fields => changeCheck('test', pair, { ...invite, ...strict, ...fields }, 'alex', at - 1)
  for (const [field, invalid] of Object.entries({
    strict: [null, 1, 'true'],
    checkinIntervalMs: [undefined, null, NaN, 1.5 * minute + 0.1, '600000', minute - 1, day + 1],
    responseWindowMs: [undefined, null, NaN, minute + 0.5, '60000', minute - 1, 60 * minute + 1],
    lockEditsBeforeMs: [null, NaN, -1, 1.5, '0', 7 * day + 1]
  })) {
    for (const value of invalid) {
      const fields = { checkinIntervalMs: day, responseWindowMs: minute, [field]: value }
      assert.throws(() => request(fields), { status: 400 }, field + ' = ' + value)
    }
  }
  for (const responseWindowMs of [strict.checkinIntervalMs, strict.checkinIntervalMs + 1])
    assert.throws(() => request({ responseWindowMs }), { status: 400 })
  assert.equal(pair.checks.length, 0)
  request({ checkinIntervalMs: minute + 1, responseWindowMs: minute })
  request({ checkinIntervalMs: day, responseWindowMs: 60 * minute, lockEditsBeforeMs: 7 * day })
  assert.equal(pair.checks[0].lockEditsBeforeMs, 0)
  assert.equal(pair.checks[1].lockEditsBeforeMs, 7 * day)
  assert.equal(publicCheck('test', pair.checks[0], 'sam', at).state, 'expired')
})

const item = view => view.groups[0].checks[0]

// Separate HTTP handlers share only PostgreSQL and the controlled server clock.
async function friends(t, options = strict) {
  const { store, connect } = await testDatabase(t)
  let now = at - 30 * minute
  let group, rev, check
  async function phone(name, db) {
    const endpoint = handler({ store: db, cost: 1024, clock: () => now })
    let token
    async function post(input, status = 200) {
      const headers = { 'content-type': 'application/json' }
      if (token) headers.authorization = 'Bearer ' + token
      const response = await endpoint(new Request('https://alarmoment.example/v1', {
        method: 'POST', headers, body: JSON.stringify(input)
      }), 'v1')
      const view = await response.json()
      assert.equal(response.status, status, input.action + ' ' + (view.error ?? ''))
      if (status === 200) {
        assert.equal(view.protocol, 1)
        if (view.groups.length) {
          group = view.groups[0].id
          rev = view.groups[0].rev
        }
      }
      return view
    }
    const login = { name, password: 'synthetic test only', terms: termsVersion }
    token = (await post({ ...login, action: 'register' })).token
    return {
      sync: () => post({ action: 'sync' }),
      login: () => post({ ...login, action: 'login', confirm: true }),
      act: (action, fields = {}, status) =>
        post({ action, group, rev, check, op: randomUUID(), confirm: true, ...fields }, status)
    }
  }
  const requester = await phone('alex', store)
  const partner = await phone('sam', connect())
  await requester.act('invite', { name: 'Studio', guest: 'sam', grants: 0 })
  await partner.act('join')
  const pending = item(await requester.act('requestCheck', { ...invite, ...options }))
  check = pending.id
  const accepted = item(await partner.act('acceptCheck'))
  return { store, requester, partner, pending, accepted, time: offset => { now = at + offset } }
}

test('partner confirmations reset the schedule and a missed deadline unlocks without a penalty', async t => {
  const { requester, partner, pending, accepted, time } = await friends(t)
  assert.equal(pending.strict, true)
  assert.equal(pending.lastPartnerConfirmAt, null)
  assert.equal(pending.cheatReason, '')
  assert.equal(accepted.lastPartnerConfirmAt, at)
  assert.equal(accepted.nextCheckinAt, undefined)
  assert.equal(accepted.code, undefined)
  await partner.act('confirmPartner', {}, 409)
  time(0)
  await requester.act('confirmPartner', {}, 409)
  const start = item(await requester.sync())
  assert.equal(start.nextCheckinAt, at + 10 * minute)
  assert.equal(start.checkinDeadlineAt, at + 12 * minute)
  assert.equal(start.checkinDue, false)
  time(10 * minute)
  assert.equal(item(await partner.sync()).checkinDue, true)
  time(12 * minute - 1)
  const reset = item(await partner.act('confirmPartner'))
  assert.equal(reset.lastPartnerConfirmAt, at + 12 * minute - 1)
  assert.equal(reset.nextCheckinAt, at + 22 * minute - 1)
  assert.equal(reset.checkinDeadlineAt, at + 24 * minute - 1)
  assert.equal(reset.checkinDue, false)
  assert.equal((await requester.sync()).notices.at(-1).kind, 'partner_confirmed')
  time(13 * minute)
  const early = item(await partner.act('confirmPartner'))
  assert.equal(early.nextCheckinAt, at + 23 * minute)
  time(25 * minute)
  const missed = await requester.sync()
  assert.equal(item(missed).state, 'partner_timeout')
  assert.equal(item(missed).checkinDue, false)
  assert.equal(item(await partner.sync()).code, undefined)
  await partner.act('confirmPartner', {}, 409)
  await partner.act('sendCode', {}, 409)
  assert.equal(missed.cheatedUntil, 0)
  assert.equal((await partner.sync()).cheatedUntil, 0)
  // An offline requester that rebooted mid-ring can still report the cheat after partner_timeout.
  assert.equal((await requester.act('reportCheat', { reason: 'reboot' })).cheatedUntil, at + 25 * minute + 7 * day)
  assert.equal(item(await partner.sync()).state, 'cheated')
})

test('partner may share the code immediately, independently of check-in prompts', async t => {
  const { requester, partner, time } = await friends(t)
  await partner.act('sendCode', {}, 409)
  time(0)
  const helper = item(await partner.sync())
  assert.match(helper.code, /^\d{6}$/)
  assert.equal(item(await requester.sync()).code, undefined)
  await partner.act('sendCode')
  const shared = item(await requester.sync())
  assert.equal(shared.code, helper.code)
  assert.equal(shared.remaining, 5)
  const wrong = shared.code === '000000' ? '111111' : '000000'
  assert.equal(item(await requester.act('verifyCode', { code: wrong })).remaining, 4)
  const done = item(await requester.act('verifyCode', { code: shared.code }))
  assert.equal(done.state, 'confirmed')
  assert.equal(done.finished, at)
  assert.equal(done.code, undefined)
  await partner.act('confirmPartner', {}, 409)
})

test('only the partner can cancel from the lock boundary and neither fallback ends a strict check', async t => {
  const { requester, partner, time } = await friends(t, { ...strict, lockEditsBeforeMs: 5 * minute })
  time(-5 * minute)
  assert.equal((await requester.act('cancelCheck', {}, 409)).error, 'locked')
  time(2 * minute)
  assert.equal((await requester.act('cancelCheck', {}, 409)).error, 'locked')
  for (const outcome of ['skipped', 'backup'])
    assert.equal((await requester.act('finishCheck', { outcome }, 409)).error, 'unavailable')
  assert.equal(item(await partner.act('cancelCheck')).state, 'cancelled')
})

test('the requester can cancel just before the lock', async t => {
  const { requester, time } = await friends(t, { ...strict, lockEditsBeforeMs: minute })
  time(-minute - 1)
  assert.equal(item(await requester.act('cancelCheck')).state, 'cancelled')
})

test('a valid report persists privately on the requester across retries, login and group removal', async t => {
  const { requester, partner, time } = await friends(t)
  const report = { reason: 'permission_revoked', op: randomUUID() }
  await requester.act('reportCheat', report, 409)
  time(minute)
  await partner.act('reportCheat', report, 409)
  for (const reason of [undefined, null, 'other', 123, ['reboot']])
    await requester.act('reportCheat', { reason }, 400)
  const before = await requester.sync()
  assert.equal(before.cheatedUntil, 0)
  report.rev = before.groups[0].rev
  const result = await requester.act('reportCheat', report)
  const until = at + minute + 7 * day
  assert.equal(result.cheatedUntil, until)
  assert.equal(item(result).state, 'cheated')
  assert.equal(item(result).cheatReason, report.reason)
  assert.equal(item(result).finished, at + minute)
  assert.equal(item(result).code, undefined)
  assert.equal((await requester.sync()).cheatedUntil, until)
  time(day)
  assert.equal((await requester.act('reportCheat', report)).cheatedUntil, until)
  const other = await partner.sync()
  assert.equal(other.cheatedUntil, 0)
  assert.equal(other.notices.at(-1).kind, 'cheated')
  assert.equal(item(other).state, 'cheated')
  time(7 * day)
  assert.equal(item(await partner.sync()).state, 'cheated')
  time(7 * day + minute)
  assert.deepEqual((await partner.sync()).groups[0].checks, [])
  await partner.act('leave')
  const account = await requester.login()
  assert.deepEqual(account.groups, [])
  assert.equal(account.cheatedUntil, until)
})

test('a report never shortens a later account deadline', async t => {
  const { store, requester, time } = await friends(t)
  const later = at + 8 * day
  await store.run('UPDATE accounts SET cheated_until=$1 WHERE name=$2', later, 'alex')
  time(0)
  const result = await requester.act('reportCheat', { reason: 'emergency_exit' })
  assert.equal(result.cheatedUntil, later)
  assert.equal((await requester.sync()).cheatedUntil, later)
})

test('strict checks survive the normal code window but unlock fairly at 72 hours even with confirmations', async t => {
  const { requester, partner, time } = await friends(t, { ...strict, checkinIntervalMs: day })
  for (const offset of [day, 2 * day, 3 * day - 1]) {
    time(offset)
    assert.match(item(await partner.act('confirmPartner')).code, /^\d{6}$/)
  }
  time(3 * day)
  const capped = item(await requester.sync())
  assert.equal(capped.state, 'partner_timeout')
  assert.equal(capped.checkinDue, false)
  assert.equal(capped.checkinDeadlineAt, at + 3 * day)
  assert.equal(capped.code, undefined)
  // Even far past the last confirm window, the terminal state stays partner_timeout.
  time(5 * day)
  assert.equal(item(await partner.sync()).state, 'partner_timeout')
  assert.equal(item(await partner.sync()).checkinDue, false)
  await requester.act('finishCheck', { outcome: 'skipped' }, 409)
  assert.equal((await requester.sync()).cheatedUntil, 0)
})

test('leaving is locked during a strict check, blocking records a cheat, and stale rev does not drop reports', async t => {
  const { requester, partner, time } = await friends(t, { ...strict, lockEditsBeforeMs: 5 * minute })
  const staleView = await requester.sync()
  const staleRev = staleView.groups[0].rev
  time(-5 * minute)
  assert.equal((await requester.act('leave', {}, 409)).error, 'locked')
  time(minute)
  assert.equal((await requester.act('leave', {}, 409)).error, 'locked')
  // Partner confirms repeatedly; history collapses consecutive partner_confirmed entries.
  for (let i = 0; i < 15; i++) {
    time(minute + i * 1000)
    await partner.act('confirmPartner')
  }
  const hist = (await partner.sync()).groups[0].history
  assert.ok(hist.some(h => h.kind !== 'partner_confirmed'), 'earlier history retained')
  // Requester reports cheat with stale rev from before partner confirms — must succeed.
  assert.equal(
    (await requester.act('reportCheat', { reason: 'reboot', rev: staleRev })).cheatedUntil,
    at + minute + 14 * 1000 + 7 * day,
  )
  // Blocking during a separate active strict check still works for safety but records cheatedUntil.
  const second = await friends(t, { ...strict, lockEditsBeforeMs: 5 * minute })
  second.time(minute)
  const blocked = await second.requester.act('block')
  assert.equal(blocked.cheatedUntil, at + minute + 7 * day)
  assert.deepEqual(blocked.groups, [])
  // Blocking inside the pre-alarm lock window (before ringing starts) also records cheatedUntil.
  const third = await friends(t, { ...strict, lockEditsBeforeMs: 5 * minute })
  third.time(-4 * minute)
  const blockedEarly = await third.requester.act('block')
  assert.equal(blockedEarly.cheatedUntil, at - 4 * minute + 7 * day)
  assert.deepEqual(blockedEarly.groups, [])
})

test('legacy checks omit strict fields, expire at 30 minutes and still allow backup', async t => {
  const { requester, partner, pending, time } = await friends(t, { strict: false })
  assert.equal('strict' in pending, false)
  assert.equal('lockEditsBeforeMs' in pending, false)
  time(codeWindow - 1)
  const current = item(await partner.sync())
  assert.match(current.code, /^\d{6}$/)
  assert.equal('checkinDue' in current, false)
  await partner.act('confirmPartner', {}, 409)
  await requester.act('reportCheat', { reason: 'reboot' }, 409)
  time(codeWindow)
  assert.equal(item(await partner.sync()).state, 'expired')
  assert.equal(item(await requester.act('finishCheck', { outcome: 'backup' })).state, 'backup')
})
