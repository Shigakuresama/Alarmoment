import test from 'node:test'
import assert from 'node:assert/strict'
import { handler } from '../http.mjs'
import { hostedOptions } from '../host.mjs'
import { termsVersion as terms } from '../auth.mjs'
import { testDatabase } from '../testing/database.mjs'

const origin = 'https://alarmoment.example'
const headers = { 'x-vercel-forwarded-for': '192.0.2.4', 'content-type': 'application/json' }
const signup = {name:'sample',password:'this is synthetic',action:'register',terms}

function call(service, route, body, extra = {}) {
  const request = new Request(origin + '/' + route, {
    method: body === undefined ? 'GET' : 'POST', headers: { ...headers, ...extra },
    body: typeof body === 'string' ? body : JSON.stringify(body)
  })
  return service(request, route)
}

test('native API checks Postgres, bounds input, isolates origins and rate limits across instances',async t=>{
  const {store, connect} = await testDatabase(t)
  const service = handler({store, cost:1024})
  const other = handler({store: connect(), cost:1024})
  assert.deepEqual(await (await call(service, 'health')).json(),{ok:true,protocol:1,google:false,terms})
  const post = (body,extra={}) => call(service, 'v1', body, extra)
  assert.equal((await post(signup,{origin})).status,403)
  assert.equal((await post(signup,{'content-type':'text/plain'})).status,415)
  assert.equal((await post('not JSON')).status,400)
  assert.equal((await post('x'.repeat(200000))).status,413)
  const response=await post(signup)
  assert.equal(response.status,200)
  assert.equal(response.headers.get('cache-control'),'private, no-store')
  const {token}=await response.json()
  const sync={action:'sync'}
  assert.equal((await post(sync)).status,401)
  assert.equal((await call(other,'v1',sync,{authorization:'Bearer '+token})).status,200)
  for(let i=0;i<14;i++) await call(i%2 ? other : service,'v1',{action:'googleChallenge'})
  assert.equal((await post(signup)).status,429)
  const rows = await store.all('SELECT bucket FROM rate_limits')
  assert.ok(rows.every(r=>!r.bucket.includes(headers['x-vercel-forwarded-for'])))
})

test('external deletion requires an explicit choice, proof of identity and a same-site request',async t=>{
  const {store}=await testDatabase(t)
  const service=handler({store,cost:1024})
  const post=(body,site=origin)=>call(service,'deletion',body,{origin:site})
  const {token}=await (await call(service,'v1',signup)).json()
  const body={...signup,action:'deleteWithPassword',confirm:true}
  assert.equal((await post(body,'https://another.example')).status,403)
  assert.equal((await post(signup)).status,404)
  assert.equal((await post({...body,confirm:false})).status,400)
  assert.equal((await post({...body,password:'a wrong password'})).status,401)
  const sync=()=>call(service,'v1',{action:'sync'},{authorization:'Bearer '+token})
  assert.equal((await sync()).status,200)
  assert.deepEqual(await (await post(body)).json(),{signedOut:true})
  assert.equal((await sync()).status,401)
  assert.equal((await store.one('SELECT COUNT(*) n FROM accounts')).n,0)
})

test('unconfigured cloud and local databases cannot become the production service',()=>{
  assert.throws(()=>hostedOptions({}))
  assert.throws(()=>hostedOptions({DATABASE_URL:'postgres://tester:dummy@localhost/local'}))
  const {connection}=hostedOptions({DATABASE_URL:'postgres://tester:dummy@db.example.neon.tech/alarms?sslmode=disable'})
  assert.equal(connection.ssl.rejectUnauthorized,true)
  assert.equal(connection.enableChannelBinding,true)
})
