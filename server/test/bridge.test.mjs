import { testDatabase, testService } from '../testing/database.mjs'
import { termsVersion as terms } from '../auth.mjs'
import { pairs } from '../pair.mjs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import test from 'node:test'
import { day, minute } from '../clock.mjs'
import { digest } from '../store.mjs'

const secret = 'sample passphrase only'
const rejects = (call, code) => assert.rejects(call, e => e.message === code)
async function people(t, grants = 3, pending = false) {
  let now = Date.parse('2026-12-15T15:00:00Z')
  const app = await testService(t, { clock: () => now, cost: 1024 })
  const person = async name => {
    const { token } = await app.request({ action:'register', terms, name, password:secret })
    const request = input => app.request(input,token)
    const sync = receipts => request({ action:'sync', receipts })
    const group = async () => (await sync()).groups[0]
    const act = async (action, fields = {}, view) => {
      const g = view ?? await group()
      return request({ action, group:g?.id, rev:g?.rev, op:randomUUID(), confirm:true, ...fields })
    }
    const reenter = () => app.request({action:'login',name,password:secret,confirm:true})
    return { request, sync, group, act, reenter }
  }
  const a = await person('alex'), b = await person('sam'), stranger = await person('pat')
  await a.act('invite', { name:'Morning crew', guest:'sam', grants })
  if (!pending) await b.act('join')
  return { a,b,stranger, now, tick: delta => { now += delta } }
}
const manual = (now, days = 0) => ({
  at:now + 3 * minute, days, zone:'America/Los_Angeles', title:'Get ready', others:12
})
const calendar = now => ({
  feed:randomUUID(), rule:digest('chosen rule'), source:digest('shared source'), lead:10,
  entries:[{ key:digest('one event'), at:now+20*minute }]
})

test('invite is delivered once, no member changes before accepting, immediate delivery after accepting', async t => {
  const {a,b,stranger,now} = await people(t,3,true)
  const invite = await b.sync()
  assert.equal(invite.notices[0].kind,'invitation')
  assert.equal(invite.groups[0].joined,false)
  assert.equal((await b.request({action:'sync',after:invite.notices[0].seq})).notices.length,0)
  await rejects(a.act('join'),'permission')
  await rejects(b.act('add',manual(now)),'permission')
  await a.act('add',manual(now))
  await rejects(b.act('join',{},invite.groups[0]),'stale')
  await rejects(b.act('join',{confirm:false}),'confirm')
  await b.act('join')
  await b.act('add',{...manual(now),title:'Walk the dog'})
  const g = await a.group()
  assert.deepEqual(g.events,(await b.group()).events)
  assert.equal(g.events.length,2)
  assert.equal((await stranger.sync()).groups.length,0)
  await rejects(stranger.act('add',manual(now),g),'missing')
  await rejects(stranger.act('leave',{},g),'missing')
})

test('permissions rechecked after review, including deletion of own creation and per-alarm limits', async t => {
  const {a,b,now} = await people(t)
  await b.act('add',{ ...manual(now),others:0 })
  const first = await b.group(), alarm = first.alarms[0].id
  await rejects(b.act('remove',{ alarm,scope:'series' }), 'permission')
  await rejects(b.act('edit',{ ...manual(now),alarm }), 'permission')
  await rejects(a.act('remove',{ alarm,scope:'series' }), 'permission')
  await rejects(b.act('rights',{ grants:15 }), 'permission')
  await a.act('rights',{ grants:15 })
  const stale = await b.group()
  await b.act('edit',{ ...manual(now),alarm,at:now+90*minute })
  await a.act('rights',{ grants:0 })
  await rejects(b.act('remove',{ alarm,scope:'series' },stale),'stale')
  await rejects(b.act('remove',{ alarm,scope:'series' }),'permission')
  await rejects(b.act('add',manual(now)),'permission')
  await rejects(b.act('connect',calendar(now)),'permission')
  await a.act('remove',{ alarm,scope:'series' })
  assert.deepEqual((await b.group()).events,[])
})

test('cancel one date, repeat across daylight saving changes, then cancel the series',async t => {
  const {a,b,now} = await people(t,15)
  const at = Date.parse('2027-03-13T15:40:00Z')
  await a.act('add',{ ...manual(now,127),at })
  const {events,alarms} = await b.group()
  assert.equal(events[1].at-events[0].at,23*60*minute)
  const alarm = alarms[0].id
  await b.act('remove',{ alarm,scope:'date',date:events[0].date })
  assert.equal((await a.group()).events[0].at,events[1].at)
  await a.act('remove',{alarm,scope:'series'})
  assert.deepEqual((await b.group()).events,[])
})

test('a failed response can be retried, without adding a duplicate or losing an intervening edit',async t=>{
  const {a,b,now} = await people(t)
  const g = await a.group()
  const input = { ...manual(now),op:randomUUID() }
  await a.act('add',input,g)
  await b.act('add',{ ...manual(now),title:'Another' })
  const retry = await a.act('add',input,g)
  assert.equal(retry.groups[0].alarms.length,2)
  await rejects(a.act('add',{ ...input, title:'Changed' },g),'stale')
})

test('receipt links to one revision, only its sender can report snooze or stop, old phone remains visible',async t=>{
  const {a,b,now} = await people(t)
  await a.act('add',manual(now))
  const g=await a.group(), [alarm]=g.alarms, [e]=g.events
  const receipt = {group:g.id,event:e.id,revision:e.revision,at:e.at,state:'armed'}
  await a.sync([receipt])
  await b.sync([{ ...receipt,at:e.at+1 }])
  assert.equal((await a.group()).receipts.length,1)
  await b.sync([receipt])
  assert.equal((await b.group()).receipts.length,2)
  await a.sync([{...receipt,name:'sam',state:'stopped'}])
  assert.equal((await b.group()).receipts.find(r=>r.name==='sam').state,'armed')
  await a.act('edit',{ ...manual(now),at:now+25*minute,alarm:alarm.id })
  await b.sync([receipt])
  const edited = await a.group()
  assert.ok(edited.receipts.every(r=>r.revision!==edited.events[0].revision && r.at===e.at))
})

test('a restored phone cannot undo its stop or change the next occurrence or partner',async t=>{
  const {a,b,now}=await people(t)
  await a.act('add',manual(now,127))
  const g=await a.group(), [first,next]=g.events
  const data=e=>({group:g.id,event:e.id,revision:e.revision,at:e.at,state:'armed'})
  await a.sync([{ ...data(first), state:'stopped' }])
  await b.sync([data(first)])
  for (const state of ['snoozed','armed','ringing','permission','missed']) {
    await a.sync([{...data(first),state}])
    const receipt=(await a.group()).receipts.find(r=>r.name==='alex' && r.event===first.id)
    assert.equal(receipt.state,'stopped')
  }
  const sync=await a.sync([data(next)])
  const rows=sync.groups[0].receipts
  assert.equal(rows.find(r=>r.name==='alex' && r.event===next.id).state,'armed')
  assert.equal(rows.find(r=>r.name==='sam' && r.event===first.id).state,'armed')
  await a.act('edit',{ ...manual(now,127), alarm:g.alarms[0].id, at:now+4*minute })
  const updated=(await a.group()).events[0]
  await a.sync([data(updated)])
  assert.equal((await a.group()).receipts.find(r=>r.name==='alex' && r.event===first.id).state,'stopped')
})

test('moving a session clears readiness while preserving only that person’s completed occurrences',async t=>{
  const {a,b,now}=await people(t)
  await a.act('add',manual(now,127))
  const g=await a.group(), [first,next]=g.events
  const delivery=(e,state)=>({group:g.id,event:e.id,revision:e.revision,at:e.at,state})
  await a.sync([delivery(first,'stopped'),delivery(next,'armed')])
  await b.sync([delivery(first,'armed'),delivery(next,'stopped')])
  await a.request({ action:'logout', confirm:true })
  const moved=await a.reenter()
  assert.deepEqual(moved.groups[0].receipts.filter(r=>r.name==='alex').map(r=>r.state),['stopped'])
  const replaced=await b.reenter()
  assert.equal(replaced.groups[0].receipts.length,2)
  assert.ok(replaced.groups[0].receipts.every(r=>r.state==='stopped'))
  await rejects(b.sync(),'session')
})

test('feeds carry neutral schedules only, moves replace an instance, failed reads keep it, verified removal cancels',async t=>{
  const {a,b,now} = await people(t)
  const f = calendar(now)
  await rejects(a.act('connect',{ ...f,entries:[{...f.entries[0],title:'Unshared title'}] }),'invalid')
  await a.act('connect',f)
  const g=await b.group()
  assert.equal(g.events.length,1)
  assert.equal(g.events[0].title,undefined)
  await rejects(b.act('connect',{...f,feed:randomUUID()}),'duplicate')
  const body = { action:'publish', group:g.id, feed:f.feed,rule:f.rule,
    generation:1,complete:true, entries:[{...f.entries[0],at:now+50*minute}] }
  await rejects(b.request(body),'permission')
  await rejects(a.request({...body,entries:[],complete:false}),'stale')
  await rejects(a.request({...body,entries:[...f.entries,...f.entries]}),'duplicate')
  assert.deepEqual((await b.group()).events,g.events)
  await a.request(body)
  const updated=await b.group()
  assert.equal(updated.events[0].at,now+50*minute)
  assert.equal(updated.events[0].id,g.events[0].id)
  assert.notEqual(updated.events[0].revision,g.events[0].revision)
  await rejects(a.request(body),'stale')
  await a.request({...body,generation:2,entries:[]})
  assert.deepEqual((await b.group()).events,[])
  await a.act('disconnect',{feed:f.feed})
  await rejects(a.request({...body,generation:3}),'permission')
})

test('a member can withdraw a calendar after losing connection permission',async t=>{
  const {a,b,now}=await people(t)
  const f=calendar(now)
  await b.act('connect',f)
  await a.act('rights',{grants:0})
  await rejects(b.act('changeFeed',f),'permission')
  await b.act('disconnect',{feed:f.feed})
  assert.deepEqual((await a.group()).feeds,[])
})

test('friend confirmation is separate, code limited to this due check, no codes in notices or early delivery',async t=>{
  const {a,b,stranger,now,tick}=await people(t)
  await a.act('requestCheck',{title:'Get up',at:now+minute})
  let invitation=await b.group()
  assert.equal(invitation.checks[0].state,'pending')
  assert.deepEqual(invitation.events,[])
  const check=invitation.checks[0].id
  await rejects(a.act('acceptCheck',{check}),'unavailable')
  await b.act('acceptCheck',{check})
  await rejects(b.act('sendCode',{check}),'unavailable')
  assert.equal((await b.group()).checks[0].code,undefined)
  tick(minute)
  const code=(await b.group()).checks[0].code
  assert.match(code,/^\d{6}$/)
  assert.equal((await a.group()).checks[0].code,undefined)
  await rejects(stranger.act('verifyCode',{check,code},await a.group()),'missing')
  await a.act('askCode',{check})
  await b.act('sendCode',{check})
  assert.ok((await a.sync()).notices.every(n=>n.code===undefined))
  assert.equal((await a.group()).checks[0].code,code)
  await a.act('verifyCode',{check,code})
  assert.equal((await b.group()).checks[0].state,'confirmed')
  assert.equal((await b.group()).checks[0].code,undefined)
  await rejects(a.act('verifyCode',{check,code}),'unavailable')
})

test('wrong attempts commit, safety exit is always available, backup waits two minutes',async t=>{
  const {a,b,now,tick}=await people(t)
  for(let i=0;i<2;i++){
    await a.act('requestCheck',{title:'Stretch',at:now+minute})
    await b.act('acceptCheck',{check:(await b.group()).checks.at(-1).id})
  }
  tick(minute)
  const [first,last]=(await b.group()).checks
  const check=first.id
  await a.act('finishCheck',{check:last.id,outcome:'skipped'})
  await rejects(a.act('finishCheck',{check,outcome:'backup'}),'unavailable')
  const code=first.code==='000000'?'111111':'000000'
  for(let i=0;i<5;i++)await a.act('verifyCode',{check,code})
  await rejects(a.act('verifyCode',{check,code:first.code}),'unavailable')
  tick(2*minute)
  await a.act('finishCheck',{check,outcome:'backup'})
  assert.deepEqual((await b.group()).checks.map(c=>c.state),['backup','skipped'])
})

test('decline, leave and block remove every pending schedule for the pair',async t=>{
  const {a,b,now}=await people(t,3,true)
  await b.act('decline')
  assert.equal(await a.group(),undefined)
  const invite={guest:'sam',name:'Walks',grants:3}
  await a.act('invite',invite)
  await b.act('join')
  await b.act('add',manual(now))
  await b.act('leave')
  assert.equal(await a.group(),undefined)
  await a.act('invite',invite)
  await b.act('block')
  assert.equal(await b.group(),undefined)
  await rejects(a.act('invite',invite),'no_match')
})

test('removing an account needs recent sign-in and clears both schedules',async t=>{
  const {a,b,now,tick}=await people(t)
  await a.act('add',manual(now))
  tick(day)
  await rejects(a.act('closeAccount'),'recent_login')
  assert.ok(await b.group())
})

test('pending invitations expire at seven days and revocation removes obsolete inbox entries',async t=>{
  const {a,b,tick}=await people(t,3,true)
  const pending=await b.group()
  assert.equal(pending.expires,pending.invited+7*day)
  tick(7*day)
  await rejects(b.act('join',{},pending),'missing')
  assert.equal(await b.group(),undefined)
  assert.equal((await b.sync()).notices.some(n=>n.kind==='invitation'),false)
  await a.act('invite',{guest:'sam',name:'Morning crew',grants:3})
  const next=await b.group()
  await a.act('leave')
  await rejects(b.act('join',{},next),'missing')
  assert.equal((await b.sync()).notices.some(n=>n.kind==='invitation'),false)
})

test('mute is reversible, reports block all pairs and never create a support message',async t=>{
  const {a,b}=await people(t,3,true)
  await rejects(b.act('invitations',{muted:true,confirm:false}),'confirm')
  const muted=await b.act('invitations',{muted:true})
  assert.equal(muted.muted,true)
  const invite={name:'Run',guest:'sam',grants:0}
  await rejects(a.act('invite',invite),'no_match')
  await b.act('invitations',{muted:false})
  await a.act('invite',invite)
  assert.equal((await b.sync()).groups.length,2)
  await rejects(b.act('block',{report:'send free text'}),'invalid')
  await b.act('block',{report:'abuse'})
  assert.equal((await a.sync()).groups.length,0)
  await rejects(a.act('invite',invite),'no_match')
  assert.doesNotMatch(JSON.stringify(await a.sync()),/abuse|report/)
})

test('zone information only goes to joined pairs, and changes need a fresh review',async t=>{
  const {a,b,stranger,now}=await people(t,3,true)
  const zoneA='America/Los_Angeles',zoneB='Europe/Madrid'
  await a.request({action:'sync',zone:zoneA})
  await b.request({action:'sync',zone:zoneB})
  assert.doesNotMatch(JSON.stringify(await a.sync()),/Madrid/)
  assert.doesNotMatch(JSON.stringify(await b.sync()),/Los_Angeles/)
  await b.act('join')
  const old=await a.group()
  assert.deepEqual(old.zones,{alex:zoneA,sam:zoneB})
  await rejects(b.request({action:'sync',zone:'New York near Bob'}),'time')
  await b.request({action:'sync',zone:'Asia/Tokyo'})
  await rejects(a.act('add',manual(now),old),'stale')
  assert.equal((await a.group()).zones.sam,'Asia/Tokyo')
  assert.doesNotMatch(JSON.stringify(await stranger.sync()),/Tokyo|Los_Angeles/)
})

test('confirmed membership withdrawal tolerates a changed schedule, never a different group',async t=>{
  const {a,b,now}=await people(t)
  const old=await a.group()
  await a.act('add',manual(now))
  await rejects(b.act('leave',{},old),'stale')
  await rejects(b.act('leave',{scope:'membership',confirm:false},old),'confirm')
  await b.act('leave',{scope:'membership'},old)
  assert.equal(await b.group(),undefined)
  await a.act('invite',{guest:'sam',name:old.name,grants:3})
  await b.act('join')
  await rejects(b.act('leave',{scope:'membership'},old),'missing')
  assert.ok((await a.group()).joined)
})

test('bounded activity shows actors and actions but no private inputs, approvals or code attempts',async t=>{
  const {a,b,now,tick}=await people(t)
  for(let i=0;i<18;i++)await a.act('rights',{grants:i%2})
  await a.act('add',manual(now))
  const history=(await b.group()).history
  assert.equal(history.length,12)
  assert.deepEqual(history.at(-1),{by:'alex',kind:'add',at:now})
  assert.doesNotMatch(JSON.stringify(history),/Get ready|credential|code|title/)
  tick(8*day)
  assert.equal((await b.group()).history.length,0)
  assert.equal((await b.group()).joined,true)
})

test('declining or cancelling many future checks does not retain them indefinitely',async t=>{
  const {a,b,now,tick}=await people(t)
  for(let i=0;i<3;i++){
    await a.act('requestCheck',{title:'Get moving',at:now+90*day})
    await b.act('declineCheck',{check:(await b.group()).checks.at(-1).id})
  }
  tick(8*day)
  assert.equal((await a.group()).checks.length,0)
})

test('cleanup drops expired invitations and stale pair content even with both phones offline', async t => {
  const { store:db } = await testDatabase(t)
  const service = pairs(db)
  const now = Date.UTC(2026,11,15)
  for (const who of ['alex','sam']) await db.run('INSERT INTO accounts VALUES($1,$2,$3,$4,$5,$6)',who,who,'unused',null,now,terms)
  const old = now - 8 * day
  for (const joined of [false,true]) {
    const body = { name:'Daybreak', joined, invited:old, grants:0, history:[{ at:old }], alarms:[{ days:0, at:old }],
      checks:[{ at:old }], feeds:[{ entries:[{ at:old },{ at:now+minute }] }] }
    await db.run('INSERT INTO pairs(id,owner,guest,rev,body) VALUES($1,$2,$3,$4,$5)',String(joined),'alex','sam',3,JSON.stringify(body))
  }
  await service.prune(now)
  const saved = await db.all('SELECT * FROM pairs')
  assert.equal(saved.length,1)
  const item = JSON.parse(saved[0].body)
  assert.equal(item.joined,true)
  assert.equal(saved[0].rev,3)
  assert.deepEqual([item.alarms,item.history,item.checks],[[],[],[]])
  assert.deepEqual(item.feeds[0].entries,[{at:now+minute}])
  assert.equal((await db.one("SELECT count(*) n FROM notices WHERE kind='expired'")).n,1)
})

test('cleanup processes only a bounded number of due pairs and leaves future rows alone', async t => {
  const { store } = await testDatabase(t)
  const now = Date.UTC(2026,11,15)
  const app = pairs(store)
  for (const name of ['alex','sam']) {
    await store.run('INSERT INTO accounts VALUES($1,$2,$3,$4,$5,$6)',name,name,'unused',null,now,terms)
  }
  const expired = JSON.stringify({ joined:false, invited:now-9*day })
  await store.run(`INSERT INTO pairs(id,owner,guest,rev,body)
    SELECT i::text,'alex','sam',1,$1 FROM generate_series(1,65) i`,expired)
  // A future row must never be decoded in this batch.
  await store.run(`INSERT INTO pairs(id,owner,guest,rev,body,cleanup_at)
    VALUES('future','sam','alex',1,'untouched',$1)`,now+minute)
  assert.equal(await app.prune(now),true)
  assert.equal((await store.one('SELECT COUNT(*) n FROM pairs')).n,2)
  assert.equal(await app.prune(now),false)
  assert.deepEqual(await store.all('SELECT id FROM pairs'),[{id:'future'}])
  assert.equal((await store.one("SELECT COUNT(*) n FROM notices WHERE kind='expired'")).n,65)
})
