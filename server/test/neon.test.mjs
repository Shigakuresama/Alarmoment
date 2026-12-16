import { test } from 'node:test'
import assert from 'node:assert/strict'
import { makeFunction } from '../neon.mjs'
import { publicContent } from '../bundle.mjs'
import { testDatabase } from '../testing/database.mjs'
import { termsVersion } from '../auth.mjs'

const origin = 'https://alarmoment.example'
const get = (fn, path, method = 'GET') => fn.fetch(new Request(origin + path, { method }))
const support = 'support@example.invalid'

test('the public site is bilingual, contains no drafts and works without waking Postgres', async () => {
  const pages = await publicContent({ support })
  const fn = makeFunction(pages, () => { throw Error('Offline') })
  for (const prefix of ['', '/es']) {
    for (const page of ['/', '/privacy', '/terms', '/delete-account', '/sound-check']) {
      const response = await get(fn, prefix + page)
      assert.equal(response.status, 200)
      assert.match(response.headers.get('content-type'), /text\/html/)
      assert.match(response.headers.get('content-security-policy'), /frame-ancestors 'none'/)
      const html = await response.text()
      assert.ok(html.includes('mailto:' + support))
      assert.ok(html.includes(prefix ? 'lang="es"' : 'lang="en"'))
      assert.doesNotMatch(html, /Vercel|[Pp]ending contact|[Cc]ontacto público pendiente|Preview copy/)
      if (page === '/sound-check') {
        assert.match(html, /<video controls playsinline [^>]*src="\/sound-check\.mp4"/)
        assert.doesNotMatch(html, /autoplay|<script/)
        assert.match(html, /<details><summary>/)
      }
      if (page === '/privacy') {
        assert.match(html, /Neon/)
        assert.match(html, /18/)
        assert.match(html, /birth date|fecha de nacimiento/)
      }
      if (page === '/terms') assert.match(html, /18/)
    }
  }
  for (const name of ['/icon.svg', '/sunrise.png', '/style.css', '/deletion.js']) {
    const response = await get(fn, name)
    assert.equal(response.status, 200)
    assert.ok((await response.arrayBuffer()).byteLength > 100)
    assert.equal((await (await get(fn, name, 'HEAD')).text()), '')
  }
  assert.equal((await get(fn, '/health')).status, 503)
  assert.equal((await get(fn, '/privacy', 'POST')).status, 405)
  for (const path of ['/index.mjs', '/operator.mjs', '/db', '/api/v1', '/unknown']) {
    assert.equal((await get(fn, path)).status, 404)
  }
  await assert.rejects(publicContent({ support: '' }))
})

test('Neon uses the Android routes with a shared limit independent of forwarding headers', async t => {
  const { store, connect } = await testDatabase(t)
  const hosts = [store, connect()].map(db => makeFunction({}, () => ({ store: db, cost: 1024 })))
  const first = hosts[0]
  const health = await get(first, '/health')
  assert.deepEqual(await health.json(), { ok: true, protocol: 1, backups: 1, groupMax: 10, google: false, terms: termsVersion })
  const signup = { action: 'register', name: 'practice', password: 'just a synthetic test', terms: termsVersion }
  const post = (n, body, web = false) => hosts[n % 2].fetch(new Request(origin + (web ? '/api/deletion' : '/v1'), {
    method: 'POST',
    headers: { 'content-type': 'application/json', 'x-forwarded-for': '192.0.2.' + n, ...(web ? {origin} : {}) },
    body: JSON.stringify(body)
  }))
  assert.equal((await post(1, { ...signup, terms: '2026-12-15' })).status, 400)
  assert.equal((await post(2, signup)).status, 200)
  const login = { ...signup, action: 'login', password: 'different synthetic test' }
  for (let i = 3; i <= 15; i++) assert.equal((await post(i, login)).status, 401)
  assert.equal((await post(16, login)).status, 429)
  const other = { ...signup, name: 'other' }
  assert.equal((await post(17, other)).status, 200)
  const deleted = await post(18, { ...other, action: 'deleteWithPassword', confirm: true }, true)
  assert.deepEqual(await deleted.json(), { signedOut: true })
  const rows = await store.all('SELECT bucket FROM rate_limits')
  assert.ok(rows.every(r => !r.bucket.includes('practice') && !r.bucket.includes('192.0.2.')))
})

test('the offline alarm recording supports seeking and playback without accounts or a database', async () => {
  const fn = makeFunction(await publicContent({ support }), () => { throw Error('Offline') })
  const path = '/sound-check.mp4'
  const head = await get(fn, path, 'HEAD')
  assert.equal(head.headers.get('content-type'), 'video/mp4')
  assert.equal(head.headers.get('accept-ranges'), 'bytes')
  assert.equal(head.body, null)
  const all = Buffer.from(await (await get(fn, path)).arrayBuffer())
  assert.equal(Number(head.headers.get('content-length')), all.length)
  assert.equal(all.subarray(4, 8).toString(), 'ftyp')
  const partial = range => fn.fetch(new Request(origin + path, { headers: { range } }))
  const last = all.length - 1
  for (const [spec, start, end] of [['0-1', 0, 1], ['9-21', 9, 21], ['-40', last - 39, last],
    [last + '-', last, last], [last + '-' + (last + 200), last, last]]) {
    const r = await partial('bytes=' + spec)
    assert.equal(r.status, 206)
    assert.equal(r.headers.get('content-range'), 'bytes ' + start + '-' + end + '/' + all.length)
    assert.deepEqual(Buffer.from(await r.arrayBuffer()), all.subarray(start, end + 1))
  }
  assert.equal((await partial('bytes=43-22')).status, 416)
  assert.equal((await partial('bytes=' + all.length + '-')).status, 416)
  assert.equal((await partial('bytes=0-2,4-5')).status, 200)
})
