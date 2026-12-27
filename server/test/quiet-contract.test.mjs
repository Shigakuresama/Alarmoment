import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { handler } from '../http.mjs'
import { termsVersion } from '../auth.mjs'
import { day, minute } from '../clock.mjs'
import { testDatabase } from '../testing/database.mjs'

const fixture = new URL('../../contracts/fixtures/quiet-phones.json', import.meta.url)
const key = n => '00000000-0000-4000-8000-' + String(n).padStart(12, '0')
const settings = { project: 'sample-project', key: 'fictional-public-key-0001', apps: {
  'app.bridgealarm.dev': '1:123456789012:android:abcdef0123456789' } }

test('Android reads when to look again, how to register for messages and until when a phone counts', async t => {
  const { store, connect } = await testDatabase(t)
  let now = Date.UTC(2026, 11, 15, 16)
  const push = { settings, send: async () => [] }
  async function phone(name, database) {
    const endpoint = handler({ store: database, push, cost: 1024, clock: () => now })
    let token
    async function post(body) {
      const headers = { 'content-type': 'application/json' }
      if (token) headers.authorization = 'Bearer ' + token
      const response = await endpoint(new Request('https://alarmoment.example/v1', {
        method: 'POST', headers, body: JSON.stringify({ ...body, after: 1000 })
      }), 'v1')
      assert.equal(response.status, 200, body.action)
      return response.json()
    }
    const first = await post({ action: 'register', terms: termsVersion, name, password: 'synthetic test only', next: true })
    token = first.token
    const sync = fields => post({ action: 'sync', next: true, ...fields })
    const change = async (action, fields) => {
      const g = (await sync()).groups[0]
      return post({ action, op: randomUUID(), confirm: true, group: g?.id, rev: g?.rev, ...fields })
    }
    const arm = async () => {
      const { groups: [g] } = await sync({ push: name + '-phone-00000000001' })
      return sync({ receipts: g.events.map(e => ({ group: g.id, event: e.id, revision: e.revision, at: e.at, state: 'armed' })) })
    }
    return { first, sync, change, arm }
  }
  const alex = await phone('alex', store), sam = await phone('sam', connect())
  await alex.change('invite', { guest: 'sam', name: 'Studio', grants: 0 })
  await sam.change('join')
  await alex.change('add', { at: now + 3 * day, days: 0, zone: 'UTC', title: 'Meet at the studio', others: 0 })
  await alex.arm()
  const { next } = await sam.arm()
  // Two hours later nothing has changed. Then Sam's phone misses its next look, and Alex opens the group again.
  now += 2 * 60 * minute
  const slept = await alex.sync()
  now = next + 3 * 60 * minute
  const missed = await alex.sync()

  const stages = { offer: alex.first, slept, missed }
  // The minute within the shared ten comes from the random account ID.
  const spread = uid => parseInt(uid.slice(0, 8), 16) % (10 * minute)
  const late = { alex: spread(alex.first.uid), sam: spread(sam.first.uid) }
  const group = slept.groups[0].id, alarm = slept.groups[0].alarms[0].id
  missed.now -= late.sam
  for (const view of Object.values(stages)) {
    delete view.token
    view.uid = key(1)
    view.next -= late.alex
    for (const g of view.groups) for (const r of g.receipts) r.until -= late[r.name]
  }
  const normalized = JSON.parse(JSON.stringify(stages).replaceAll(group, key(3)).replaceAll(alarm, key(5)))
  assert.deepEqual(normalized, JSON.parse(readFileSync(fixture, 'utf8')))
})
