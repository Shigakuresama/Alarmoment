import assert from 'node:assert/strict'
import { generateKeyPairSync, sign, randomUUID } from 'node:crypto'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { bridge } from '../bridge.mjs'
import { day, minute } from '../clock.mjs'

const password = 'synthetic enough for testing'
const rejects = (promise, message) => assert.rejects(promise, e => e.message === message)

test('production scrypt configuration, session invalidation and persistent SQLite restart',async t=>{
  const folder=mkdtempSync(join(tmpdir(),'bridge-auth-'))
  const file=join(folder,'test.sqlite')
  let now=Date.now()
  let app=bridge({file,clock:()=>now})
  t.after(()=>{app.close();rmSync(folder,{recursive:true,force:true})})
  const registration = {action:'register',name:'Sample_A',password}
  await rejects(app.request({...registration,name:'wrong handle'}),'handle')
  await rejects(app.request({...registration,password:'short'}),'password')
  const initial=await app.request(registration)
  assert.equal(initial.name,'sample_a')
  app.close()
  const bytes=readFileSync(file)
  assert.equal(bytes.includes(password),false)
  assert.equal(bytes.includes(initial.token),false)
  app=bridge({file,clock:()=>now})
  assert.equal((await app.request({action:'sync'},initial.token)).name,initial.name)
  await rejects(app.request({...registration,action:'login',password:password+'typo'}),'login')
  await rejects(app.request({...registration,action:'login'}),'replacement')
  assert.equal((await app.request({action:'sync'},initial.token)).name,initial.name)
  const next=await app.request({...registration,action:'login',confirm:true})
  await rejects(app.request({action:'sync'},initial.token),'session')
  now+=91*day
  await rejects(app.request({action:'sync'},next.token),'session')
})

test('Google disabled without credentials, no fallback when signed token is absent',async t=>{
  const app=bridge()
  t.after(app.close)
  await rejects(app.request({action:'googleChallenge'}),'google_off')
  await rejects(app.request({action:'google',credential:'fabricated'}),'google_off')
})

test('Google ID signature, audience, issuer, expiry, account binding and single-use server nonce',async t=>{
  const {publicKey,privateKey}=generateKeyPairSync('rsa',{modulusLength:2048})
  const kid='synthetic'
  const key={...publicKey.export({format:'jwk'}),kid,alg:'RS256',use:'sig'}
  const clientId='synthetic.example.invalid'
  let now=Date.now(), fetches=0
  const app=bridge({clock:()=>now,clientId,cost:1024,getKeys:async()=>{fetches++;return {keys:[key],ttl:minute}}})
  t.after(app.close)
  const encode=part=>Buffer.from(JSON.stringify(part)).toString('base64url')
  const jwt=(nonce, fields={})=>{
    const head=encode({kid,alg:'RS256'})
    const payload=encode({sub:'123',nonce,iss:'https://accounts.google.com',
      iat:Math.floor(now/1000),exp:Math.floor(now/1000)+60,aud:clientId,...fields})
    const signature=sign('RSA-SHA256',Buffer.from(head+'.'+payload),privateKey).toString('base64url')
    return head+'.'+payload+'.'+signature
  }
  const challenge = async token=>(await app.request({action:'googleChallenge'},token)).nonce
  const login=(credential,token, name='alex')=>app.request({action:'google',credential,name,confirm:true},token)
  const n=await challenge()
  for(const fields of [{exp:1},{aud:'untrusted'},{iss:'other'},{nonce:'other'},{sub:''},{iat:9999999999999}])
    await rejects(login(jwt(n,fields)),'google_failed')
  await rejects(login(jwt(n).split('.').slice(0,2).join('.')+'.bad'),'google_failed')
  const a=await login(jwt(n))
  assert.equal(a.linked,true)
  await rejects(login(jwt(n)),'google_failed')
  assert.equal((await login(jwt(await challenge()),undefined,'wrong_name')).uid,a.uid)
  const b=await app.request({action:'register',name:'sam',password})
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
})

test('delete account removes schedules, receipts and sessions on both views',async t=>{
  const app=bridge({cost:1024})
  t.after(app.close)
  const register=name=>app.request({action:'register',name,password})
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
