import { createHmac, randomUUID, timingSafeEqual } from 'node:crypto'
import { codeWindow, day, future, label, minute, requireThat } from './clock.mjs'

const cheatReasons = ['reboot', 'force_stop', 'clock_tamper', 'permission_revoked', 'emergency_exit', 'uninstall_reinstall']

function checkOptions({ strict = false, checkinIntervalMs, responseWindowMs, lockEditsBeforeMs = 0 }) {
  requireThat(typeof strict === 'boolean')
  if (!strict) return {}
  requireThat(Number.isInteger(checkinIntervalMs) && checkinIntervalMs >= minute && checkinIntervalMs <= day)
  requireThat(Number.isInteger(responseWindowMs) && responseWindowMs >= minute &&
    responseWindowMs <= 60 * minute && responseWindowMs < checkinIntervalMs)
  requireThat(Number.isInteger(lockEditsBeforeMs) && lockEditsBeforeMs >= 0 && lockEditsBeforeMs <= 7 * day)
  return { strict, checkinIntervalMs, responseWindowMs, lockEditsBeforeMs, lastPartnerConfirmAt: null, cheatReason: '' }
}

function pin(secret, id) {
  const bytes = createHmac('sha256', secret).update('bridge/check/' + id).digest()
  return String(bytes.readUIntBE(0, 6) % 1_000_000).padStart(6, '0')
}

export function publicCheck(secret, item, actor, now) {
  const { attempts, ...copy } = item
  if (item.state === 'pending' && now >= item.at) copy.state = 'expired'
  if (item.state === 'accepted' && now >= item.at) {
    if (item.strict) {
      copy.nextCheckinAt = (item.lastPartnerConfirmAt ?? item.at) + item.checkinIntervalMs
      // One fair unlock boundary: the partner deadline or the 72-hour cap, whichever comes first.
      copy.checkinDeadlineAt = Math.min(copy.nextCheckinAt + item.responseWindowMs, item.at + 3 * day)
      if (now >= copy.checkinDeadlineAt) copy.state = 'partner_timeout'
      copy.checkinDue = copy.state === 'accepted' && now >= copy.nextCheckinAt && now < copy.checkinDeadlineAt
    } else if (now >= item.at + codeWindow) copy.state = 'expired'
  }
  if (copy.state === 'accepted' && item.at <= now) {
    if (item.by !== actor || item.sent) copy.code = pin(secret, item.id)
    copy.remaining = 5 - attempts
  }
  return copy
}

export function changeCheck(secret, pair, input, actor, now) {
  if (input.action === 'requestCheck') {
    requireThat(pair.checks.filter(c => ['pending', 'accepted'].includes(publicCheck(secret,c,actor,now).state)).length < 5, 'limit')
    pair.checks.push({
      id: randomUUID(), by: actor, at: future(input.at, now), title: label(input.title),
      state: 'pending', attempts: 0, asked: false, sent: false, revision: pair.rev + 1,
      ...checkOptions(input)
    })
    return 'check_invite'
  }
  const item = pair.checks.find(x => x.id === input.check)
  requireThat(item, 'missing', 404)
  const mine = item.by === actor
  const status = publicCheck(secret, item, actor, now)
  const due = item.at <= now && status.state === 'accepted'
  switch (input.action) {
    case 'acceptCheck':
    case 'declineCheck':
      requireThat(!mine && status.state === 'pending', 'unavailable', 409)
      item.state = input.action === 'acceptCheck' ? 'accepted' : 'declined'
      item.revision = pair.rev + 1
      if (item.state === 'declined') item.finished = now
      else if (item.strict) item.lastPartnerConfirmAt = item.at
      return item.state
    case 'cancelCheck':
      if (mine && item.strict && status.state === 'accepted')
        requireThat(now < item.at - (item.lockEditsBeforeMs || 0), 'locked', 409)
      requireThat(['pending', 'accepted'].includes(status.state) && (!mine || now < item.at), 'unavailable', 409)
      item.state = 'cancelled'
      item.finished = now
      return 'cancelled'
    case 'confirmPartner':
      requireThat(!mine && item.strict && due && now < status.checkinDeadlineAt, 'unavailable', 409)
      item.lastPartnerConfirmAt = now
      return 'partner_confirmed'
    case 'reportCheat':
      // Accept offline cheat reports even after a partner timeout, up to the 7-day retention bound.
      requireThat(mine && item.strict && item.state === 'accepted' && item.at <= now && now <= item.at + 7 * day, 'unavailable', 409)
      requireThat(cheatReasons.includes(input.reason))
      item.state = 'cheated'
      item.cheatReason = input.reason
      item.finished = now
      return 'cheated'
    case 'askCode':
      requireThat(mine && due && !item.asked, 'unavailable', 409)
      item.asked = true
      return 'code_requested'
    case 'sendCode':
      requireThat(!mine && due && !item.sent, 'unavailable', 409)
      item.sent = true
      return 'code_shared'
    case 'verifyCode':
      requireThat(mine && due && item.attempts < 5, 'unavailable', 409)
      requireThat(typeof input.code === 'string' && /^\d{6}$/.test(input.code))
      if (!timingSafeEqual(Buffer.from(input.code), Buffer.from(pin(secret, item.id)))) {
        item.attempts++
        return null
      }
      item.state = 'confirmed'
      item.finished = now
      return 'confirmed'
    case 'finishCheck':
      requireThat(mine && !item.strict && item.state === 'accepted' && item.at <= now, 'unavailable', 409)
      requireThat(input.outcome === 'skipped' || (input.outcome === 'backup' && now - item.at >= 120000), 'unavailable', 409)
      item.state = input.outcome
      item.finished = now
      return item.state
    default:
      requireThat(false, 'action')
  }
}
