import assert from 'node:assert/strict'
import { generateKeyPairSync, verify } from 'node:crypto'
import test from 'node:test'
import { minute } from '../clock.mjs'
import { pushOptions } from '../host.mjs'
import { firebase } from '../push.mjs'

const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 })
const account = { type: 'service_account', project_id: 'sample-project', private_key_id: 'first-key',
  private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }),
  client_email: 'messages@sample-project.iam.gserviceaccount.com' }
const apps = { key: 'A-fictional-public-key-for-these-tests0', apps: { 'com.example.alarm': '1:123456789012:android:abcdef0123456789' } }
const env = { FIREBASE_ACCOUNT: JSON.stringify(account), FIREBASE_APPS: JSON.stringify(apps) }
const phones = ['first-phone-00000000001', 'second-phone-0000000002']

const reply = (status, data = {}, headers = {}) => Response.json(data, { status, headers })
const refusal = (status, errorCode) => reply(status, { error: { code: status, message: 'fictional', details: [
  { '@type': 'type.googleapis.com/google.firebase.fcm.v1.FcmError', errorCode }] } })

// Answers in Google's place. Each phone gets its own list of answers, the last one for every later try.
function google(t, answers = {}, options = {}) {
  const tokens = [], messages = []
  let now = Date.UTC(2026, 11, 15, 16)
  const warned = t.mock.method(console, 'warn', () => {})
  const request = async (url, init) => {
    init.signal.throwIfAborted()
    if (url === 'https://oauth2.googleapis.com/token') {
      tokens.push(init)
      return options.token?.() ?? reply(200, { access_token: 'access-' + tokens.length, expires_in: 3599, token_type: 'Bearer' })
    }
    const { message } = JSON.parse(init.body)
    const tries = messages.push({ url, init, message }) && messages.filter(m => m.message.fid === message.fid).length
    const list = answers[message.fid] ?? [() => reply(200, { name: 'projects/sample-project/messages/1' })]
    return list[Math.min(tries, list.length) - 1](init)
  }
  const push = firebase(pushOptions(env), { request, clock: () => now, limit: options.limit ?? 6000, pause: 1 })
  const warnings = () => warned.mock.calls.map(call => call.arguments.join(' '))
  return { push, tokens, messages, warnings, tick: ms => { now += ms } }
}

test('a message says only that something changed', async t => {
  const { push, messages, warnings } = google(t)
  assert.deepEqual(await push.send(phones), [])
  assert.deepEqual(messages.map(m => m.message), phones.map(fid => ({
    fid, data: { sync: '1' }, android: { priority: 'high', ttl: '86400s', collapse_key: 'sync' } })))
  for (const { url, init } of messages) {
    assert.equal(url, 'https://fcm.googleapis.com/v1/projects/sample-project/messages:send')
    assert.equal(init.method, 'POST')
    assert.equal(init.redirect, 'error')
    assert.equal(init.headers.authorization, 'Bearer access-1')
  }
  assert.deepEqual(warnings(), [])
})

test('the key signs one short request for access, which every message shares until it is about to end', async t => {
  const { push, tokens, messages, tick } = google(t)
  await Promise.all([push.send(phones), push.send(phones)])
  assert.equal(tokens.length, 1)
  assert.equal(tokens[0].method, 'POST')
  assert.equal(tokens[0].redirect, 'error')
  const form = new URLSearchParams(tokens[0].body)
  assert.equal(form.get('grant_type'), 'urn:ietf:params:oauth:grant-type:jwt-bearer')
  const [head, claims, signature] = form.get('assertion').split('.')
  assert.ok(verify('RSA-SHA256', Buffer.from(head + '.' + claims), publicKey, Buffer.from(signature, 'base64url')))
  const read = part => JSON.parse(Buffer.from(part, 'base64url'))
  assert.deepEqual(read(head), { alg: 'RS256', typ: 'JWT', kid: 'first-key' })
  const issued = Date.UTC(2026, 11, 15, 16) / 1000
  assert.deepEqual(read(claims), { iss: account.client_email, scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: 'https://oauth2.googleapis.com/token', iat: issued, exp: issued + 3600 })
  tick(50 * minute)
  await push.send(phones)
  assert.equal(tokens.length, 1)
  tick(8 * minute)
  await push.send([phones[0]])
  assert.equal(tokens.length, 2)
  assert.equal(messages.at(-1).init.headers.authorization, 'Bearer access-2')
})

test('only an address that no longer works is reported as gone', async t => {
  const [gone, wrong] = phones, moved = 'fourth-phone-0000000004'
  // An address made for other settings never works again. A mistake in our own message says nothing about it.
  const { push, messages, warnings } = google(t, { [gone]: [() => refusal(404, 'UNREGISTERED')],
    [moved]: [() => refusal(403, 'SENDER_ID_MISMATCH')], [wrong]: [() => refusal(400, 'INVALID_ARGUMENT')] })
  assert.deepEqual(await push.send([gone, wrong, moved, 'third-phone-00000000003']), [gone, moved])
  assert.equal(messages.length, 4)
  // Enough to notice a problem, never which phone it was.
  assert.equal(warnings().length, 1)
  assert.match(warnings()[0], /400/)
  for (const address of phones) assert.ok(!warnings()[0].includes(address))
})

test('a short outage gets one more try, and a busy service none', async t => {
  const [short, busy] = phones
  const fine = () => reply(200)
  const { push, messages } = google(t, { [short]: [() => reply(503), fine], [busy]: [() => refusal(429, 'QUOTA_EXCEEDED'), fine] })
  assert.deepEqual(await push.send(phones), [])
  const tries = fid => messages.filter(m => m.message.fid === fid).length
  assert.equal(tries(short), 2)
  assert.equal(tries(busy), 1)
  const down = google(t, { [short]: [() => reply(503)] })
  assert.deepEqual(await down.push.send([short]), [])
  assert.equal(down.messages.length, 2)
  assert.match(down.warnings()[0], /503/)
})

test('access that Google no longer accepts is asked for again', async t => {
  const { push, tokens, messages } = google(t, { [phones[0]]: [() => reply(401), () => reply(200)] })
  assert.deepEqual(await push.send([phones[0]]), [])
  assert.equal(tokens.length, 2)
  assert.deepEqual(messages.map(m => m.init.headers.authorization), ['Bearer access-1', 'Bearer access-2'])
})

test('Google being slow, unreachable or refusing the key never fails the request or takes long', async t => {
  const never = init => new Promise((_, reject) => {
    init.signal.addEventListener('abort', () => reject(init.signal.reason), { once: true })
  })
  const slow = google(t, { [phones[0]]: [never] }, { limit: 50 })
  const start = performance.now()
  assert.deepEqual(await slow.push.send(phones), [])
  assert.ok(performance.now() - start < 2000)
  assert.equal(slow.messages.length, 2)
  assert.equal(slow.warnings().length, 1)
  const offline = google(t, { [phones[0]]: [() => { throw new TypeError('fetch failed') }] })
  assert.deepEqual(await offline.push.send(phones), [])
  const refused = google(t, {}, { token: () => reply(400, { error: 'invalid_grant' }) })
  assert.deepEqual(await refused.push.send(phones), [])
  assert.equal(refused.messages.length, 0)
  assert.equal(refused.warnings().length, 1)
  assert.doesNotMatch(refused.warnings()[0], /PRIVATE|messages@|phone/)
})

test('without a key there are no messages, and a wrong one never stops the service', t => {
  const warned = t.mock.method(console, 'warn', () => {})
  assert.equal(firebase(pushOptions({})), undefined)
  assert.equal(warned.mock.callCount(), 0)
  const { settings } = firebase(pushOptions(env))
  // The phone gets what it needs to register, and nothing of the key that sends.
  assert.deepEqual(settings, { project: 'sample-project', ...apps })
  const change = (name, value) => ({ ...env, [name]: typeof value === 'string' ? value : JSON.stringify(value) })
  const wrong = [
    change('FIREBASE_ACCOUNT', ''), change('FIREBASE_APPS', ''), change('FIREBASE_ACCOUNT', '{'), change('FIREBASE_APPS', 'null'),
    change('FIREBASE_ACCOUNT', { ...account, private_key: 'synthetic' }),
    change('FIREBASE_ACCOUNT', { ...account, project_id: 'sample/../other' }),
    change('FIREBASE_ACCOUNT', { ...account, project_id: undefined }),
    change('FIREBASE_ACCOUNT', { ...account, client_email: undefined }),
    // The app's library accepts only one form of key. One letter less, and phones would fail in silence.
    change('FIREBASE_APPS', { ...apps, key: apps.key.slice(0, -1) }),
    change('FIREBASE_APPS', { ...apps, key: '' }), change('FIREBASE_APPS', { key: apps.key, apps: {} }),
    change('FIREBASE_APPS', { ...apps, apps: { 'com.example.alarm': 'something else' } })
  ]
  for (const [index, setting] of wrong.entries()) {
    assert.equal(firebase(pushOptions(setting)), undefined, 'case ' + index)
    assert.equal(warned.mock.callCount(), index + 1)
    assert.doesNotMatch(warned.mock.calls[index].arguments.join(' '), /PRIVATE|synthetic|messages@/)
  }
})
