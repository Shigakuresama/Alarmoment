import test from 'node:test'
import assert from 'node:assert/strict'
import { httpService } from '../index.mjs'

test('loopback HTTP client, private responses, bounded input and origin isolation',async t=>{
  const server=httpService({cost:1024})
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
  t.after(()=>new Promise(resolve=>server.close(resolve)))
  const url='http://127.0.0.1:'+server.address().port
  const health=await fetch(url+'/health')
  assert.deepEqual(await health.json(),{ok:true,protocol:1,google:false})
  const post=(body,extra={})=>fetch(url+'/v1',{method:'POST',headers:{'content-type':'application/json',...extra},body})
  const signup=JSON.stringify({name:'sample',password:'this is synthetic',action:'register'})
  assert.equal((await post(signup,{origin:'https://example.invalid'})).status,403)
  assert.equal((await post(signup,{'content-type':'text/plain'})).status,415)
  assert.equal((await post('not JSON')).status,400)
  assert.equal((await post('x'.repeat(200000))).status,413)
  const response=await post(signup)
  assert.equal(response.status,200)
  assert.equal(response.headers.get('cache-control'),'no-store')
  const {token}=await response.json()
  const sync=JSON.stringify({action:'sync'})
  assert.equal((await post(sync)).status,401)
  assert.equal((await post(sync,{authorization:'Bearer '+token})).status,200)
  for(let i=0;i<14;i++)await post('{"action":"googleChallenge"}')
  assert.equal((await post(signup)).status,429)
})
