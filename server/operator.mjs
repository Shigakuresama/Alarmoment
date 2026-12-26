// Private operator commands only. Excluded from the Neon bundle and never exposed by HTTP.
import { pathToFileURL } from 'node:url'
import { day, handle, requireThat } from './clock.mjs'
import { pairs } from './pair.mjs'
import { hostedOptions, pushOptions } from './host.mjs'
import { firebase, tell } from './push.mjs'
import { database } from './store.mjs'
import { aiReports, grantPremium, revokePremium } from './premium.mjs'

const retention = 30 * day

// Do not include alarm titles, account names, codes or contact information in the queue.
export function listReports(store, now = Date.now()) {
  return store.all(`SELECT r.case_id AS id, r.reason, r.at,
    (SELECT count(*) FROM reports recent WHERE recent.other = r.other AND recent.at > $1) AS reports,
    (SELECT count(*) FROM pairs p WHERE r.other IN (p.owner, p.guest)) AS memberships
    FROM reports r WHERE r.reviewed IS NULL AND r.at > $1 ORDER BY r.at, r.case_id LIMIT 100`,
    now - retention)
}

export async function reviewReport(store, id, decision, now = Date.now(), push) {
  requireThat(['restrict', 'dismiss'].includes(decision), 'decision')
  let names
  const review = await store.transaction(async tx => {
    names = new Set()
    // An expired, already reviewed or deleted case can never act on a re-used username.
    const report = await tx.one(`UPDATE reports SET reviewed = $1, decision = $2
      WHERE case_id = $3 AND reviewed IS NULL AND at > $4 AND at <= $1 RETURNING other`,
      now, decision, id, now - retention)
    requireThat(report, 'closed')
    if (decision === 'dismiss') return { decision }
    const owner = await tx.one(`UPDATE accounts SET restricted_since = $1
      WHERE name = $2 RETURNING uid`, now, report.other)
    requireThat(owner, 'closed')
    const ended = await pairs(tx, names).endMemberships(report.other, now)
    names.add(report.other)
    return { decision, account: owner.uid, since: now, ended }
  })
  await tell(store, push, { names }, now)
  return review
}

export async function liftRestriction(store, account, since, now = Date.now(), push) {
  requireThat(Number.isSafeInteger(since) && since > 0, 'timestamp')
  const row = await store.one(`UPDATE accounts SET restricted_since = NULL
    WHERE uid = $1 AND restricted_since = $2 RETURNING name`, account, since)
  requireThat(row, 'changed')
  await tell(store, push, { names: new Set([row.name]) }, now)
  return { restored: true }
}

async function run([command, id, value, confirm, ...extra]) {
  const usage = 'Use list, inspect CASE_ID, review CASE_ID dismiss|restrict --apply, restore ACCOUNT_ID SINCE --apply, ' +
    'grant NAME --apply, revoke NAME --apply or ai-reports'
  if (extra.length || !['list', 'inspect', 'review', 'restore', 'grant', 'revoke', 'ai-reports'].includes(command))
    throw new Error(usage)
  const store = database(hostedOptions(process.env).connection)
  // With the messages key in the environment, the people concerned see the result at once.
  const push = firebase(pushOptions(process.env))
  try {
    if (command === 'list' && !id) return await listReports(store)
    if (command === 'ai-reports' && !id) return await aiReports(store)
    if (['grant', 'revoke'].includes(command) && value === '--apply' && !confirm) {
      const result = command === 'grant' ? await grantPremium(store, id, Date.now()) : await revokePremium(store, id)
      await tell(store, push, { names: new Set([handle(id)]) }, Date.now())
      return result
    }
    if (command === 'inspect' && id && !value) {
      const detail = await store.one(`SELECT r.case_id, r.other AS reported, r.reason, r.at,
        a.uid, a.restricted_since, r.decision, r.reviewed
        FROM reports r JOIN accounts a ON a.name = r.other
        WHERE r.case_id = $1 AND r.at > $2`, id, Date.now() - retention)
      requireThat(detail, 'closed')
      return detail
    }
    if (command === 'review' && confirm === '--apply') return await reviewReport(store, id, value, Date.now(), push)
    if (command === 'restore' && confirm === '--apply')
      return await liftRestriction(store, id, Number(value), Date.now(), push)
    throw new Error(usage)
  } finally {
    await store.close()
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    console.log(await run(process.argv.slice(2)))
  } catch (error) {
    const reasons = ['decision', 'timestamp', 'closed', 'changed']
    console.error(reasons.includes(error.message) ? error.message : 'Review command failed. Check arguments and access.')
    process.exitCode = 1
  }
}
