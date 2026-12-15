import { randomUUID } from 'node:crypto'
import { allowedBits, day, dates, handle, label, manualRule, minute, requireThat, timeZone } from './clock.mjs'
import { publicCheck, changeCheck } from './checks.mjs'
import { editFeed, publishFeed } from './feeds.mjs'

const can = (pair, actor, flag) => actor === pair.owner || Boolean(pair.grants & flag)
const mayChange = (pair, alarm, actor, flag) => can(pair, actor, flag) &&
  (alarm.by === actor || Boolean(alarm.others & flag))
const decode = row => ({ ...JSON.parse(row.body), id: row.id, owner: row.owner, guest: row.guest, rev: row.rev })

function occurrences(pair, now) {
  const result = []
  for (const alarm of pair.alarms) for (const date of dates(alarm, now)) {
    result.push({ ...date, title: alarm.title, alarm: alarm.id, revision: alarm.revision, lead: 0 })
  }
  for (const feed of pair.feeds) for (const e of feed.entries) {
    if (e.at < now - 120 * minute) continue
    result.push({ id: feed.id + '/' + e.key, feed: feed.id, at: e.at, lead: feed.lead, revision: e.revision })
  }
  return result.sort((a,b) => a.at - b.at)
}

function compact(pair, now) {
  pair.history = (pair.history ?? []).filter(item => item.at > now - 7 * day).slice(-12)
  pair.alarms = pair.alarms.filter(a => a.days || a.at >= now - 120 * minute)
  for (const alarm of pair.alarms) {
    const lower = Temporal.Instant.fromEpochMilliseconds(now - 2 * day).toZonedDateTimeISO(alarm.zone).toPlainDate().toString()
    alarm.skipped = alarm.skipped.filter(date => date >= lower)
  }
  pair.checks = pair.checks.filter(c => c.at > now - 7 * day && (!c.finished || c.finished > now - 7 * day))
  for (const f of pair.feeds) f.entries = f.entries.filter(e => e.at >= now - 120 * minute)
  return pair
}

export function pairs(store) {
  const memberRows = actor => store.all('SELECT * FROM pairs WHERE owner=? OR guest=? ORDER BY rowid DESC', actor, actor)
  const muted = actor => Boolean(store.one('SELECT muted FROM preferences WHERE name=?', actor)?.muted)
  const readZone = name => store.one('SELECT zone FROM preferences WHERE name=?', name)?.zone

  function expire(actor, now) {
    for (const row of memberRows(actor)) {
      const pair = decode(row)
      if (!pair.joined && pair.invited + 7 * day <= now) remove(pair, pair.owner, now, 'expired')
    }
  }

  // A departed phone may never sync again. Remove expired content even when
  // the next visitor is an unrelated account. No schedule revision changes.
  function prune(now) {
    for (const row of store.all('SELECT * FROM pairs')) {
      const pair = decode(row)
      if (!pair.joined && pair.invited + 7 * day <= now) {
        remove(pair, pair.owner, now, 'expired')
      } else {
        const before = JSON.stringify(pair)
        compact(pair, now)
        if (before !== JSON.stringify(pair)) write(pair)
      }
    }
  }

  function zone(actor, name, now) {
    // No location permission or device identifier. Only accepted partners see the time zone.
    const zone = timeZone(name, now)
    if (readZone(actor) === zone) return
    store.run(`INSERT INTO preferences(name,zone) VALUES(?,?)
      ON CONFLICT(name) DO UPDATE SET zone=excluded.zone`, actor, zone)
    for (const row of memberRows(actor)) {
      const pair = decode(row)
      if (!pair.joined) continue
      pair.rev++
      write(pair)
    }
  }

  function record(pair, by, kind, at) {
    pair.history = [...(pair.history ?? []), { by, kind, at }].slice(-12)
  }

  function get(actor, id, now) {
    requireThat(typeof id === 'string')
    const row = store.one('SELECT * FROM pairs WHERE id=? AND (owner=? OR guest=?)', id, actor, actor)
    requireThat(row, 'missing', 404)
    return compact(decode(row), now)
  }

  function write(pair) {
    const { id, owner, guest, rev, ...body } = pair
    store.run(`INSERT INTO pairs VALUES(?,?,?,?,?)
      ON CONFLICT(id) DO UPDATE SET rev=excluded.rev, body=excluded.body`,
      id, owner, guest, rev, JSON.stringify(body))
  }

  function notify(recipient, kind, gid, now) {
    store.run('INSERT INTO notices(name,kind,gid,at) VALUES(?,?,?,?)', recipient, kind, gid, now)
  }

  function remove(pair, who, now, kind = 'ended') {
    store.run('DELETE FROM pairs WHERE id=?', pair.id)
    store.run('DELETE FROM notices WHERE gid=?', pair.id)
    notify(who, kind, pair.id, now)
  }

  function invite(actor, input, now) {
    const guest = handle(input.guest)
    requireThat(actor !== guest, 'self')
    requireThat(store.one('SELECT 1 FROM accounts WHERE name=?', guest) &&
      !store.one('SELECT 1 FROM blocks WHERE (name=? AND other=?) OR (name=? AND other=?)',
        actor, guest, guest, actor), 'no_match', 404)
    requireThat(!muted(guest), 'no_match', 404)
    expire(guest, now)
    const requests = store.one('SELECT count(*) n FROM invitations WHERE name=? AND other=? AND at>?', actor, guest, now - day)
    requireThat(requests.n < 5, 'slow', 429)
    const mine = memberRows(actor)
    requireThat(mine.length < 10 && memberRows(guest).length < 10, 'limit')
    const name = label(input.name, 32)
    requireThat(!mine.some(r => r.owner === actor && r.guest === guest && decode(r).name === name), 'duplicate', 409)
    const id = randomUUID()
    write({ id, name, owner: actor, guest, rev: 1, grants: allowedBits(input.grants), joined: false,
      invited: now, alarms: [], feeds: [], checks: [] })
    store.run('INSERT INTO invitations VALUES(?,?,?,?)', id, actor, guest, now)
    notify(guest, 'invitation', id, now)
  }

  function change(actor, input, now) {
    requireThat(input.confirm === true, 'confirm')
    if (input.action === 'invitations') {
      requireThat(typeof input.muted === 'boolean')
      store.run(`INSERT INTO preferences(name,muted) VALUES(?,?)
        ON CONFLICT(name) DO UPDATE SET muted=excluded.muted`, actor, Number(input.muted))
      return
    }
    if (input.action === 'invite') return invite(actor, input, now)
    const pair = get(actor, input.group, now)
    const owner = actor === pair.owner
    const other = owner ? pair.guest : pair.owner
    // A confirmed opt-out follows the immutable pair ID through schedule changes.
    // Invitation revocation and all other actions still require the exact reviewed version.
    const withdrawing = input.action === 'leave' && input.scope === 'membership' && pair.joined
    requireThat(pair.rev === input.rev || withdrawing, 'stale', 409)
    const alarm = pair.alarms.find(a => a.id === input.alarm)
    let notice = input.action
    switch (input.action) {
      case 'join':
      case 'decline':
        requireThat(!owner && !pair.joined, 'permission', 403)
        if (input.action === 'decline') return remove(pair, other, now)
        pair.joined = true
        break
      case 'leave':
        requireThat(pair.joined || owner, 'permission', 403)
        return remove(pair, other, now)
      case 'block':
        if (input.report !== undefined) {
          requireThat(['abuse','spam','safety'].includes(input.report))
          store.run('INSERT OR REPLACE INTO reports VALUES(?,?,?,?)', actor, other, input.report, now)
        }
        store.run('INSERT OR IGNORE INTO blocks VALUES(?,?)', actor, other)
        for (const row of memberRows(actor))
          if (row.owner === other || row.guest === other) remove(row, other, now)
        return
      case 'rights':
        requireThat(owner, 'permission', 403)
        pair.grants = allowedBits(input.grants)
        break
      case 'add':
        requireThat(can(pair,actor,1) && (owner || pair.joined), 'permission', 403)
        requireThat(pair.alarms.length < 20, 'limit')
        pair.alarms.push({ id: randomUUID(), by: actor, ...manualRule(input, now),
          revision: pair.rev + 1, skipped: [] })
        break
      case 'edit':
        requireThat(alarm && mayChange(pair, alarm, actor, 4) && (owner || pair.joined), 'permission', 403)
        requireThat(actor === alarm.by || input.others === alarm.others, 'permission', 403)
        Object.assign(alarm, manualRule(input, now), { revision: pair.rev + 1 })
        break
      case 'remove':
        requireThat(alarm && mayChange(pair, alarm, actor, 8) && (owner || pair.joined), 'permission', 403)
        if (input.scope === 'date') {
          requireThat(alarm.days && dates(alarm, now).some(d => d.date === input.date && d.at > now), 'time')
          alarm.skipped.push(input.date)
        } else {
          requireThat(input.scope === 'series')
          pair.alarms.splice(pair.alarms.indexOf(alarm), 1)
        }
        break
      case 'connect':
      case 'changeFeed':
      case 'disconnect':
        requireThat(pair.joined, 'permission', 403)
        editFeed(pair, input, actor, now)
        break
      default:
        requireThat(pair.joined, 'permission', 403)
        notice = changeCheck(store.codeKey, pair, input, actor, now)
    }
    if (notice) record(pair, actor, notice, now)
    pair.rev++
    write(pair)
    if (notice) notify(other, notice, pair.id, now)
  }

  function publish(actor, input, now) {
    const pair = get(actor, input.group, now)
    requireThat(pair.joined, 'permission', 403)
    if (publishFeed(pair, input, actor, now)) {
      pair.rev++
      record(pair, actor, 'calendar', now)
      notify(actor === pair.owner ? pair.guest : pair.owner, 'calendar', pair.id, now)
    }
    write(pair)
  }

  function list(actor, now) {
    return memberRows(actor).map(row => {
      const pair = compact(decode(row), now)
      const checks = pair.checks.map(c => publicCheck(store.codeKey, c, actor, now))
      const feeds = pair.feeds.map(({ entries, ...feed }) => feed)
      const receipts = store.all('SELECT name,event,revision,at,state,seen FROM receipts WHERE gid=? AND seen>?', pair.id, now - 7 * day)
      const events = occurrences(pair, now)
      const expires = pair.joined ? null : pair.invited + 7 * day
      const zones = pair.joined ? { [pair.owner]: readZone(pair.owner), [pair.guest]: readZone(pair.guest) } : {}
      return { ...pair, feeds, checks, events, receipts, expires, zones }
    })
  }

  function acknowledge(actor, receipts, now) {
    requireThat(Array.isArray(receipts) && receipts.length <= 5000)
    const groups = new Map()
    for (const item of receipts) {
      requireThat(item && typeof item.group === 'string' && typeof item.event === 'string' &&
        Number.isSafeInteger(item.revision) && Number.isSafeInteger(item.at) &&
        ['armed','personal','unavailable','permission','queued','missed','ringing','stopped','snoozed'].includes(item.state))
      if (!groups.has(item.group)) {
        const row = store.one('SELECT * FROM pairs WHERE id=? AND (owner=? OR guest=?)', item.group, actor, actor)
        const pair = row && decode(row)
        const events = pair?.joined ? occurrences(pair,now) : []
        groups.set(item.group,new Map(events.map(e => [e.id,e])))
      }
      const event = groups.get(item.group).get(item.event)
      if (!event || event.revision !== item.revision) continue
      if (item.state === 'armed' && (item.at <= now ||
          ![event.at, event.at - event.lead * minute].includes(item.at))) continue
      // A stop belongs only to this participant and occurrence. Out-of-order replies
      // and older snapshots must not turn it back into a pending or snoozed alarm.
      store.run(`INSERT INTO receipts(name,gid,event,revision,at,state,seen)
        VALUES(?,?,?,?,?,?,?) ON CONFLICT(name,gid,event) DO UPDATE SET
        revision=excluded.revision, at=excluded.at, state=excluded.state, seen=excluded.seen
        WHERE receipts.state <> 'stopped' OR
          (excluded.state='stopped' AND excluded.revision>receipts.revision)`,
        actor, item.group, item.event, item.revision, item.at, item.state, now)
    }
  }

  function removeAccount(actor, now) {
    for (const row of memberRows(actor)) remove(row, row.owner === actor ? row.guest : row.owner, now)
    store.run('DELETE FROM accounts WHERE name=?',actor)
  }
  return { change, publish, list, acknowledge, removeAccount, expire, prune, zone, muted }
}
