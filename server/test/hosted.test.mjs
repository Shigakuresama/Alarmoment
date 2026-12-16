import { randomUUID } from 'node:crypto'
import assert from 'node:assert/strict'
import test from 'node:test'
import { termsVersion as terms } from '../auth.mjs'
import { bridge } from '../bridge.mjs'
import { minute } from '../clock.mjs'
import { liftRestriction, listReports, reviewReport } from '../operator.mjs'
import { testDatabase } from '../testing/database.mjs'

async function setup(t) {
  const { store, connect } = await testDatabase(t)
  let now = Date.UTC(2026,11,15,16,0)
  const instance = pool => bridge({ store:pool, cost:1024, clock:()=>now })
  const first = instance(store)
  const second = instance(connect())
  const create = (app, name) => app.request({action:'register',terms,name,password:'synthetic test only'})
  const alex = await create(first,'alex')
  const sam = await create(second,'sam')
  const change = (action,rest={}) => ({action,op:randomUUID(),confirm:true,...rest})
  const invite = change('invite',{guest:'sam',name:'Studio',grants:3})
  const pending = await first.request(invite,alex.token)
  const {id:group,rev} = pending.groups[0]
  const joined = await second.request(change('join',{group,rev}),sam.token)
  const revision = joined.groups[0].rev
  const add = change('add',{group,rev:revision,at:now+5*minute,title:'Sample',zone:'UTC',days:0,others:0})
  return {now,tick:ms=>{now+=ms},first,second,third:()=>instance(connect()),alex,sam,add,group,store,change}
}

test('retry the full transaction after confirmed serialization aborts, never after an unknown outcome', async t => {
  const { store } = await testDatabase(t)
  await store.run('CREATE TABLE commits (attempt integer)')
  let attempts = 0
  await store.transaction(async tx => {
    await tx.run('INSERT INTO commits VALUES ($1)', ++attempts)
    if (attempts < 5) {
      await tx.run("DO $$ BEGIN RAISE EXCEPTION 'conflict' USING ERRCODE = '40001'; END $$")
    }
  })
  assert.deepEqual(await store.all('SELECT * FROM commits'), [{ attempt:5 }])
  const interrupted = Object.assign(new Error('connection lost'), { code:'ECONNRESET' })
  await assert.rejects(store.transaction(async () => {
    attempts++
    throw interrupted
  }), error => error === interrupted)
  assert.equal(attempts, 6)
})

test('lost response is reconciled on a second function with no duplicate schedule or notice',async t=>{
  const {first,second,alex,add,store}=await setup(t)
  const status = candidate=>second.request({action:'operationStatus',candidate},alex.token)
  assert.equal((await status(add)).applied,false)
  await first.request(add,alex.token) // Drop the response.
  const saved = await status(Object.fromEntries(Object.entries(add).reverse()))
  assert.equal(saved.applied,true)
  assert.equal(saved.groups[0].alarms.length,1)
  await assert.rejects(status({...add,title:'Different'}), /stale/)
  assert.equal((await second.request(add,alex.token)).groups[0].alarms.length,1)
  assert.equal((await store.one("SELECT count(*) n FROM notices WHERE kind='add'")).n,1)
})

test('concurrent confirmations from separate functions commit one change per reviewed revision',async t=>{
  const {first,second,alex,sam,add}=await setup(t)
  const replies = await Promise.allSettled([
    first.request(add,alex.token),
    second.request({...add,op:randomUUID(),title:'Other'},sam.token)
  ])
  assert.equal(replies.filter(r=>r.status==='fulfilled').length,1)
  assert.equal(replies.find(r=>r.status==='rejected').reason.message,'stale')
  const {groups}=await first.request({action:'sync'},alex.token)
  assert.equal(groups[0].alarms.length,1)
  assert.equal(groups[0].rev,add.rev+1)
})

test('overlapping retries of one confirmed action return the same group without reapplying',async t=>{
  const {first,second,alex,add}=await setup(t)
  const a=await Promise.all([first.request(add,alex.token),second.request(add,alex.token)])
  assert.deepEqual(a[0].groups,a[1].groups)
  assert.equal(a[1].groups[0].alarms.length,1)
})

test('a cold function gives the accepted helper the same due code and consumes it once',async t=>{
  const {first,second,third,alex,sam,group,add,now,tick,change}=await setup(t)
  const request = change('requestCheck',{group,rev:add.rev,at:now+minute,title:'Practice'})
  const offered=(await first.request(request,alex.token)).groups[0]
  const check=offered.checks[0].id
  const ok = change('acceptCheck',{group,check,rev:offered.rev})
  const accepted=(await second.request(ok,sam.token)).groups[0]
  assert.equal(accepted.checks[0].code,undefined)
  tick(minute)
  const sync=async(client,who)=>(await client.request({action:'sync'},who.token)).groups[0]
  const helper=await sync(second,sam)
  const code=helper.checks[0].code
  assert.match(code,/^\d{6}$/)
  assert.equal((await sync(third(),sam)).checks[0].code,code)
  assert.equal((await sync(first,alex)).checks[0].code,undefined)
  const sent=(await third().request(change('sendCode',{group,check,rev:helper.rev}),sam.token)).groups[0]
  assert.equal((await sync(first,alex)).checks[0].code,code)
  const verify=change('verifyCode',{group,check,rev:sent.rev,code})
  const finished=(await third().request(verify,alex.token)).groups[0]
  assert.equal(finished.checks[0].state,'confirmed')
  assert.equal((await sync(second,sam)).checks[0].code,undefined)
  await assert.rejects(first.request({...verify,op:randomUUID(),rev:finished.rev},alex.token),/unavailable/)
})

test('account creation needs the current published group terms',async t=>{
  const {store}=await testDatabase(t)
  const app=bridge({store,cost:1024})
  const create={action:'register',name:'sample',password:'test only sample'}
  await assert.rejects(app.request(create),/terms/)
  await assert.rejects(app.request({...create,terms:'other'}),/terms/)
  assert.equal((await store.one('SELECT count(*) n FROM accounts')).n,0)
})

async function reportedAccount(t) {
  const base = await setup(t)
  const {first,second,alex,sam,group,change,store,now} = base
  const pat = await first.request({action:'register',terms,name:'pat',password:'synthetic test only'})
  const invite = change('invite',{guest:'pat',name:'Lunch',grants:3})
  await first.request(invite,alex.token)
  const current = (await second.request({action:'sync'},sam.token)).groups[0]
  await second.request(change('block',{report:'spam',group,rev:current.rev}),sam.token)
  const cases = await listReports(store,now)
  assert.equal(cases.length,1)
  assert.equal(cases[0].reason,'spam')
  assert.equal(cases[0].reports,1)
  assert.equal(cases[0].memberships,1)
  assert.equal(JSON.stringify(cases).includes('alex'),false)
  return {...base,pat,id:cases[0].id,invite}
}

test('report review is private, requires a human decision and does not restrict on receipt', async t=>{
  const {store,first,alex,sam,pat,id,change,now} = await reportedAccount(t)
  await assert.rejects(first.request(change('restrict',{id}),sam.token))
  await assert.rejects(reviewReport(store,id,'other',now),/decision/)
  assert.equal((await first.request({action:'sync'},alex.token)).restricted,false)
  await reviewReport(store,id,'dismiss',now)
  await assert.rejects(reviewReport(store,id,'restrict',now),/closed/)
  assert.equal((await first.request({action:'sync'},pat.token)).groups.length,1)
  assert.deepEqual(await listReports(store,now),[])
  await assert.rejects(first.request(change('invite',{guest:'sam',name:'Again',grants:3}),alex.token),/no_match/)
})

test('a reviewed restriction ends other shares on sync, keeps personal rights and can be lifted', async t=>{
  const {store,first,second,alex,pat,id,now,change,invite} = await reportedAccount(t)
  const reviewed = await reviewReport(store,id,'restrict',now)
  assert.equal(reviewed.ended,1)
  const view = await second.request({action:'sync'},alex.token)
  assert.equal(view.restricted,true)
  assert.equal(view.groups.length,0)
  assert.equal((await first.request({action:'sync'},pat.token)).groups.length,0)
  await assert.rejects(first.request({...invite,op:randomUUID()},alex.token),/restricted/)
  await assert.rejects(second.request(change('invite',{guest:'alex',name:'Other',grants:0}),pat.token),/no_match/)
  await assert.rejects(liftRestriction(store,reviewed.account,now+1),/changed/)
  await liftRestriction(store,reviewed.account,now)
  assert.equal((await first.request({action:'sync'},alex.token)).restricted,false)
  assert.equal((await first.request({action:'sync'},pat.token)).groups.length,0)
  assert.equal((await first.request({...invite,op:randomUUID()},alex.token)).groups.length,1)
})

test('restricted accounts retain sign-out, sign-in and deletion and expired cases cannot be actioned',async t=>{
  const {store,first,alex,id,now} = await reportedAccount(t)
  await assert.rejects(reviewReport(store,id,'restrict',now+31*24*60*minute),/closed/)
  await reviewReport(store,id,'restrict',now)
  assert.equal((await first.request({action:'logout',confirm:true},alex.token)).signedOut,true)
  const login = await first.request({action:'login',name:'alex',password:'synthetic test only'})
  assert.equal(login.restricted,true)
  assert.equal((await first.request({action:'closeAccount',confirm:true},login.token)).signedOut,true)
  assert.equal((await store.one('SELECT count(*) n FROM reports')).n,0)
  assert.equal((await store.one("SELECT count(*) n FROM accounts WHERE name='alex'")).n,0)
})
