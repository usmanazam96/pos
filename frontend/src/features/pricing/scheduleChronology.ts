// Compare captured instants without losing sub-millisecond boundary precision.
export function compareScheduleInstants(left: string, right: string) {
  const seconds = Math.floor(Date.parse(left) / 1000) - Math.floor(Date.parse(right) / 1000)
  if (seconds) return seconds
  const fraction = (value: string) => /\.(\d+)(?:Z|[+-]\d{2}:\d{2})$/.exec(value)?.[1] ?? ''
  const a = fraction(left); const b = fraction(right); const width = Math.max(a.length, b.length)
  return a.padEnd(width, '0').localeCompare(b.padEnd(width, '0'))
}
export function scheduleContainsInstant(from: string, until: string | null, at: string) {
  return compareScheduleInstants(from, at) <= 0 && (until === null || compareScheduleInstants(at, until) < 0)
}
