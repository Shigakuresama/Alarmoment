import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { handler } from '../http.mjs'
import { termsVersion } from '../auth.mjs'
import { minute } from '../clock.mjs'
import { testDatabase } from '../testing/database.mjs'

const fixture = new URL('../../contracts/fixtures/team.json', import.meta.url)
const key = n => '00000000-0000-4000-8000-' + String(n).padStart(12, '0')

test('Android reads the organizer and private guest views returned over HTTP', async t => {
  const { store, connect } = await testDatabase(t)
  const now = Date.UTC(2026, 11, 15, 16)
  async function phone(name, database) {
    const endpoint = handler({ store:database, cost:1024, clock:() => now })
    let token
    async function post(body) {
      const headers = { 'content-type':'application/json' }
      if (token) headers.authorization = 'Bearer ' + token
      const response = await endpoint(new Request('https://alarmoment.example/v1',{
        method:'POST',headers,body:JSON.stringify({ ...body, after:1000 })
      }),'v1')
      assert.equal(response.status,200,body.action)
      return response.json()
    }
    token = (await post({action:'register',terms:termsVersion,name,password:'only synthetic test accounts'})).token
    const sync = receipts => post({action:'sync',receipts})
    async function change(action, fields) {
      const g = (await sync()).groups[0]
      return post({action,op:randomUUID(),confirm:true,team:g?.team,group:g?.id,rev:g?.rev,...fields})
    }
    async function arm() {
      const g = (await sync()).groups[0]
      const e = g.events[0]
      return sync([{group:g.id,event:e.id,revision:e.revision,at:e.at,state:'armed'}])
    }
    return {sync,change,arm}
  }

  const host = await phone('alex',store)
  const first = await phone('robin',connect())
  const second = await phone('river',connect())
  await host.change('inviteMany',{name:'Trail friends',guests:['robin','river'],phoneZone:'America/Los_Angeles'})
  await host.change('add',{at:now+40*minute,days:0,zone:'America/Los_Angeles',title:'Meet at the trail',others:0})
  const invited = await second.sync()
  await first.change('join',{phoneZone:'America/New_York'})
  await host.arm()
  await first.arm()
  const partial = await host.sync()
  await second.change('join',{phoneZone:'Europe/Madrid'})
  await host.arm()
  await second.arm()
  const full = await host.sync()
  const guest = await second.sync()
  await first.change('leave',{scope:'membership'})
  const remaining = await host.sync()
  const stages = { invited,partial,full,guest,remaining }
  const ids = [full.groups[0].id,guest.groups[0].id]
  const alarm = full.groups[0].alarms[0].id
  assert.notEqual(ids[0],ids[1])
  assert.equal(full.groups[0].receipts.length,3)
  assert.equal(guest.groups[0].receipts.length,2)
  assert.notEqual(full.groups[0].rev,partial.groups[0].rev)
  let rev = 10
  for (const view of Object.values(stages)) {
    assert.equal(view.token,undefined)
    assert.equal(view.groups.length,1)
    const owner = view.name === 'alex'
    const group = view.groups[0]
    assert.equal(group.id, ids[owner ? 0 : 1])
    assert.equal(group.alarms[0].id,alarm)
    assert.equal(group.events[0].alarm,alarm)
    assert.equal(group.events[0].id,alarm + '/once')
    assert.ok(Number.isSafeInteger(group.rev))
    if (owner) group.rev = rev++
    else assert.ok(!JSON.stringify(view).includes('robin'))
    group.receipts.sort((a,b)=>a.name.localeCompare(b.name))
    view.uid = key(owner ? 1 : 2)
    group.id = key(owner ? 3 : 4)
  }
  const normalized = JSON.parse(JSON.stringify(stages).replaceAll(alarm,key(5)))
  assert.deepEqual(normalized,JSON.parse(readFileSync(fixture,'utf8')))
})
