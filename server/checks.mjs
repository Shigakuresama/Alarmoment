import { createHmac, randomUUID, timingSafeEqual } from 'node:crypto'
import { codeWindow, future, label, requireThat } from './clock.mjs'

function pin(secret, id) {
  const bytes = createHmac('sha256', secret).update('bridge/check/' + id).digest()
  return String(bytes.readUIntBE(0, 6) % 1_000_000).padStart(6, '0')
}

export function publicCheck(secret, item, actor, now) {
  const { attempts, ...copy } = item
  if (item.state === 'pending' && now >= item.at ||
      item.state === 'accepted' && now >= item.at + codeWindow) copy.state = 'expired'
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
      state: 'pending', attempts: 0, asked: false, sent: false, revision: pair.rev + 1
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
      return item.state
    case 'cancelCheck':
      requireThat(['pending', 'accepted'].includes(status.state) && (!mine || now < item.at), 'unavailable', 409)
      item.state = 'cancelled'
      item.finished = now
      return 'cancelled'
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
      requireThat(mine && item.state === 'accepted' && item.at <= now, 'unavailable', 409)
      requireThat(input.outcome === 'skipped' || (input.outcome === 'backup' && now - item.at >= 120000), 'unavailable', 409)
      item.state = input.outcome
      item.finished = now
      return item.state
    default:
      requireThat(false, 'action')
  }
}
