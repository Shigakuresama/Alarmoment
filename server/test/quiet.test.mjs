import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import test from 'node:test'
import { termsVersion as terms } from '../auth.mjs'
import { bridge } from '../bridge.mjs'
import { day, minute, nextCheck } from '../clock.mjs'
import { liftRestriction, listReports, reviewReport } from '../operator.mjs'
import { digest } from '../store.mjs'
import { testDatabase } from '../testing/database.mjs'

const hour = 60 * minute
const password = 'synthetic test only'
const address = name => (name + '-phone-').padEnd(22, '0')
const rejects = (call, reason) => assert.rejects(call, error => error.message === reason)

// Stands in for Google: it notes whom it was asked to reach and knows which addresses are gone.
function google() {
  const sent = [], gone = new Set()
  return { sent, gone, settings: { project: 'sample', key: 'public', apps: {} }, before: async () => {},
    async send(addresses) {
      await this.before()
      sent.push(...addresses)
      return addresses.filter(address => gone.has(address))
    } }
}

async function setup(t, { push = google() } = {}) {
  const { store } = await testDatabase(t)
  let now = Date.UTC(2026, 11, 15, 16)
  const app = bridge({ store, push, cost: 1024, clock: () => now })
  async function person(name, updated = true) {
    const enter = (action, fields) => app.request({ action, name, password, terms, ...fields })
    let { token, uid } = await enter('register')
    const send = input => app.request(input, token)
    const sync = (fields = {}) => send({ action: 'sync', ...(updated ? { next: true } : {}), ...fields })
    const group = async () => (await sync()).groups[0]
    const act = async (action, fields = {}, view) => {
      const g = view ?? await group()
      return send({ action, op: randomUUID(), confirm: true, group: g?.id, rev: g?.rev, team: g?.team, ...fields })
    }
    // Every alarm of the group, as the phone reports it.
    const report = async (state = 'armed') => {
      const g = await group()
      return sync({ receipts: g.events.map(e => ({ group: g.id, event: e.id, revision: e.revision, at: e.at, state })) })
    }
    const session = () => store.one('SELECT push, due, xmin::text AS version FROM sessions WHERE name=$1', name)
    return { name, uid, app, send, sync, group, act, report, session,
      enter: async (action, fields) => { const reply = await enter(action, fields); token = reply.token; return reply } }
  }
  // Whom Google was asked to reach during some work, in order of name.
  const told = async work => { push.sent.length = 0; await work(); return push.sent.toSorted() }
  return { store, app, push, person, told, tick: ms => { now += ms }, at: () => now, set: ms => { now = ms } }
}

async function pair(t, options) {
  const base = await setup(t, options)
  const a = await base.person('alex'), b = await base.person('sam')
  for (const phone of [a, b]) await phone.sync({ push: address(phone.name) })
  await a.act('invite', { guest: 'sam', name: 'Studio', grants: 3 })
  await b.act('join')
  return { ...base, a, b }
}

const alarm = (now, fields = {}) => ({ at: now + 30 * minute, title: 'Sample', zone: 'UTC', days: 0, others: 0, ...fields })

test('all phones look for changes in the same few minutes: once a day with messages, every three hours without', () => {
  const start = Date.UTC(2026, 11, 15)
  const spread = 10 * minute
  for (let index = 0; index < 300; index++) {
    const uid = randomUUID()
    const now = start + index * 17 * minute
    for (const [reachable, every] of [[true, day], [false, 3 * hour]]) {
      const next = nextCheck(uid, now, reachable)
      assert.ok((next - start - 19 * hour + 9 * day) % every < spread)
      // A phone that has just been here does not come back within half an hour.
      assert.ok(next >= now + 30 * minute && next < now + 30 * minute + every)
      assert.equal(nextCheck(uid, next, reachable), next + every)
    }
  }
})

test('a phone hears when to look again only if it asks, and that is written down only when it moves', async t => {
  const { person, set } = await setup(t)
  const a = await person('alex', false)
  const plain = await a.sync()
  assert.equal(plain.next, undefined)
  assert.equal(plain.push, undefined)
  assert.equal((await a.session()).due, null)
  const now = Date.UTC(2026, 11, 15, 16)
  const first = await a.sync({ next: true })
  assert.equal(first.next, nextCheck(a.uid, now, false))
  const saved = await a.session()
  assert.equal(saved.due, first.next)
  set(now + 5 * minute)
  assert.equal((await a.sync({ next: true })).next, first.next)
  assert.equal((await a.session()).version, saved.version)
  set(first.next)
  assert.equal((await a.sync({ next: true })).next, first.next + 3 * hour)
  // Someone who signs in hears it at once.
  const login = await a.enter('login', { confirm: true, next: true })
  assert.equal(login.next, first.next + 3 * hour)
})

test('settings for messages go to a phone that asks, until the service knows its address', async t => {
  const { person, push, at } = await setup(t)
  const a = await person('alex')
  const offer = await a.sync()
  assert.deepEqual(offer.push, push.settings)
  // An address that makes no sense is left out. The rest of the sync still counts.
  for (const wrong of ['short', 'has spaces in the middle', 7, null, 'x'.repeat(65)]) {
    const reply = await a.sync({ push: wrong })
    assert.deepEqual(reply.push, push.settings)
    assert.equal(reply.next, nextCheck(a.uid, at(), false))
  }
  // From then on the phone can say that changes arrive on their own.
  const known = await a.sync({ push: address('alex') })
  assert.equal(known.push, true)
  assert.equal(known.next, nextCheck(a.uid, at(), true))
  assert.equal((await a.session()).push, address('alex'))
  assert.equal((await a.sync()).push, true)
  // A phone that lost Google Play services says so, and looks more often again.
  const without = await a.sync({ push: '' })
  assert.deepEqual(without.push, push.settings)
  assert.equal(without.next, nextCheck(a.uid, at(), false))
})

test('without a key for messages, phones look every three hours and hear nothing about Google', async t => {
  const { person, at, store } = await setup(t, { push: null })
  const a = await person('alex')
  const reply = await a.sync({ push: address('alex') })
  assert.equal(reply.push, undefined)
  assert.equal(reply.next, nextCheck(a.uid, at(), false))
  assert.equal((await a.session()).push, null)
  // The key is gone, and the address from before does not help without it.
  await store.run('UPDATE sessions SET push=$1', address('alex'))
  const later = await a.sync()
  assert.equal(later.push, undefined)
  assert.equal(later.next, nextCheck(a.uid, at(), false))
})

test('a change is told once to everyone else it concerns, and never to who made it', async t => {
  const { a, b, told, at, tick } = await pair(t)
  const [alex, sam] = [[address('alex')], [address('sam')]]
  assert.deepEqual(await told(() => a.act('leave')), sam)
  assert.deepEqual(await told(() => a.act('invite', { guest: 'sam', name: 'Studio', grants: 15 })), sam)
  assert.deepEqual(await told(() => b.act('join')), alex)
  const add = { ...alarm(at()), op: randomUUID() }
  const before = await a.group()
  assert.deepEqual(await told(() => a.act('add', add, before)), sam)
  assert.deepEqual(await told(() => a.act('add', add, before)), [], 'the same request again')
  const { id } = (await a.group()).alarms[0]
  assert.deepEqual(await told(() => a.act('edit', { ...alarm(at()), alarm: id, title: 'Other' })), sam)
  assert.deepEqual(await told(() => rejects(b.act('rights', { grants: 0 }), 'permission')), [])
  // What a phone reports about itself waits until the others look.
  assert.deepEqual(await told(() => b.report()), [])
  assert.deepEqual(await told(() => b.report('stopped')), [])
  assert.deepEqual(await told(() => b.sync({ zone: 'Europe/Madrid' })), [])
  const feed = { feed: randomUUID(), rule: digest('rule'), source: digest('source'), lead: 10,
    entries: [{ key: digest('event'), at: at() + 50 * minute }] }
  assert.deepEqual(await told(() => b.act('connect', feed)), alex)
  const publish = (generation, moved) => b.send({ action: 'publish', group: before.id, feed: feed.feed, rule: feed.rule,
    generation, complete: true, entries: [{ ...feed.entries[0], at: feed.entries[0].at + moved }] })
  assert.deepEqual(await told(() => publish(1, 0)), [], 'the same times')
  assert.deepEqual(await told(() => publish(2, minute)), alex)
  assert.deepEqual(await told(() => a.act('requestCheck', { title: 'Get up', at: at() + minute })), sam)
  const check = (await a.group()).checks[0].id
  assert.deepEqual(await told(() => b.act('acceptCheck', { check })), alex)
  tick(minute)
  assert.deepEqual(await told(() => a.act('askCode', { check })), sam)
  assert.deepEqual(await told(() => b.act('sendCode', { check })), alex)
  assert.deepEqual(await told(() => b.act('leave')), alex)
  await a.act('invite', { guest: 'sam', name: 'One', grants: 0 })
  await a.act('invite', { guest: 'sam', name: 'Two', grants: 0 })
  assert.deepEqual(await told(() => a.act('block')), sam, 'two groups, one message')
})

test('an invitation that runs out is told to who sent it, unless their own phone noticed', async t => {
  const { a, b, person, told, at, set } = await pair(t)
  const expired = async phone => {
    await a.act('invite', { guest: 'sam', name: 'Once', grants: 0 })
    const end = at() + 7 * day
    // The cleanup every 15 minutes finds nothing yet.
    set(end - minute)
    await phone.sync()
    set(end)
    return told(() => phone.sync())
  }
  assert.deepEqual(await expired(b), [address('alex')])
  assert.deepEqual(await expired(a), [])
  // Someone else's visit can be the first one that cleans up.
  const pat = await person('pat')
  await a.act('invite', { guest: 'sam', name: 'Once more', grants: 0 })
  set(at() + 7 * day)
  assert.deepEqual(await told(() => pat.sync()), [address('alex')])
})

test('an organizer reaches every guest of a larger group with one change', async t => {
  const { person, told, at } = await setup(t)
  const [a, b, c, d] = [await person('alex'), await person('robin'), await person('river'), await person('sky')]
  for (const phone of [a, b, c, d]) await phone.sync({ push: address(phone.name) })
  const guests = [address('river'), address('robin')]
  assert.deepEqual(await told(() => a.act('inviteMany', { name: 'Trail', guests: ['robin', 'river'] })), guests)
  assert.deepEqual(await told(() => b.act('join')), [address('alex')])
  assert.deepEqual(await told(() => a.act('add', alarm(at()))), guests)
  assert.deepEqual(await told(() => a.act('addMembers', { guests: ['sky'] })), [address('sky')])
  assert.deepEqual(await told(() => a.act('removeMember', { member: 'river' })), [address('river')])
  assert.deepEqual(await told(() => a.act('leave')), [address('robin'), address('sky')])
})

test('a message leaves only after the change is saved, and one that fails changes nothing', async t => {
  const { a, b, push, at } = await pair(t)
  let seen
  push.before = async () => { seen = (await b.group()).alarms.length }
  await a.act('add', alarm(at()))
  assert.equal(seen, 1)
  const warned = t.mock.method(console, 'warn', () => {})
  push.before = async () => { throw new Error('out of order') }
  const reply = await a.act('add', alarm(at(), { title: 'Second' }))
  assert.equal(reply.groups[0].alarms.length, 2)
  assert.equal((await b.group()).alarms.length, 2)
  assert.equal(warned.mock.callCount(), 1)
})

test('an address ends with the sign-in, and the phone that was replaced hears about it once', async t => {
  const { a, b, store, told } = await pair(t)
  const [alex, sam] = [[address('alex')], [address('sam')]]
  assert.deepEqual(await told(() => a.enter('login', { confirm: true })), alex)
  assert.equal((await a.session()).push, null)
  assert.equal((await a.session()).due, null)
  assert.deepEqual(await told(() => a.enter('login', { confirm: true })), [])
  await a.sync({ push: address('alex') })
  const { transfer } = await a.send({ action: 'prepareRestore' })
  assert.deepEqual(await told(() => a.app.request({ action: 'restore', transfer })), alex)
  assert.equal((await a.session()).push, null)
  await a.enter('login', { confirm: true })
  await a.sync({ push: address('alex') })
  assert.deepEqual(await told(() => a.send({ action: 'logout', confirm: true })), [])
  assert.equal(await a.session(), undefined)
  await a.enter('login')
  await a.sync({ push: address('alex') })
  // On the website: the phone that was signed in, and the other member of the group.
  const erase = () => a.app.request({ action: 'deleteWithPassword', name: 'alex', password, confirm: true })
  assert.deepEqual(await told(erase), [...alex, ...sam])
  assert.deepEqual(await told(() => b.send({ action: 'closeAccount', confirm: true })), [])
  assert.equal((await store.one('SELECT count(*) n FROM sessions')).n, 0)
})

test('an address belongs to the account that used it last', async t => {
  const { a, b, told, at } = await pair(t)
  // Alex gave the phone away without a connection, and Sam signs in on it.
  await b.sync({ push: address('alex') })
  assert.equal((await a.session()).push, null)
  assert.deepEqual(await told(() => a.act('add', alarm(at()))), [address('alex')])
  assert.deepEqual(await told(() => b.act('add', alarm(at()))), [])
})

test('an address that is gone is forgotten, and its phone gets new settings', async t => {
  const { a, b, push, told, at } = await pair(t)
  push.gone.add(address('sam'))
  assert.deepEqual(await told(() => a.act('add', alarm(at()))), [address('sam')])
  assert.equal((await b.session()).push, null)
  assert.deepEqual(await told(() => a.act('add', alarm(at()))), [])
  assert.deepEqual((await b.sync()).push, push.settings)
})

test('an operator decision reaches the people it concerns', async t => {
  const { a, b, person, push, store, told, at } = await pair(t)
  const pat = await person('pat')
  await pat.sync({ push: address('pat') })
  await a.act('invite', { guest: 'pat', name: 'Lunch', grants: 0 })
  await b.act('block', { report: 'spam' })
  const [{ id }] = await listReports(store, at())
  assert.deepEqual(await told(() => reviewReport(store, id, 'restrict', at(), push)), [address('alex'), address('pat')])
  assert.equal((await a.sync()).restricted, true)
  assert.deepEqual(await told(() => liftRestriction(store, a.uid, at(), at(), push)), [address('alex')])
  assert.equal((await a.sync()).restricted, false)
})

test('a phone that keeps its checks stands by its last report, and one that misses them does not', async t => {
  const { a, b, tick, set } = await pair(t)
  const start = Date.UTC(2026, 11, 15, 16)
  await a.act('add', alarm(start, { at: start + 3 * day }))
  await a.report()
  const { next } = await b.report()
  const sam = async view => (await view()).groups[0].receipts.find(r => r.name === 'sam')
  tick(20 * minute)
  const receipt = await sam(a.sync)
  assert.equal(receipt.seen, start)
  assert.equal(receipt.until, next + 2 * hour)
  // Sam's phone looks for changes on time and has nothing new to report.
  set(next)
  const later = (await b.sync()).next
  assert.equal((await sam(a.sync)).until, later + 2 * hour)
  assert.equal((await sam(a.sync)).seen, start)
  // Then it goes quiet. Nothing it said is taken back, only how long it counts.
  set(later + 3 * hour)
  assert.equal((await sam(a.sync)).until, later + 2 * hour)
  // Alex hears the same after an own change, which cannot carry the question.
  const reply = await a.act('add', alarm(later + 3 * hour))
  assert.equal(reply.groups[0].receipts.find(r => r.name === 'sam').until, later + 2 * hour)
})

test('a phone Google can no longer reach counts for two more hours, not for a day', async t => {
  const { a, b, push, at } = await pair(t)
  await a.act('add', alarm(at(), { at: at() + 3 * day }))
  await b.report()
  push.gone.add(address('sam'))
  await a.act('add', alarm(at()))
  const receipt = (await a.group()).receipts.find(r => r.name === 'sam')
  assert.equal(receipt.until, at() + 2 * hour)
})

test('versions that count a phone for thirty minutes see a quiet one that keeps its checks as scheduled', async t => {
  const { person, push, store, set } = await setup(t)
  const start = Date.UTC(2026, 11, 15, 16)
  const old = await person('alex', false), b = await person('sam'), c = await person('river', false)
  await b.sync({ push: address('sam') })
  await old.act('inviteMany', { name: 'Trail', guests: ['sam', 'river'] })
  await old.act('add', alarm(start, { at: start + 3 * day }))
  for (const phone of [b, c]) await phone.act('join')
  const { next } = await b.report()
  await c.report()
  const receipt = async name => (await old.group()).receipts.find(r => r.name === name)
  const counts = async name => { const { seen } = await receipt(name); return seen <= at() && at() - seen <= 30 * minute }
  let clock = start
  const at = () => clock
  const move = ms => { clock = ms; set(ms) }
  assert.equal((await receipt('sam')).seen, start)
  for (const later of [20 * minute, 2 * hour, next - start + 119 * minute]) {
    move(start + later)
    assert.equal(await counts('sam'), true)
    assert.equal((await receipt('sam')).until, undefined)
    // They look every 15 minutes and must not lose it in between.
    assert.ok(at() - (await receipt('sam')).seen <= 15 * minute)
  }
  // An older phone reports every 15 minutes itself, so its silence counts as before.
  assert.equal((await receipt('river')).seen, start)
  move(next + 2 * hour + 1)
  assert.equal(await counts('sam'), false)
  assert.equal((await receipt('sam')).seen, start)
})
