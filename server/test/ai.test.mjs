import assert from 'node:assert/strict'
import test from 'node:test'
import { termsVersion as terms } from '../auth.mjs'
import { bridge } from '../bridge.mjs'
import { day } from '../clock.mjs'
import { anthropicModel } from '../model.mjs'
import { aiReports, grantPremium, revokePremium } from '../premium.mjs'
import { prune } from '../store.mjs'
import { testDatabase } from '../testing/database.mjs'

const usage = { input: 40, output: 12 }
const reply = data => ({ data, usage })

// A scripted model stands in for Claude. Each call takes the next reply.
async function setup(t, { replies = [], ...options } = {}) {
  const { store } = await testDatabase(t)
  const clock = { now: Date.UTC(2026, 11, 21, 18) }
  const calls = []
  const model = async request => {
    calls.push(request)
    const next = replies.shift() ?? reply({ phrases: ['Time for the practice'] })
    if (next instanceof Error) throw next
    return next
  }
  const service = bridge({ store, cost: 1024, clock: () => clock.now, model, ...options })
  const token = (await service.request({ action: 'register', terms, name: 'studio',
    password: 'fictional ai fixture' })).token
  const send = input => service.request(input, token)
  const premium = () => grantPremium(store, 'Studio', clock.now)
  return { store, clock, calls, replies, send, premium, service }
}

const phrases = { action: 'aiPhrases', title: 'Practice piano', lang: 'en', tone: 'gentle' }

test('AI features need a premium grant and sync says who has one', async t => {
  const { send, premium, store, calls, clock } = await setup(t)
  assert.equal('premium' in await send({ action: 'sync' }), false)
  await assert.rejects(send(phrases), { message: 'premium', status: 403 })
  assert.equal(calls.length, 0)
  await premium()
  assert.equal((await send({ action: 'sync' })).premium, true)
  assert.deepEqual(await send(phrases), { phrases: ['Time for the practice'] })
  await revokePremium(store, 'studio')
  await assert.rejects(send(phrases), /premium/)
  await grantPremium(store, 'studio', clock.now, clock.now + day)
  assert.equal((await send({ action: 'sync' })).premium, true)
  clock.now += day
  assert.equal('premium' in await send({ action: 'sync' }), false)
  await assert.rejects(grantPremium(store, 'nobody_here', clock.now), /closed/)
})

test('phrases keep only words that can be typed exactly', async t => {
  const { send, premium, calls } = await setup(t, { replies: [reply({ phrases: [
    'Take your medicine now!', 'Let’s take the pill', '¡Arriba, campeón!', 'Go', '“Water first”', 'Water first' ] })] })
  await premium()
  const result = await send({ ...phrases, title: 'Antibiotic', lang: 'es', tone: 'strict' })
  assert.deepEqual(result.phrases, ['Take your medicine now', 'Arriba campeón', 'Water first'])
  assert.match(calls[0].system, /Spanish/)
  assert.match(calls[0].system, /firm/)
  assert.match(calls[0].content, /Antibiotic/)
})

const rings = { action: 'aiRings', lang: 'en', tone: 'gentle',
  titles: [{ title: 'Antibiotic', count: 3, avoid: ['Water first'] }, { title: 'Studio review', count: 1, avoid: [] }] }

test('each title gets its own new phrases for the coming rings', async t => {
  const { send, premium, calls } = await setup(t, { replies: [reply({ sets: [
    // Answers can come back in another order.
    { index: 1, phrases: ['The studio is waiting', 'One too many'] },
    { index: 0, phrases: ['WATER first.', 'Take it with water!', 'take it with water', 'Go', 'One pill then breakfast', 'Your health comes first', 'One too many'] },
    { index: 7, phrases: ['Nobody asked for this'] }
  ] })] })
  await premium()
  assert.deepEqual(await send(rings), { rings: [
    ['Take it with water', 'One pill then breakfast', 'Your health comes first'], ['The studio is waiting']
  ] })
  assert.deepEqual(JSON.parse(calls[0].content).alarms, [
    { index: 0, title: 'Antibiotic', count: 3, avoid: ['Water first'] },
    { index: 1, title: 'Studio review', count: 1, avoid: [] }
  ])
  assert.match(calls[0].system, /avoid/)
})

test('a phrase that would fit any alarm gives way to the ones about the title', async t => {
  const { send, premium, calls } = await setup(t, { replies: [
    reply({ sets: [
      { index: 0, phrases: ['Take a slow breath and start your day', 'The ferns are waiting for water', 'One fern at a time'] },
      // None names the gym. It could be a title in another language, so they stay.
      { index: 1, phrases: ['Move now and feel great', 'Lift something heavy'] },
      { index: 2, phrases: ['Empieza el día con calma', 'Riega el helecho sediento', 'Mamá espera tu llamada'] }
    ] }),
    reply({ phrases: ['Breathe and smile', 'Rome is waiting at the gate', 'Pack for the flight'] })
  ] })
  await premium()
  assert.deepEqual(await send({ ...rings, titles: [
    { title: 'Water the ferns', count: 3, avoid: [] }, { title: 'Gym', count: 2, avoid: [] },
    { title: 'Regar los helechos, llamar a mamá', count: 3, avoid: [] } ] }), { rings: [
    ['The ferns are waiting for water', 'One fern at a time'],
    ['Move now and feel great', 'Lift something heavy'],
    ['Riega el helecho sediento', 'Mamá espera tu llamada'] ] })
  assert.deepEqual(await send({ ...phrases, title: 'Flight to Rome' }),
    { phrases: ['Rome is waiting at the gate', 'Pack for the flight'] })
  // An alarm can ring at any hour, so the model must not assume a morning.
  for (const { system } of calls) assert.match(system, /any hour/)
})

test('phrases that share no word with their title stay when it is in another language', async t => {
  const written = ['El gato espera su comida', 'Un plato lleno para el gato']
  const { send, premium } = await setup(t, { replies: [reply({ sets: [{ index: 0, phrases: written }] })] })
  await premium()
  assert.deepEqual(await send({ ...rings, lang: 'es', titles: [{ title: 'Feed the cat', count: 2, avoid: [] }] }),
    { rings: [written] })
})

test('a set asks for as many phrases as were kept back for being too general', async t => {
  const { send, premium } = await setup(t, { replies: [reply({ sets: [
    { index: 0, phrases: ['Stay calm today', 'Feed the cat now', 'The cat is hungry', 'A cat waits for no one'] } ] })] })
  await premium()
  assert.deepEqual(await send({ ...rings, titles: [{ title: 'Feed the cat', count: 2, avoid: [] }] }),
    { rings: [['Feed the cat now', 'The cat is hungry']] })
})

test('a phrase never states a time or a number that the title does not', async t => {
  const { send, premium } = await setup(t, { replies: [reply({ sets: [
    { index: 0, phrases: ['The meeting starts in five minutes', 'Meeting room 4 is ready', 'Join the meeting now'] },
    { index: 1, phrases: ['Take 2 pills with water', 'Take 3 pills now', 'La próxima en 8 horas'] },
    { index: 2, phrases: ['Es hora de la cita', 'La cita es en dos horas'] },
    // Only wrong ones: the phone keeps its own phrase.
    { index: 3, phrases: ['Bus 7 leaves in an hour'] }
  ] })] })
  await premium()
  assert.deepEqual(await send({ ...rings, titles: ['Meeting', 'Take 2 pills', 'Cita', 'Bus']
    .map(title => ({ title, count: 3, avoid: [] })) }), { rings: [
    ['Join the meeting now'], ['Take 2 pills with water'], ['Es hora de la cita'], []] })
})

test('one title without phrases does not hold back the others', async t => {
  const { send, premium } = await setup(t, { replies: [
    reply({ sets: [{ index: 1, phrases: ['The studio is waiting'] }] }), reply({ sets: [] }), reply({ sets: [
      { index: 0, phrases: ['Water first'] }] })
  ] })
  await premium()
  assert.deepEqual(await send(rings), { rings: [[], ['The studio is waiting']] })
  await assert.rejects(send(rings), /ai_unavailable/)
  await assert.rejects(send(rings), /ai_unavailable/)
})

test('a request for coming rings is bounded and counts once', async t => {
  const { send, premium, calls } = await setup(t, { aiDailyLimit: 1,
    replies: [reply({ sets: [{ index: 0, phrases: ['Take it with water'] }] })] })
  await premium()
  const [title] = rings.titles
  for (const titles of [undefined, [], Array(11).fill(title), [{ ...title, count: 0 }], [{ ...title, count: 9 }],
    [{ ...title, count: 1.5 }], [{ ...title, avoid: Array(21).fill('Water first') }], [{ ...title, avoid: 'Water' }],
    [{ ...title, title: ' ' }], [{ ...title, title: 'x'.repeat(71) }]])
    await assert.rejects(send({ ...rings, titles }), { message: 'invalid' }, JSON.stringify(titles))
  assert.equal(calls.length, 0)
  await send(rings)
  await assert.rejects(send(rings), /ai_limit/)
})

test('assistant drafts are checked before the phone sees them', async t => {
  const { send, premium, calls } = await setup(t, { replies: [reply({ note: 'Three reminders drafted', alarms: [
    { title: 'Antibiotic morning', times: ['08:00'], days: [1, 2, 3, 4, 5, 6, 7], date: '2026-12-22', task: 'MATH', phrase: 'Take the antibiotic.' },
    { title: 'Antibiotic noon', times: ['10:00'], days: [], date: '2026-12-21', task: '', phrase: 'Don’t skip' },
    { title: '  ', times: ['07:00'], days: [], date: '', task: '', phrase: '' },
    { title: 'No such time', times: ['25:00'], days: [], date: '', task: '', phrase: '' },
    { title: 'x'.repeat(90), times: ['22:00'], days: [8, 3, 3], date: '2024-01-01', task: 'DANCE', phrase: '' }
  ] })] })
  await premium()
  const result = await send({ action: 'aiAssist', text: 'Three antibiotic alarms at 8, 10 and 22',
    lang: 'en', tone: 'gentle', now: '2026-12-21T12:00',
    next: [{ title: 'Studio review', start: '2026-12-22T09:00' }] })
  assert.equal(result.note, 'Three reminders drafted')
  assert.deepEqual(result.alarms, [
    { title: 'Antibiotic morning', time: '08:00', days: [1, 2, 3, 4, 5, 6, 7], date: '', task: 'MATH', phrase: 'Take the antibiotic' },
    // Already past today, so the phone schedules the next time that comes.
    { title: 'Antibiotic noon', time: '10:00', days: [], date: '', task: '', phrase: '' },
    { title: 'x'.repeat(70), time: '22:00', days: [3], date: '', task: '', phrase: '' }
  ])
  assert.match(calls[0].system, /12:00, .*Today is Monday 2026-12-21, and the next days are Tuesday 2026-12-22, /)
  assert.match(calls[0].content, /Studio review/)
  await assert.rejects(send({ action: 'aiAssist', text: ' ', lang: 'en', tone: 'gentle', now: '2026-12-21T12:00' }))
  await assert.rejects(send({ action: 'aiAssist', text: 'wake me', lang: 'fr', tone: 'gentle', now: '2026-12-21T12:00' }))
})

test('an alarm with several times becomes one draft for each', async t => {
  const row = { title: 'Eye drops', days: [], date: '2026-12-21', task: '', phrase: 'Time for the eye drops' }
  const hours = Array.from({ length: 12 }, (_, hour) => String(hour + 8).padStart(2, '0') + ':00')
  const { send, premium } = await setup(t, { replies: [
    reply({ note: '', alarms: [{ ...row, times: ['10:00', '22:00', '22:00', 'noon'] }] }),
    reply({ note: '', alarms: [{ ...row, times: hours }, { ...row, times: ['23:00'] }] })
  ] })
  await premium()
  const ask = { action: 'aiAssist', text: 'eye drops', lang: 'en', tone: 'gentle', now: '2026-12-21T12:00' }
  // Ten in the morning has passed, so that one rings tomorrow and the other tonight.
  assert.deepEqual((await send(ask)).alarms.map(it => [it.time, it.date, it.phrase]),
    [['10:00', '', 'Time for the eye drops'], ['22:00', '2026-12-21', 'Time for the eye drops']])
  assert.deepEqual((await send(ask)).alarms.map(it => it.time), hours.slice(0, 10))
})

const question = { action: 'aiAssist', text: 'What do I have tomorrow?', lang: 'en', tone: 'gentle',
  now: '2026-12-21T12:00', version: 2 }
const nothing = { alarms: [], bubbles: [], list: '', day: '', open: '', note: '' }

test('bubble reminders are checked before the phone sees them', async t => {
  const water = { text: 'Drink water', every: 60, upTo: 0, from: '09:00', until: '18:00' }
  const { send, premium, calls } = await setup(t, { replies: [reply({ ...nothing, note: 'I used 9 to 6.', bubbles: [
    water, { ...water, text: ' Sit up\nstraight ', every: 20, upTo: 40 }, { ...water, text: 'y'.repeat(90), upTo: 30 },
    { ...water, text: '' }, { ...water, every: 0 }, { ...water, every: 1441 }, { ...water, until: '24:00' }
  ] })] })
  await premium()
  const result = await send({ ...question, text: 'every hour', bubbles: [water] })
  assert.deepEqual(result, { ...nothing, note: 'I used 9 to 6.', bubbles: [water,
    { ...water, text: 'Sit up straight', every: 20, upTo: 40 }, { ...water, text: 'y'.repeat(80) }] })
  assert.deepEqual(JSON.parse(calls[0].content).currentBubbles, [water])
  await assert.rejects(send({ ...question, bubbles: [{ ...water, every: 0 }] }))
  await assert.rejects(send({ ...question, bubbles: Array(6).fill(water) }))
  assert.equal(calls.length, 1)
})

test('an answer can show what is saved or lead to a page', async t => {
  const alarm = { title: 'Gym', times: ['07:00'], days: [1], date: '', task: '', phrase: '' }
  const { send, premium, calls } = await setup(t, { replies: [
    reply({ ...nothing, list: 'alarms', day: '2026-12-22', open: 'Alarms', note: 'These are your alarms for tomorrow.' }),
    reply({ ...nothing, list: 'bubbles', day: '2026-12-22', note: 'word '.repeat(200) }),
    reply({ ...nothing, list: 'alarms', day: '2026-12-20' }),
    reply({ ...nothing, open: 'Alarm setup', note: 'Open Alarm setup.' }),
    reply({ ...nothing, open: 'Alarm assistant', list: 'friends', note: 'Here.' }),
    // What is saved would push the draft away.
    reply({ ...nothing, alarms: [alarm], list: 'alarms', day: '2026-12-22', open: 'Alarms' }),
    reply({ ...nothing, open: 'Configurar alarmas', note: 'Abre Configurar alarmas.' })
  ] })
  await premium()
  assert.deepEqual(await send(question), { ...nothing, list: 'alarms', day: '2026-12-22',
    note: 'These are your alarms for tomorrow.' })
  const long = await send(question)
  assert.deepEqual([long.list, long.day], ['bubbles', ''])
  assert.ok(long.note.length > 500 && long.note.length <= 600 && long.note.endsWith('word'))
  assert.deepEqual(await send(question), { ...nothing, list: 'alarms' })
  assert.deepEqual(await send(question), { ...nothing, open: 'SETUP', note: 'Open Alarm setup.' })
  assert.deepEqual(await send(question), { ...nothing, note: 'Here.' })
  const drafted = await send(question)
  assert.deepEqual([drafted.alarms.length, drafted.list, drafted.day, drafted.open], [1, '', '', ''])
  assert.equal((await send({ ...question, lang: 'es' })).open, 'SETUP')
  assert.match(calls[0].system, /THE GUIDE\n## Alarms\n/)
  assert.match(calls[6].system, /THE GUIDE\n## Alarmas\n/)
  assert.ok(calls[6].schema.properties.open.enum.includes('Burbujas'))
})

test('apps from before 0.5.15 get alarms and a short note', async t => {
  const { send, premium, calls } = await setup(t, { replies: [
    reply({ ...nothing, list: 'alarms', note: 'word '.repeat(200) }), reply({ ...nothing, list: 'alarms' }) ] })
  await premium()
  const { version, ...old } = question
  const result = await send(old)
  assert.deepEqual(Object.keys(result), ['alarms', 'note'])
  assert.ok(result.note.length <= 200)
  assert.deepEqual(Object.keys(calls[0].schema.properties), ['alarms', 'note'])
  assert.doesNotMatch(calls[0].system, /GUIDE|BUBBLE/)
  assert.equal('currentBubbles' in JSON.parse(calls[0].content), false)
  await assert.rejects(send(old), /ai_unavailable/)
  await assert.rejects(send({ ...question, version: 'new' }))
})

test('a change request carries the drafts on screen', async t => {
  const { send, premium, calls } = await setup(t, { replies: [reply({ note: '', alarms: [
    { title: 'Antibiotic', times: ['07:45'], days: [], date: '', task: 'MATH', phrase: 'Take it early' }
  ] })] })
  await premium()
  const draft = { title: 'Antibiotic', time: '08:00', days: [1, 2], date: '', task: 'MATH', phrase: 'Take it now' }
  const request = { action: 'aiAssist', text: '15 minutes earlier', lang: 'en', tone: 'gentle',
    now: '2026-12-21T12:00', current: [draft] }
  assert.equal((await send(request)).alarms[0].time, '07:45')
  assert.deepEqual(JSON.parse(calls[0].content).currentDrafts, [draft])
  assert.match(calls[0].system, /currentDrafts/)
  await assert.rejects(send({ ...request, current: Array(11).fill(draft) }))
  await assert.rejects(send({ ...request, current: [{ ...draft, time: 'noon' }] }))
  assert.equal(calls.length, 1)
})

test('the wake-up suggestion stays before the first event', async t => {
  const events = [{ title: 'Studio review', time: '09:00' }, { title: 'Lunch', time: '12:30' }]
  const request = { action: 'aiDay', lang: 'en', tone: 'funny', date: '2026-12-22', events }
  const { send, premium } = await setup(t, { replies: [
    reply({ wake: '07:30', line: 'Studio review at 9, coffee first' }),
    reply({ wake: '11:00', line: 'word '.repeat(30) })
  ] })
  await premium()
  assert.deepEqual(await send(request), { wake: '07:30', line: 'Studio review at 9, coffee first' })
  const late = await send(request)
  assert.equal(late.wake, '08:00')
  assert.ok(late.line.length <= 70 && late.line.endsWith('word'))
  await assert.rejects(send({ ...request, events: [] }))
})

test('a draft dated more than a year ahead is dropped, not rung next', async t => {
  const { send, premium } = await setup(t, { replies: [reply({ note: 'Drafted', alarms: [
    { title: 'Far off', times: ['08:00'], days: [], date: '2028-06-01', task: '', phrase: '' },
    { title: 'Soon', times: ['08:00'], days: [], date: '2026-12-23', task: '', phrase: '' }
  ] })] })
  await premium()
  const result = await send({ action: 'aiAssist', text: 'two alarms', lang: 'en', tone: 'gentle', now: '2026-12-21T12:00' })
  assert.deepEqual(result.alarms.map(it => it.title), ['Soon'])
})

test('a first event at midnight has no earlier wake-up to suggest', async t => {
  const { send, premium } = await setup(t, { replies: [reply({ wake: '00:00', line: 'Red-eye day' })] })
  await premium()
  await assert.rejects(send({ action: 'aiDay', lang: 'en', tone: 'gentle', date: '2026-12-22',
    events: [{ title: 'Red-eye flight', time: '00:00' }] }), /ai_unavailable/)
})

test('a same-day wake-up request tells the model the current time', async t => {
  const events = [{ title: 'Studio review', time: '09:00' }]
  const day = { action: 'aiDay', lang: 'en', tone: 'gentle', date: '2026-12-22', events }
  const answer = reply({ wake: '07:30', line: 'Studio review at 9' })
  const { send, premium, calls } = await setup(t, { replies: [answer, answer] })
  await premium()
  await send({ ...day, now: '2026-12-22T02:05' })
  assert.equal(JSON.parse(calls[0].content).currentTime, '02:05')
  assert.match(calls[0].system, /later than currentTime/)
  // The evening before, every time of that day is still ahead.
  await send({ ...day, now: '2026-12-21T22:00' })
  assert.equal('currentTime' in JSON.parse(calls[1].content), false)
})

test('request counts are kept for 31 days and no longer', async t => {
  const { store, clock, send, premium } = await setup(t)
  await premium()
  const today = Math.floor(clock.now / day)
  for (const ago of [31, 30])
    await store.run('INSERT INTO ai_usage(name, day, requests) VALUES($1,$2,1)', 'studio', today - ago)
  // Cleanup runs at most every 15 minutes.
  assert.equal(await store.transaction(tx => prune(tx, clock.now + 16 * 60_000)), true)
  assert.deepEqual((await store.all('SELECT day FROM ai_usage ORDER BY day')).map(it => Number(it.day)),
    [today - 30])
})

test('a daily limit counts answers, not service failures', async t => {
  const failure = Object.assign(new Error('overloaded'), { status: 529 })
  const { send, premium, clock, replies } = await setup(t, { aiDailyLimit: 3 })
  await premium()
  replies.push(failure, { refused: true, usage }, reply({ phrases: ['!!'] }))
  await assert.rejects(send(phrases), { message: 'ai_unavailable', status: 503 })
  await assert.rejects(send(phrases), { message: 'ai_declined', status: 422 })
  await assert.rejects(send(phrases), /ai_unavailable/)
  await send(phrases)
  await send(phrases)
  await assert.rejects(send(phrases), { message: 'ai_limit', status: 429 })
  clock.now += day
  await send(phrases)
})

test('only one of two calls can take the last request of the day', async t => {
  const { send, premium } = await setup(t, { aiDailyLimit: 1 })
  await premium()
  const results = await Promise.allSettled([send(phrases), send(phrases)])
  assert.deepEqual(results.map(it => it.status).sort(), ['fulfilled', 'rejected'])
})

test('reports carry no names, expire and leave with the account', async t => {
  const { send, premium, store, clock } = await setup(t)
  await premium()
  await send(phrases)
  const report = { action: 'aiReport', kind: 'phrase', reason: 'offensive', content: 'Time for the practice' }
  assert.deepEqual(await send(report), { reported: true })
  await assert.rejects(send({ ...report, kind: 'other-thing' }))
  const [queued] = await aiReports(store, clock.now)
  assert.deepEqual(Object.keys(queued).sort(), ['at', 'content', 'id', 'kind', 'reason'])
  assert.equal((await aiReports(store, clock.now + 31 * day)).length, 0)
  await send({ action: 'closeAccount', confirm: true })
  for (const table of ['premium', 'ai_usage', 'ai_reports'])
    assert.equal((await store.one(`SELECT count(*) AS n FROM ${table}`)).n, 0, table)
})

test('without a configured model the AI answers that it is off', async t => {
  const { send, premium } = await setup(t, { model: undefined })
  await premium()
  await assert.rejects(send(phrases), { message: 'ai_off', status: 503 })
})

test('the model call uses the current small model and reads the answer after thinking', async () => {
  const sent = []
  let stop = 'end_turn'
  const fetch = async (url, options) => {
    sent.push(JSON.parse(options.body))
    return new Response(JSON.stringify({ id: 'msg_test', type: 'message', role: 'assistant',
      model: 'claude-haiku-5-5', stop_reason: stop, stop_sequence: null,
      usage: { input_tokens: 5, output_tokens: 7 },
      content: [{ type: 'thinking', thinking: '', signature: 'x' }, { type: 'text', text: '{"ok":true}' }] }),
    { status: 200, headers: { 'content-type': 'application/json' } })
  }
  const ask = anthropicModel('not-a-real-key', { fetch })
  const schema = { type: 'object', properties: { ok: { type: 'boolean' } }, required: ['ok'], additionalProperties: false }
  assert.deepEqual(await ask({ system: 'rules', content: 'data', schema }),
    { data: { ok: true }, usage: { input: 5, output: 7 } })
  assert.equal(sent[0].model, 'claude-haiku-5-5')
  assert.deepEqual(sent[0].output_config, { effort: 'low', format: { type: 'json_schema', schema } })
  assert.equal(sent[0].temperature, undefined)
  stop = 'refusal'
  assert.equal((await ask({ system: 'rules', content: 'data', schema })).refused, true)
  stop = 'max_tokens'
  await assert.rejects(ask({ system: 'rules', content: 'data', schema }))
})
