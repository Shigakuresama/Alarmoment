import assert from 'node:assert/strict'
import test from 'node:test'
import { randomBytes } from 'node:crypto'
import { termsVersion as terms } from '../auth.mjs'
import { bridge } from '../bridge.mjs'
import { testDatabase } from '../testing/database.mjs'

async function accounts(t) {
  const { store, connect } = await testDatabase(t)
  const client = bridge({ store, cost: 1024 })
  const second = bridge({ store: connect(), cost: 1024 })
  const signUp = async name => (await client.request({
    action: 'register', terms, name, password: 'fictional backup fixture'
  })).token
  const one = await signUp('rivers')
  const two = await signUp('mountains')
  return { store, a: input => client.request(input, one), b: input => second.request(input, two),
    other: input => second.request(input, one) }
}
const box = () => Buffer.concat([Buffer.from('ALM1'), randomBytes(108)]).toString('base64')
const write = (data, revision = '') => ({ action: 'saveBackup', data, revision, confirm: true })
const status = { action: 'backupInfo' }

test('encrypted backups belong to one adult account and never enter group snapshots', async t => {
  const { a, b, other, store } = await accounts(t)
  const first = box()
  const stored = await a(write(first))
  assert.deepEqual(await b(status), { revision: '', saved: 0 })
  assert.deepEqual(await other(status), stored)
  assert.equal((await other({ action: 'readBackup', revision: stored.revision })).data, first)
  assert.equal(JSON.stringify(await a({ action: 'sync' })).includes(first), false)
  const own = await b(write(box()))
  assert.notEqual(own.revision, stored.revision)
  assert.equal((await store.one('SELECT count(*) AS n FROM cloud_backups')).n, 2)
  await a({ action: 'closeAccount', confirm: true })
  assert.equal((await store.one('SELECT count(*) AS n FROM cloud_backups')).n, 1)
  assert.deepEqual(await b(status), own)
})

test('replacing and removing the current snapshot requires reviewing its latest revision', async t => {
  const { a, other } = await accounts(t)
  const first = await a(write(box()))
  const data = box()
  const latest = await other(write(data, first.revision))
  await assert.rejects(a(write(box(), first.revision)), /backup_changed/)
  await assert.rejects(a({ action: 'deleteBackup', confirm: true, revision: first.revision }), /backup_changed/)
  assert.deepEqual(await a(status), latest)
  await assert.rejects(a({ action: 'deleteBackup', revision: latest.revision }), /confirm/)
  await other({ action: 'deleteBackup', confirm: true, revision: latest.revision })
  assert.deepEqual(await a(status), { revision: '', saved: 0 })
})

test('only one concurrent first save wins and latest snapshot stays readable', async t => {
  const { a, other } = await accounts(t)
  const data = [box(), box()]
  const results = await Promise.allSettled([a(write(data[0])), other(write(data[1]))])
  assert.equal(results.filter(it => it.status === 'fulfilled').length, 1)
  const index = results.findIndex(it => it.status === 'fulfilled')
  const reply = await a({ action: 'readBackup', revision: results[index].value.revision })
  assert.equal(reply.data, data[index])
})

test('only bounded versioned backup files can be stored', async t => {
  const { a } = await accounts(t)
  for (const data of ['plain text', Buffer.alloc(300).toString('base64'), 'x'.repeat(163844)])
    await assert.rejects(a(write(data)), /backup_format/)
  assert.deepEqual(await a(status), { revision: '', saved: 0 })
})
