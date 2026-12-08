import assert from 'node:assert/strict'
import test from 'node:test'
import { beijingDateTime, isCalendarDate, isClockTime, toBeijingInstant } from '../frontend/src/utils/beijingTime.ts'

test('calendar days must be complete and real', () => {
  for (const invalid of ['', '2026-12-', '2026-12-9', '2026-02-29', '2026-04-31']) {
    assert.equal(isCalendarDate(invalid), false)
    assert.equal(toBeijingInstant(invalid, '21:00'), null)
  }
  assert.equal(isCalendarDate('2028-02-29'), true)
})

test('clock inputs require valid hours and minutes', () => {
  for (const invalid of ['', '21:', '21:60', '24:00', '9:00']) {
    assert.equal(isClockTime(invalid), false)
    assert.equal(toBeijingInstant('2026-12-07', invalid), null)
  }
})

test('Beijing midnight uses the next calendar day regardless of device zone', () => {
  const now = Date.parse('2026-12-07T15:58:00Z')
  const selected = beijingDateTime(now + 5 * 60_000)
  assert.deepEqual(selected, { date: '2026-12-08', time: '00:03' })
  assert.equal(toBeijingInstant(selected.date, selected.time)?.toISOString(), '2026-12-07T16:03:00.000Z')
})
