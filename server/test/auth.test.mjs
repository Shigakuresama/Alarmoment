import assert from 'node:assert/strict'
import { generateKeyPairSync, sign, randomUUID } from 'node:crypto'
import { testDatabase, testService } from '../testing/database.mjs'
import { identity, termsVersion as terms } from '../auth.mjs'
import test from 'node:test'
import { bridge } from '../bridge.mjs'
import { day, minute } from '../clock.mjs'

const password = 'synthetic enough for testing'
const rejects = (promise, message) => assert.rejects(promise, e => e.message === message)

test('production scrypt, session invalidation and a fresh PostgreSQL connection',async t=>{
  const {store,connect}=await testDatabase(t)
  let now=Date.now()
  let app=bridge({store,clock:()=>now})
  const registration = {action:'register',terms,name:'Sample_A',password}
  await rejects(app.request({...registration,name:'wrong handle'}),'handle')
  await rejects(app.request({...registration,password:'short'}),'password')
  const initial=await app.request(registration)
  assert.equal(initial.name,'sample_a')
  const account = await store.one('SELECT pass FROM accounts')
  const session = await store.one('SELECT hash FROM sessions')
  assert.notEqual(account.pass, password)
  assert.notEqual(session.hash, initial.token)
  app=bridge({store:connect(),clock:()=>now})
  assert.equal((await app.request({action:'sync'},initial.token)).name,initial.name)
  await rejects(app.request({...registration,action:'login',password:password+'typo'}),'login')
  await rejects(app.request({...registration,action:'login'}),'replacement')
  assert.equal((await app.request({action:'sync'},initial.token)).name,initial.name)
  const next=await app.request({...registration,action:'login',confirm:true})
  await rejects(app.request({action:'sync'},initial.token),'session')
  now+=91*day
  await rejects(app.request({action:'sync'},next.token),'session')
})

test('a sign-in in use stays valid with at most one write a day, and ends after 90 full days without use', async t => {
  const { store } = await testDatabase(t)
  let now = Date.UTC(2026, 11, 15)
  const app = bridge({ store, cost: 1024, clock: () => now })
  const { token, expires } = await app.request({ action: 'register', terms, name: 'alex', password })
  const sync = () => app.request({ action: 'sync' }, token)
  // PostgreSQL gives a row a new version with every write, also when the values stay the same.
  const version = async () => (await store.one('SELECT xmin::text AS version FROM sessions')).version
  const first = await version()
  now += day - minute
  assert.equal((await sync()).expires, expires)
  assert.equal(await version(), first)
  now += 2 * minute
  assert.ok((await sync()).expires > expires)
  let written = await version()
  assert.notEqual(written, first)
  for (let use = 0; use < 4; use++) {
    // This visit comes too soon to be written down. It gives 90 more days all the same.
    now += day - minute
    await sync()
    assert.equal(await version(), written)
    now += 90 * day
    await sync()
    written = await version()
  }
  // Staying signed in is not the same as having just signed in.
  await rejects(app.request({ action: 'closeAccount', confirm: true }, token), 'recent_login')
  now += 91 * day
  await rejects(sync(), 'session')
})

test('two requests at the same moment write down a renewal once', async t => {
  const { store } = await testDatabase(t)
  let now = Date.UTC(2026, 11, 15)
  const app = bridge({ store, cost: 1024, clock: () => now })
  const { token } = await app.request({ action: 'register', terms, name: 'alex', password })
  const version = async () => (await store.one('SELECT xmin::text AS version FROM sessions')).version
  now += 2 * day
  // A Google sign-in is checked outside a transaction. Here another request comes between its read and its write.
  let renewed
  const late = { ...store, one: async (...query) => {
    const row = await store.one(...query)
    await app.request({ action: 'sync' }, token)
    renewed = await version()
    return row
  } }
  assert.equal((await identity(late).user(late, token, now)).name, 'alex')
  assert.equal(await version(), renewed)
})

test('backup and AI requests keep a sign-in valid as well', async t => {
  const { store } = await testDatabase(t)
  let now = Date.UTC(2026, 11, 15)
  const app = bridge({ store, cost: 1024, clock: () => now })
  const { token } = await app.request({ action: 'register', terms, name: 'alex', password })
  for (const input of [{ action: 'backupInfo' },
    { action: 'aiReport', kind: 'phrase', reason: 'other', content: 'Fictional phrase' }, { action: 'sync' }]) {
    now += 89 * day
    await app.request(input, token)
  }
})

test('Google disabled without credentials, no fallback when signed token is absent',async t=>{
  const app=await testService(t)
  await rejects(app.request({action:'googleChallenge'}),'google_off')
  await rejects(app.request({action:'google',credential:'fabricated'}),'google_off')
})

test('Google ID signature, audience, issuer, expiry, account binding and single-use server nonce',async t=>{
  const {publicKey,privateKey}=generateKeyPairSync('rsa',{modulusLength:2048})
  const kid='synthetic'
  const key={...publicKey.export({format:'jwk'}),kid,alg:'RS256',use:'sig'}
  const clientId='synthetic.example.invalid'
  let now=Date.now(), fetches=0
  const {store, connect} = await testDatabase(t)
  const second = bridge({ store:connect(), clock:()=>now, clientId })
  const app=bridge({store,clock:()=>now,clientId,cost:1024,getKeys:async()=>{fetches++;return {keys:[key],ttl:minute}}})
  const encode=part=>Buffer.from(JSON.stringify(part)).toString('base64url')
  const jwt=(nonce, fields={})=>{
    const head=encode({kid,alg:'RS256'})
    const payload=encode({sub:'123',nonce,iss:'https://accounts.google.com',
      iat:Math.floor(now/1000),exp:Math.floor(now/1000)+60,aud:clientId,...fields})
    const signature=sign('RSA-SHA256',Buffer.from(head+'.'+payload),privateKey).toString('base64url')
    return head+'.'+payload+'.'+signature
  }
  const challenge = async token=>(await second.request({action:'googleChallenge'},token)).nonce
  const login=(credential,token, name='alex')=>app.request({action:'google',terms,credential,name,confirm:true},token)
  const n=await challenge()
  for(const fields of [{exp:1},{aud:'untrusted'},{iss:'other'},{nonce:'other'},{sub:''},{iat:9999999999999}])
    await rejects(login(jwt(n,fields)),'google_failed')
  await rejects(login(jwt(n).split('.').slice(0,2).join('.')+'.bad'),'google_failed')
  const a=await login(jwt(n))
  assert.equal(a.linked,true)
  await rejects(login(jwt(n)),'google_failed')
  assert.equal((await login(jwt(await challenge()),undefined,'wrong_name')).uid,a.uid)
  const b=await app.request({action:'register',terms,name:'sam',password})
  await rejects(login(jwt(await challenge()),b.token),'google_failed')
  await rejects(login(jwt(await challenge(b.token)),b.token),'linked')
  const linked=await login(jwt(await challenge(b.token),{sub:'456'}),b.token)
  assert.equal(linked.linked,true)
  assert.equal(linked.name,'sam')
  assert.equal((await login(jwt(await challenge(),{sub:'456'}))).uid,b.uid)
  assert.equal(fetches,1)
  const stale=await challenge()
  now+=6*minute
  await rejects(login(jwt(stale)),'google_failed')
  const erase = async (name, confirm) => app.request({
    action: 'deleteWithGoogle', credential: jwt(await challenge()), name, confirm
  })
  await rejects(erase('sam',true),'login')
  await rejects(erase('alex',false),'confirm')
  assert.equal((await erase('alex',true)).signedOut,true)
  assert.deepEqual(await store.all('SELECT name FROM accounts'),[{name:'sam'}])
  // A sign-in that Android moved to a new phone goes on, but never counts as a fresh one.
  const c=await app.request({action:'register',terms,name:'robin',password})
  const {transfer}=await app.request({action:'prepareRestore'},c.token)
  const moved=await app.request({action:'restore',transfer})
  now+=2*day
  assert.equal((await app.request({action:'sync'},moved.token)).expires,moved.expires+2*day)
  await rejects(login(jwt(await challenge(moved.token),{sub:'789'}),moved.token),'recent_login')
})

test('account deletion clears its pending sign-in links and leaves other accounts alone', async t => {
  const { store } = await testDatabase(t)
  const app = bridge({ store, clientId: 'test.example.invalid', cost: 1024 })
  const register = name => app.request({ action: 'register', name, password, terms })
  const [first, second] = await Promise.all(['april', 'september'].map(register))
  for (const owner of [first, second, first]) {
    await app.request({ action: 'googleChallenge' }, owner.token)
  }
  const count = async owner =>
    (await store.all('SELECT 1 FROM challenges WHERE principal=$1', owner.uid)).length
  assert.equal(await count(first), 2)
  await app.request({ action: 'closeAccount', confirm: true }, first.token)
  assert.equal(await count(first), 0)
  assert.equal(await count(second), 1)
  await app.request({ action: 'deleteWithPassword', name: 'september', password, confirm: true })
  assert.equal(await count(second), 0)
})

test('delete account removes schedules, receipts and sessions on both views',async t=>{
  const app=await testService(t,{cost:1024})
  const register=name=>app.request({action:'register',terms,name,password})
  const [a,b]=await Promise.all(['alex','sam'].map(register))
  const invite=await app.request({action:'invite',name:'Work',guest:'sam',op:randomUUID(),grants:3,confirm:true},a.token)
  const {id:group,rev}=invite.groups[0]
  await app.request({action:'join',group,rev,op:randomUUID(),confirm:true},b.token)
  await rejects(app.request({action:'closeAccount'},a.token),'confirm')
  await app.request({action:'closeAccount',confirm:true},a.token)
  await rejects(app.request({action:'sync'},a.token),'session')
  assert.deepEqual((await app.request({action:'sync'},b.token)).groups,[])
  await app.request({action:'logout',confirm:true},b.token)
  await rejects(app.request({action:'sync'},b.token),'session')
  assert.notEqual((await register('alex')).uid,a.uid)
})
