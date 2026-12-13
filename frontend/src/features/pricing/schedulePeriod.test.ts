import { expect, it } from 'vitest'
import { localScheduleInstant, schedulePeriod } from './schedulePeriod'

it('rejects malformed and normalized invalid calendar values instead of silently changing dates', () => {
  for (const value of ['', 'bad', '2026-02-30T10:00', '2026-13-01T10:00', '2026-12-08T24:00', '2026-12-08T10:00Z']) {
    expect(localScheduleInstant(value)).toBeNull()
  }
})
it('uses browser-local instants and preserves optional seconds/milliseconds', () => {
  expect(localScheduleInstant('2026-12-08T10:00')).toBe(new Date(2026, 11, 8, 10, 0).toISOString())
  expect(localScheduleInstant('2026-12-08T10:00:12.123')).toBe(new Date(2026, 11, 8, 10, 0, 12, 123).toISOString())
})
it('requires strictly increasing instants while allowing open-ended periods', () => {
  expect(schedulePeriod('2026-12-08T10:00', '').valid).toBe(true)
  expect(schedulePeriod('2026-12-08T10:00', '2026-12-08T10:00').valid).toBe(false)
  expect(schedulePeriod('2026-12-08T10:00', '2026-12-08T09:59').valid).toBe(false)
  expect(schedulePeriod('2026-12-08T10:00', '2026-12-08T10:01').valid).toBe(true)
  expect(schedulePeriod('', '2026-12-08T10:00').valid).toBe(false)
})
it('interprets UTC inputs independently of the browser timezone and rejects calendar normalization', () => {
  expect(schedulePeriod('2026-12-08T10:00:12.123', '', 'UTC')).toEqual({
    validFrom: '2026-12-08T10:00:12.123Z', validUntil: null, valid: true,
  })
  expect(schedulePeriod('2026-02-30T10:00', '', 'UTC').valid).toBe(false)
  expect(schedulePeriod('2026-12-08T10:00', '2026-12-08T09:00', 'UTC').valid).toBe(false)
})
