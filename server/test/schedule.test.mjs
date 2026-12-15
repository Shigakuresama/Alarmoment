import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { alertOrder, firstAlert } from '../clock.mjs'

test('first sync orders by ring time and never projects a past reminder', () => {
  const path = new URL('../../contracts/fixtures/alert-order.json', import.meta.url)
  const { response, firstSync } = JSON.parse(readFileSync(path, 'utf8'))
  for (const { now, ids, alerts } of firstSync) {
    const events = response.groups[0].events.toSorted(alertOrder(now)).filter(e => e.at > now)
    assert.deepEqual(events.map(e => e.id), ids)
    assert.deepEqual(events.map(e => firstAlert(e, now)), alerts)
  }
})
