// Neon runs Node 24. Use the same wall-clock rules there and on newer dev machines.
import { Temporal } from '@js-temporal/polyfill'

export const minute = 60_000
export const day = 1440 * minute
export const codeWindow = 30 * minute

export class Problem extends Error {
  constructor(code, status = 400) {
    super(code)
    this.status = status
  }
}

export function requireThat(condition, error = 'invalid', status) {
  if (!condition) throw new Problem(error, status)
}

export function label(value, size = 48) {
  requireThat(typeof value === 'string' && value.trim().length <= size &&
    /[\p{L}\p{N}\p{P}\p{S}]/u.test(value) && !/[\p{Cc}\p{Zl}\p{Zp}\u202a-\u202e\u2066-\u2069]/u.test(value) &&
    value.isWellFormed())
  return value.trim()
}

export function handle(value) {
  requireThat(typeof value === 'string' && /^[a-zA-Z][a-zA-Z0-9_]{2,23}$/.test(value), 'handle')
  return value.toLowerCase()
}

export function allowedBits(bits, mask = 15) {
  requireThat(Number.isInteger(bits) && bits >= 0 && bits <= mask && (bits & mask) === bits)
  return bits
}

export function future(value, now) {
  requireThat(Number.isSafeInteger(value) && value > now && value <= now + 366 * day, 'time')
  return value
}

export function timeZone(zone, at) {
  requireThat(typeof zone === 'string' && zone.length <= 80 && /^[A-Za-z][A-Za-z0-9_+/-]*$/.test(zone), 'time')
  try {
    Temporal.Instant.fromEpochMilliseconds(at).toZonedDateTimeISO(zone)
  } catch { throw new Problem('time') }
  return zone
}

export function manualRule(body, now) {
  const at = future(body.at, now)
  const zone = timeZone(body.zone, at)
  return { title: label(body.title), at, zone, days: allowedBits(body.days, 127),
    others: allowedBits(body.others, 12) }
}

// Repeat by the creator's wall clock, even after either member travels.
// Zoned arithmetic resolves skipped/repeated wall times using Temporal's compatible policy.
export function dates(alarm, now) {
  const first = Temporal.Instant.fromEpochMilliseconds(alarm.at).toZonedDateTimeISO(alarm.zone)
  const from = Temporal.Instant.fromEpochMilliseconds(Math.max(now - 2 * 60 * minute, alarm.at))
    .toZonedDateTimeISO(alarm.zone).toPlainDate()
  const entries = []
  function add(at, date) {
    if (at >= now - 2 * 60 * minute && !alarm.skipped.includes(date))
      entries.push({ id: alarm.id + '/' + date, at, date })
  }
  if (!alarm.days) add(alarm.at, 'once')
  else for (let offset = 0; offset <= 7; offset++) {
    const date = from.add({ days: offset })
    if ((alarm.days & (1 << (date.dayOfWeek - 1))) === 0) continue
    const at = date.equals(first.toPlainDate()) ? alarm.at :
      date.toPlainDateTime(first.toPlainTime()).toZonedDateTime(alarm.zone).epochMilliseconds
    if (at >= alarm.at) add(at, date.toString())
  }
  return entries
}

// Sort the response for a first sync. Keep recent past occurrences in the payload
// for reconciliation. The phone applies its own stop, snooze and receipt history.
export function firstAlert(event, now) {
  if (event.at <= now) return null
  const requested = event.at - event.lead * minute
  return requested > now ? requested : event.at
}

export const alertOrder = now => (left, right) =>
  (firstAlert(left, now) ?? Infinity) - (firstAlert(right, now) ?? Infinity) ||
  left.at - right.at || (left.id < right.id ? -1 : Number(left.id > right.id))

// The database sleeps between visits and costs the same for one phone as for all of them. So phones with nothing
// to report come in the same ten minutes: once a day when messages reach them, every three hours otherwise.
export function nextCheck(uid, now, reachable) {
  const every = reachable ? day : 180 * minute
  const first = 19 * 60 * minute + parseInt(uid.slice(0, 8), 16) % (10 * minute)
  return first + Math.ceil((now + 30 * minute - first) / every) * every
}
