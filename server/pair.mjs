import { randomUUID } from 'node:crypto'
import { Temporal } from '@js-temporal/polyfill'
import { alertOrder, allowedBits, day, dates, handle, label, manualRule, minute, requireThat, timeZone } from './clock.mjs'
import { publicCheck, changeCheck } from './checks.mjs'
import { teamActions, visibleGroups } from './teams.mjs'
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
  return result.sort(alertOrder(now))
}

// Keep a report visible for the seven days following the report, even for a multi-day check.
function checkExpiry(item) {
  const start = item.state === 'cheated' ? item.finished : Math.min(item.at, item.finished ?? Infinity)
  return start + 7 * day
}

function compact(pair, now) {
  pair.history = (pair.history ?? []).filter(item => item.at > now - 7 * day).slice(-12)
  pair.alarms = pair.alarms.filter(a => a.days || a.at >= now - 120 * minute)
  for (const alarm of pair.alarms) {
    const lower = Temporal.Instant.fromEpochMilliseconds(now - 2 * day).toZonedDateTimeISO(alarm.zone).toPlainDate().toString()
    alarm.skipped = alarm.skipped.filter(date => date >= lower)
  }
  pair.checks = pair.checks.filter(c => checkExpiry(c) > now)
  for (const f of pair.feeds) f.entries = f.entries.filter(e => e.at >= now - 120 * minute)
  return pair
}

// A serverless request must not load every group's schedule. Index the next time a
// stored record can expire. A recurring alarm with no old data needs no housekeeping.
function nextCleanup(pair) {
  let due = pair.joined ? Infinity : pair.invited + 7 * day
  for (const entry of pair.history ?? []) due = Math.min(due, entry.at + 7 * day)
  for (const item of pair.checks) due = Math.min(due, checkExpiry(item))
  for (const alarm of pair.alarms) {
    if (!alarm.days) due = Math.min(due, alarm.at + 120 * minute + 1)
    for (const skipped of alarm.skipped ?? []) {
      const expires = Temporal.PlainDate.from(skipped).add({ days: 3 })
      due = Math.min(due, expires.toZonedDateTime(alarm.zone).epochMilliseconds)
    }
  }
  for (const feed of pair.feeds) for (const entry of feed.entries) {
    due = Math.min(due, entry.at + 120 * minute + 1)
  }
  return Number.isFinite(due) ? due : null
}

const cleanupBatch = 64

// What a phone reported counts until it misses its next look for changes, with time for a slow connection.
// Phones that ask for that time get it. Versions up to 0.5.15 count a report for 30 minutes and ask every 15.
const grace = 120 * minute
function standing(report, due, follows, now) {
  if (due == null) return report
  const until = due + grace
  if (follows) return { ...report, until }
  const lately = Math.floor(now / (10 * minute)) * 10 * minute - 5 * minute
  return now <= until && report.seen < lately ? { ...report, seen: lately } : report
}

// `news` collects who has something new to look at.
export function pairs(store, news = new Set()) {
  const memberRows = actor => store.all('SELECT * FROM pairs WHERE owner=$1 OR guest=$2 ORDER BY position_id DESC', actor, actor)
  const muted = async actor => Boolean((await store.one('SELECT muted FROM preferences WHERE name=$1', actor))?.muted)
  const readZone = async name => (await store.one('SELECT zone FROM preferences WHERE name=$1', name))?.zone

  async function expire(actor, now) {
    for (const row of await memberRows(actor)) {
      const pair = decode(row)
      if (!pair.joined && pair.invited + 7 * day <= now) await remove(pair, pair.owner, now, 'expired')
    }
  }

  // A departed phone may never sync again. Remove expired content even when
  // the next visitor is an unrelated account. No schedule revision changes.
  async function prune(now) {
    const rows = await store.all(`SELECT * FROM pairs WHERE cleanup_at <= $1
      ORDER BY cleanup_at,position_id LIMIT $2 FOR UPDATE SKIP LOCKED`, now, cleanupBatch)
    const expired = []
    const changes = []
    for (const row of rows) {
      const pair = decode(row)
      if (!pair.joined && pair.invited + 7 * day <= now) {
        expired.push(pair.id)
        news.add(pair.owner)
      } else {
        compact(pair, now)
        const { id, owner, guest, rev, ...body } = pair
        changes.push({ id, body: JSON.stringify(body), due: nextCleanup(pair) })
      }
    }
    if (expired.length) {
      await store.run('DELETE FROM notices WHERE gid = ANY($1::text[])', expired)
      await store.run(`WITH removed AS (DELETE FROM pairs WHERE id = ANY($1::text[]) RETURNING id,owner)
        INSERT INTO notices(name,kind,gid,at) SELECT owner,'expired',id,$2 FROM removed`, expired, now)
    }
    if (changes.length) {
      await store.run(`UPDATE pairs AS p SET body=c.body, cleanup_at=c.due
        FROM jsonb_to_recordset($1::jsonb) AS c(id text, body text, due bigint) WHERE p.id=c.id`,
        JSON.stringify(changes))
    }
    return rows.length === cleanupBatch
  }

  async function zone(actor, name, now) {
    // No location permission or device identifier. Only accepted partners see the time zone.
    const zone = timeZone(name, now)
    if ((await readZone(actor)) === zone) return
    await store.run(`INSERT INTO preferences(name,zone) VALUES($1,$2)
      ON CONFLICT(name) DO UPDATE SET zone=excluded.zone`, actor, zone)
    for (const row of await memberRows(actor)) {
      const pair = decode(row)
      if (!pair.joined) continue
      pair.rev++
      await write(pair)
    }
  }

  function record(pair, by, kind, at) {
    const history = [...(pair.history ?? [])]
    const last = history.at(-1)
    // Repeated partner confirmations update the latest entry rather than evicting older events.
    if (kind === 'partner_confirmed' && last?.by === by && last.kind === kind) {
      history[history.length - 1] = { by, kind, at }
      pair.history = history
      return
    }
    pair.history = [...history, { by, kind, at }].slice(-12)
  }

  function lockedStrictChecks(pair, actor, now) {
    return (pair.checks ?? []).filter(c => {
      if (c.by !== actor || !c.strict || c.state !== 'accepted') return false
      if (now < c.at - (c.lockEditsBeforeMs || 0)) return false
      return publicCheck(store.codeKey, c, actor, now).state === 'accepted'
    })
  }

  async function get(actor, id, now) {
    requireThat(typeof id === 'string')
    const row = await store.one('SELECT * FROM pairs WHERE id=$1 AND (owner=$2 OR guest=$3)', id, actor, actor)
    requireThat(row, 'missing', 404)
    return compact(decode(row), now)
  }

  async function write(pair) {
    const { id, owner, guest, rev, ...body } = pair
    await store.run(`INSERT INTO pairs(id,owner,guest,rev,body,cleanup_at) VALUES($1,$2,$3,$4,$5,$6)
      ON CONFLICT(id) DO UPDATE SET rev=excluded.rev, body=excluded.body, cleanup_at=excluded.cleanup_at`,
      id, owner, guest, rev, JSON.stringify(body), nextCleanup(pair))
  }

  async function notify(recipient, kind, gid, now) {
    await store.run('INSERT INTO notices(name,kind,gid,at) VALUES($1,$2,$3,$4)', recipient, kind, gid, now)
    news.add(recipient)
  }

  async function remove(pair, who, now, kind = 'ended') {
    await store.run('DELETE FROM pairs WHERE id=$1', pair.id)
    await store.run('DELETE FROM notices WHERE gid=$1', pair.id)
    await notify(who, kind, pair.id, now)
  }

  async function invite(actor, input, now, schedule = {}) {
    const guest = handle(input.guest)
    requireThat(actor !== guest, 'self')
    requireThat(await store.one('SELECT 1 FROM accounts WHERE name=$1 AND restricted_since IS NULL', guest) &&
      !await store.one('SELECT 1 FROM blocks WHERE (name=$1 AND other=$2) OR (name=$3 AND other=$4)',
        actor, guest, guest, actor), 'no_match', 404)
    requireThat(!(await muted(guest)), 'no_match', 404)
    await expire(guest, now)
    const requests = await store.one('SELECT count(*) n FROM invitations WHERE name=$1 AND other=$2 AND at>$3', actor, guest, now - day)
    requireThat(requests.n < 5, 'slow', 429)
    const mine = await memberRows(actor)
    requireThat(mine.length < 10 && (await memberRows(guest)).length < 10, 'limit')
    const name = label(input.name, 32)
    requireThat(!mine.some(r => r.owner === actor && r.guest === guest && decode(r).name === name), 'duplicate', 409)
    const id = randomUUID()
    await write({ id, name, owner: actor, guest, rev: 1, grants: allowedBits(input.grants), joined: false,
      invited: now, alarms: [], feeds: [], checks: [], ...schedule })
    await store.run('INSERT INTO invitations VALUES($1,$2,$3,$4)', id, actor, guest, now)
    await notify(guest, 'invitation', id, now)
  }

  function editAlarm(pair, actor, input, now) {
    const owner = actor === pair.owner
    const alarm = pair.alarms.find(a => a.id === input.alarm)
    switch (input.action) {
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
    }
  }

  async function block(actor, other, input, now) {
    if (input.report !== undefined) {
      requireThat(['abuse','spam','safety'].includes(input.report))
      await store.run(`INSERT INTO reports(name,other,reason,at) VALUES($1,$2,$3,$4)
        ON CONFLICT(name,other) DO UPDATE SET reason=excluded.reason, at=excluded.at,
          case_id=excluded.case_id, decision=NULL, reviewed=NULL`, actor, other, input.report, now)
    }
    await store.run('INSERT INTO blocks VALUES($1,$2) ON CONFLICT DO NOTHING', actor, other)
    let cheated = false
    for (const row of await memberRows(actor)) {
      if (row.owner === other || row.guest === other) {
        const pair = decode(row)
        if (lockedStrictChecks(pair, actor, now).length > 0) cheated = true
        await remove(row, other, now)
      }
    }
    if (cheated) {
      await store.run('UPDATE accounts SET cheated_until=GREATEST(cheated_until,$1) WHERE name=$2',
        now + 7 * day, actor)
    }
    return cheated
  }

  const teams = teamActions({ invite, write, remove, notify, record, editAlarm, block })

  async function change(actor, input, now) {
    requireThat(input.confirm === true, 'confirm')
    if (input.action === 'invitations') {
      requireThat(typeof input.muted === 'boolean')
      await store.run(`INSERT INTO preferences(name,muted) VALUES($1,$2)
        ON CONFLICT(name) DO UPDATE SET muted=excluded.muted`, actor, Number(input.muted))
      return
    }
    if (input.action === 'invite') return invite(actor, input, now)
    if (input.action === 'inviteMany') return teams.create(actor, input, now)
    if (input.team !== undefined || input.action === 'addMembers') {
      requireThat(typeof input.group === 'string')
      const owned = (await memberRows(actor)).filter(row => row.owner === actor).map(decode)
      const members = owned.filter(m => (m.teamId ?? m.id) === input.group)
      if (members.length) {
        return teams.change(actor, input, members.map(m => compact(m, now)), now)
      }
    }
    const pair = await get(actor, input.group, now)
    const owner = actor === pair.owner
    const other = owner ? pair.guest : pair.owner
    if (pair.teamId) {
      requireThat(!owner, 'stale', 409)
      requireThat(['join','decline','leave','block'].includes(input.action), 'permission', 403)
    }
    // A confirmed opt-out follows the immutable pair ID through schedule changes.
    // Cheat reports are idempotent by op/check ID and must not fail after a partner confirm bump.
    const withdrawing = input.action === 'leave' && input.scope === 'membership' && pair.joined
    const reportingCheat = input.action === 'reportCheat'
    requireThat(pair.rev === input.rev || withdrawing || reportingCheat, 'stale', 409)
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
        requireThat(lockedStrictChecks(pair, actor, now).length === 0, 'locked', 409)
        return remove(pair, other, now)
      case 'block':
        return block(actor, other, input, now)
      case 'rights':
        requireThat(owner, 'permission', 403)
        pair.grants = allowedBits(input.grants)
        break
      case 'add':
      case 'edit':
      case 'remove':
        editAlarm(pair, actor, input, now)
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
    await write(pair)
    if (notice) await notify(other, notice, pair.id, now)
  }

  async function publish(actor, input, now) {
    const pair = await get(actor, input.group, now)
    requireThat(pair.joined && !pair.teamId, 'permission', 403)
    if (publishFeed(pair, input, actor, now)) {
      pair.rev++
      record(pair, actor, 'calendar', now)
      await notify(actor === pair.owner ? pair.guest : pair.owner, 'calendar', pair.id, now)
    }
    await write(pair)
  }

  async function list(actor, now, follows = false) {
    const rows = await memberRows(actor)
    if (!rows.length) return []
    const people = await store.all(`SELECT a.name, p.zone, s.due FROM accounts a
      LEFT JOIN preferences p ON p.name=a.name LEFT JOIN sessions s ON s.name=a.name WHERE a.name = ANY($1::text[])`,
      [...new Set(rows.flatMap(r => [r.owner,r.guest]))])
    const zones = new Map(people.map(row => [row.name, row.zone ?? undefined]))
    const due = new Map(people.map(row => [row.name, row.due]))
    const reports = await store.all(
      'SELECT gid,name,event,revision,at,state,seen FROM receipts WHERE gid = ANY($1::text[]) AND seen>$2 ORDER BY gid,name,event',
      rows.map(r => r.id), now - 7 * day)
    return visibleGroups(actor, rows.map(row => {
      const pair = compact(decode(row), now)
      const checks = pair.checks.map(c => publicCheck(store.codeKey, c, actor, now))
      const feeds = pair.feeds.map(({ entries, ...feed }) => feed)
      const receipts = reports.filter(r => r.gid === pair.id)
        .map(({ gid, ...r }) => standing(r, due.get(r.name), follows, now))
      const events = occurrences(pair, now)
      const expires = pair.joined ? null : pair.invited + 7 * day
      const memberZones = pair.joined ? { [pair.owner]: zones.get(pair.owner), [pair.guest]: zones.get(pair.guest) } : {}
      return { ...pair, feeds, checks, events, receipts, expires, zones: memberZones }
    }))
  }

  // Batch the phone's schedule into one SQL write. Validate each row against membership and
  // the current occurrence. A previous stop cannot be overwritten by an older snapshot.
  async function acknowledge(actor, receipts, now) {
    requireThat(Array.isArray(receipts) && receipts.length <= 5000)
    if (!receipts.length) return
    const groups = new Map()
    for (const row of await memberRows(actor)) {
      const pair = decode(row)
      if (!pair.joined) continue
      const group = pair.teamId && pair.owner === actor ? pair.teamId : pair.id
      if (!groups.has(group)) groups.set(group, {
        links:[], events:new Map(occurrences(pair, now).map(e => [e.id, e]))
      })
      groups.get(group).links.push(pair.id)
    }
    const accepted = new Map()
    for (const item of receipts) {
      requireThat(item && typeof item.group === 'string' && typeof item.event === 'string' &&
        Number.isSafeInteger(item.revision) && Number.isSafeInteger(item.at) &&
        ['armed','personal','unavailable','permission','queued','missed','ringing','stopped','snoozed'].includes(item.state))
      const group = groups.get(item.group)
      const event = group?.events.get(item.event)
      if (!event || event.revision !== item.revision) continue
      if (item.state === 'armed' && (item.at <= now ||
          ![event.at, event.at - event.lead * minute].includes(item.at))) continue
      for (const gid of group.links) {
        const key = gid + '/' + item.event
        if (accepted.get(key)?.state !== 'stopped') {
          accepted.set(key, { gid, event: item.event, revision: item.revision, at: item.at, state: item.state })
        }
      }
    }
    if (!accepted.size) return
    await store.run(`INSERT INTO receipts(name,gid,event,revision,at,state,seen)
      SELECT $1,gid,event,revision,at,state,$2 FROM jsonb_to_recordset($3::jsonb)
        AS r(gid text,event text,revision bigint,at bigint,state text)
      ON CONFLICT(name,gid,event) DO UPDATE SET
        revision=excluded.revision, at=excluded.at, state=excluded.state, seen=excluded.seen
        WHERE receipts.state <> 'stopped' OR
          (excluded.state='stopped' AND excluded.revision>receipts.revision)`,
      actor, now, JSON.stringify([...accepted.values()]))
  }

  async function endMemberships(actor, now) {
    const rows = await memberRows(actor)
    for (const row of rows) await remove(row, row.owner === actor ? row.guest : row.owner, now)
    return rows.length
  }

  async function removeAccount(actor, now) {
    await endMemberships(actor, now)
    // Anonymous sign-ins have no account reference. Pending links belong only to this uid.
    await store.run('DELETE FROM challenges WHERE principal=(SELECT uid FROM accounts WHERE name=$1)', actor)
    await store.run('DELETE FROM accounts WHERE name=$1',actor)
  }
  return { change, publish, list, acknowledge, endMemberships, removeAccount, expire, prune, zone, muted }
}
