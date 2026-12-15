import { once } from 'node:events'
import assert from 'node:assert/strict'
import { httpService } from '../server/index.mjs'

// Isolated self-check. Neither the saved database nor a Google account is used.
const server = httpService()
try {
  server.listen(0, '127.0.0.1')
  await once(server,'listening')
  const response = await fetch(`http://127.0.0.1:${server.address().port}/health`)
  assert.equal(response.status,200)
  assert.deepEqual(await response.json(),{ok:true,protocol:1,google:false})
  console.log('Local server ready. No saved data opened. Google sign-in is off.')
} finally {
  server.close()
}
