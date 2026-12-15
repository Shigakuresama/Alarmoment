import { allowedBits, future, minute, requireThat } from './clock.mjs'

const opaque = value => typeof value === 'string' && /^[a-f0-9]{64}$/.test(value)
const userMay = (pair, actor, flag) => actor === pair.owner || Boolean(pair.grants & flag)

function matches(entries, previous, now, revision) {
  requireThat(Array.isArray(entries) && entries.length <= 60, 'calendar_limit')
  const seen = new Set()
  const sorted = []
  for (const entry of entries) {
    requireThat(entry && opaque(entry.key) && Object.keys(entry).every(k => ['key', 'at'].includes(k)))
    requireThat(!seen.has(entry.key), 'duplicate')
    seen.add(entry.key)
    // A scan may finish just as an event starts. An expired instance must not be reissued.
    if (Number.isSafeInteger(entry.at) && entry.at <= now && entry.at > now - minute) continue
    const at = future(entry.at, now)
    const old = previous.find(e => e.key === entry.key)
    sorted.push({ key: entry.key, at, revision: old?.at === at ? old.revision : revision })
  }
  return sorted.sort((a, b) => a.at - b.at || a.key.localeCompare(b.key))
}

export function editFeed(pair, input, actor, now) {
  const feed = pair.feeds.find(f => f.id === input.feed)
  if (input.action === 'disconnect') {
    requireThat(feed && (actor === pair.owner || actor === feed.by), 'permission', 403)
    pair.feeds.splice(pair.feeds.indexOf(feed), 1)
    return
  }
  requireThat(userMay(pair, actor, 2), 'permission', 403)
  requireThat(opaque(input.source) && opaque(input.rule))
  const lead = allowedBits(input.lead, 63)
  requireThat([0, 5, 10, 15, 30, 60].includes(lead))
  const entries = matches(input.entries, [], now, pair.rev + 1)
  if (input.action === 'connect') {
    requireThat(typeof input.feed === 'string' && /^[a-f0-9-]{36}$/.test(input.feed))
    requireThat(!feed && !pair.feeds.some(f => f.source === input.source), 'duplicate', 409)
    requireThat(pair.feeds.length < 4, 'limit')
    pair.feeds.push({ id: input.feed, by: actor, source: input.source, rule: input.rule, lead,
      entries, checked: now, generation: 1 })
  } else {
    requireThat(feed && feed.by === actor && feed.source === input.source, 'permission', 403)
    Object.assign(feed, { rule: input.rule, lead, entries, checked: now, generation: feed.generation + 1 })
  }
}

// A successful full scan of the previously agreed rule is consent for future matching times.
// Failure, truncation, stale responses or another user's phone must never wipe a calendar.
export function publishFeed(pair, input, actor, now) {
  const feed = pair.feeds.find(f => f.id === input.feed)
  requireThat(feed && feed.by === actor && input.rule === feed.rule, 'permission', 403)
  requireThat(input.complete === true && input.generation === feed.generation, 'stale', 409)
  const entries = matches(input.entries, feed.entries, now, pair.rev + 1)
  const live = feed.entries.filter(e => e.at > now)
  const changed = JSON.stringify(entries) !== JSON.stringify(live)
  // Allow each phone to report the outcome of an alarm that has just sounded.
  feed.entries = [...entries, ...feed.entries.filter(old => old.at <= now && old.at > now - 2 * 60 * minute &&
    !entries.some(e => e.key === old.key))]
  feed.generation++
  feed.checked = now
  return changed
}
