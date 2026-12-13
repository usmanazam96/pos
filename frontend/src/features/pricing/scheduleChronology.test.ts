import { expect, it } from 'vitest'
import { compareScheduleInstants, scheduleContainsInstant } from './scheduleChronology'

it('compares offset-equivalent instants and preserves fractional precision at half-open boundaries', () => {
  expect(compareScheduleInstants('2026-12-08T10:00:00+05:00', '2026-12-08T05:00:00Z')).toBe(0)
  expect(compareScheduleInstants('2026-12-08T05:00:00.000001Z', '2026-12-08T05:00:00.000002Z')).toBeLessThan(0)
  expect(compareScheduleInstants('2026-12-08T05:00:00.100Z', '2026-12-08T05:00:00.1Z')).toBe(0)
  expect(scheduleContainsInstant('2026-12-08T05:00:00.000001Z', '2026-12-08T05:00:00.000002Z', '2026-12-08T05:00:00.000001Z')).toBe(true)
  expect(scheduleContainsInstant('2026-12-08T05:00:00.000001Z', '2026-12-08T05:00:00.000002Z', '2026-12-08T05:00:00.000002Z')).toBe(false)
  expect(scheduleContainsInstant('2026-12-08T05:00:00Z', null, '2026-12-09T05:00:00Z')).toBe(true)
})
