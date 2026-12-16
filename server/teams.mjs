import { createHash, randomUUID } from 'node:crypto'
import { handle, label, requireThat } from './clock.mjs'

// One private membership per invitee uses the existing expiry, block, report, account
// deletion and receipt rules. The organizer sees a single stable schedule. Invitations
// and edits to all memberships commit in the same serializable transaction.
export const maxGuests = 9

function invitees(input, current = []) {
  requireThat(Array.isArray(input.guests) && input.guests.length >= (current.length ? 1 : 2) &&
    current.length + input.guests.length <= maxGuests, 'limit')
  const names = input.guests.map(handle)
  const all = [...names, ...current.map(p => p.guest)]
  requireThat(new Set(all).size === all.length, 'duplicate', 409)
  return names
}

// A review is for this exact set of participants, even after a decline, an expiry
// or a replacement using the same name. A 48-bit value fits every JSON client.
function revision(members) {
  const versions = members.map(p => p.id + ':' + p.rev).sort()
  return createHash('sha256').update(versions.join('/')).digest().readUIntBE(0, 6) || 1
}

function ownerView(members) {
  const accepted = members.filter(m => m.joined)
  const main = accepted[0] ?? members[0]
  const { teamId, ...group } = main
  const joined = accepted.length > 0
  const receipts = new Map()
  for (const m of accepted) for (const r of m.receipts) {
    const key = r.name + '/' + r.event
    const old = receipts.get(key)
    if (!old || r.seen > old.seen || (r.seen === old.seen && r.state === 'stopped')) receipts.set(key,r)
  }
  // Only show shared schedule history from the organizer. Joins and removals are
  // visible separately in the roster, never as another guest's activity.
  return {
    ...group, id:teamId, team:true, rev:revision(members), joined,
    members: members.map(m => ({ name:m.guest, joined:m.joined, expires:m.expires })),
    expires: joined ? null : Math.min(...members.map(m => m.expires)),
    receipts: [...receipts.values()], zones:Object.assign({}, ...accepted.map(m => m.zones)),
    history:(group.history ?? []).filter(h => h.by === group.owner)
  }
}

export function visibleGroups(actor, links) {
  const teams = new Map()
  const results = []
  for (const link of links) {
    if (!link.teamId) results.push(link)
    else if (link.owner === actor) {
      if (!teams.has(link.teamId)) {
        teams.set(link.teamId, [])
        results.push(teams.get(link.teamId))
      }
      teams.get(link.teamId).push(link)
    } else {
      const { teamId, ...personal } = link
      results.push({ ...personal, team:true, receipts:link.joined ? link.receipts : [] })
    }
  }
  return results.map(entry => Array.isArray(entry) ? ownerView(entry) : entry)
}

export function teamActions({ invite, write, remove, notify, record, editAlarm, block }) {
  async function create(actor, input, now) {
    const guests = invitees(input)
    const teamId = randomUUID()
    const name = label(input.name, 32)
    for (const guest of guests) await invite(actor, { name, guest, grants:0 }, now, { teamId, alarms:[] })
  }

  async function extend(actor, input, members, now) {
    const guests = invitees(input, members)
    const first = members[0]
    const teamId = first.teamId ?? first.id
    if (!first.teamId) {
      // A calendar, friend code, or another person's alarms never move into a
      // larger audience. Existing owner and guest keep their exact schedule IDs.
      requireThat(!first.feeds.length && !first.checks.length &&
        first.alarms.every(a => a.by === actor), 'private_group', 409)
      first.teamId = teamId
      first.grants = 0
      first.rev++
      record(first, actor, 'members', now)
      await write(first)
      await notify(first.guest, 'members', first.id, now)
    }
    for (const guest of guests) {
      await invite(actor, { name:first.name, guest, grants:0 }, now,
        { teamId, alarms:first.alarms, rev:first.rev })
    }
  }

  async function change(actor, input, members, now) {
    const first = members[0]
    requireThat(members.every(m => m.owner === actor), 'permission', 403)
    const leaving = input.action === 'leave' && input.scope === 'membership'
    if (first.teamId) {
      requireThat(input.team === true && (leaving || input.rev === revision(members)), 'stale', 409)
    } else {
      requireThat(input.action === 'addMembers' && input.rev === first.rev, 'stale', 409)
    }
    if (input.action === 'addMembers') return extend(actor, input, members, now)
    if (input.action === 'leave') {
      for (const m of members) await remove(m, m.guest, now)
      return
    }
    if (input.action === 'block') {
      requireThat(members.some(m => m.guest === input.member), 'stale', 409)
      return block(actor, input.member, input, now)
    }
    if (input.action === 'removeMember') {
      const target = members.find(m => m.guest === input.member)
      requireThat(target && members.length > 1, 'stale', 409)
      return remove(target, target.guest, now)
    }
    requireThat(['add','edit','remove'].includes(input.action), 'permission', 403)
    // Choose one ID and one revision for the entire series. Membership changes
    // affect the review version above, never the identity of a scheduled alarm.
    first.rev = Math.max(...members.map(m => m.rev), ...first.alarms.map(a => a.revision))
    editAlarm(first, actor, { ...input, others:0 }, now)
    const rev = first.rev + 1
    for (const m of members) {
      m.alarms = first.alarms
      m.rev = rev
      record(m, actor, input.action, now)
      await write(m)
      await notify(m.guest, input.action, m.id, now)
    }
  }

  return { create, change }
}
