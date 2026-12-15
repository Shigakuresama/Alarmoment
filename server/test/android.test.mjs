import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { handler } from '../http.mjs'
import { termsVersion } from '../auth.mjs'
import { minute } from '../clock.mjs'
import { testDatabase } from '../testing/database.mjs'

const example = new URL('../../contracts/fixtures/friend-check.json', import.meta.url)
const id = n => '00000000-0000-4000-8000-' + String(n).padStart(12, '0')

// Compare real HTTP responses with Android's example. Only the generated IDs and code vary.
test('an Android check-in needs consent and delivers one code across independent functions', async t => {
  const { store, connect } = await testDatabase(t)
  let now = Date.UTC(2026, 11, 15, 16, 0)
  async function phone(name, peer, db) {
    const endpoint = handler({ store: db, cost: 1024, clock: () => now })
    let token
    async function post(body, status = 200) {
      const headers = { 'x-vercel-forwarded-for': peer, 'content-type': 'application/json' }
      if (token) headers.authorization = 'Bearer ' + token
      const response = await endpoint(new Request('https://alarmoment.example/v1', {
        method: 'POST', headers, body: JSON.stringify(body)
      }), 'v1')
      assert.equal(response.status, status, body.action)
      return response.json()
    }
    const account = await post({ action: 'register', terms: termsVersion, name, password: 'synthetic test only' })
    token = account.token
    return {
      sync: () => post({ action: 'sync', after: 1000 }),
      act: (action, fields, status) => post({ action, confirm: true, op: randomUUID(), ...fields }, status)
    }
  }

  const alex = await phone('alex', '192.0.2.1', store)
  const sam = await phone('sam', '192.0.2.2', connect())
  const invite = await alex.act('invite', { guest: 'sam', name: 'Studio', grants: 0 })
  const { id: group, rev } = invite.groups[0]
  const joined = await sam.act('join', { group, rev })
  const when = now + 5 * minute
  const request = await alex.act('requestCheck', { group, rev: joined.groups[0].rev, at: when, title: 'Practice' })
  const check = request.groups[0].checks[0].id
  const change = view => ({ group, rev: view.groups[0].rev, check })
  const pending = await sam.sync()
  await sam.act('acceptCheck', change(pending))
  const accepted = await alex.sync()
  assert.equal(accepted.groups[0].checks[0].code, undefined)
  now = when
  await alex.act('askCode', change(accepted))
  const helper = await sam.sync()
  const code = helper.groups[0].checks[0].code
  assert.match(code, /^\d{6}$/)
  const waiting = await alex.sync()
  assert.equal(waiting.groups[0].checks[0].code, undefined)
  await sam.act('sendCode', change(helper))
  const received = await alex.sync()
  assert.equal(received.groups[0].checks[0].code, code)
  await alex.act('verifyCode', { ...change(received), code })
  const done = await alex.sync()
  assert.equal(done.groups[0].checks[0].state, 'confirmed')
  assert.equal(done.groups[0].checks[0].code, undefined)
  const used = await alex.act('verifyCode', { ...change(done), code }, 409)
  assert.equal(used.error, 'unavailable')

  const stages = { pending, accepted, helper, waiting, received, done }
  for (const view of Object.values(stages)) {
    assert.equal(view.token, undefined)
    assert.equal(view.groups.length, 1)
    view.uid = id(view.name === 'alex' ? 1 : 2)
    const current = view.groups[0]
    assert.equal(current.id, group)
    current.id = id(3)
    const entry = current.checks[0]
    assert.equal(entry.id, check)
    entry.id = id(4)
    if (entry.code !== undefined) {
      assert.equal(entry.code, code)
      entry.code = '001234'
    }
  }
  assert.deepEqual(stages, JSON.parse(readFileSync(example, 'utf8')))
})
