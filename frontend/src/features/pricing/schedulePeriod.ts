export function localScheduleInstant(value: string): string | null {
  return scheduleInstant(value, 'LOCAL')
}

export type ScheduleTimeMode = 'LOCAL' | 'UTC'
function scheduleInstant(value: string, mode: ScheduleTimeMode): string | null {
  const parts = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,3}))?)?$/.exec(value)
  if (!parts) return null
  const date = new Date(mode === 'UTC' ? `${value}Z` : value)
  const expected = parts.slice(1, 7).map(part => Number(part ?? 0))
  const actual = mode === 'UTC'
    ? [date.getUTCFullYear(), date.getUTCMonth() + 1, date.getUTCDate(), date.getUTCHours(), date.getUTCMinutes(), date.getUTCSeconds()]
    : [date.getFullYear(), date.getMonth() + 1, date.getDate(), date.getHours(), date.getMinutes(), date.getSeconds()]
  if (!Number.isFinite(date.getTime()) || actual.some((part, index) => part !== expected[index])) return null
  return date.toISOString()
}

export function schedulePeriod(from: string, until: string, mode: ScheduleTimeMode = 'LOCAL') {
  const validFrom = scheduleInstant(from, mode)
  const validUntil = until === '' ? null : scheduleInstant(until, mode)
  const valid = validFrom !== null && (until === '' || validUntil !== null)
    && (validUntil === null || Date.parse(validUntil) > Date.parse(validFrom))
  return { validFrom, validUntil, valid }
}
