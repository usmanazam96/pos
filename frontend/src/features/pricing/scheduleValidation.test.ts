import { expect, it } from 'vitest'
import { validSchedulePrice, validScheduleReference } from './scheduleValidation'

it('accepts zero and bounded exact price text without rounding', () => {
  for (const value of ['0', '0.00000000', '0.00000001', '9999999999999999.99999999']) expect(validSchedulePrice(value)).toBe(true)
  for (const value of ['', '-1', '+1', '01', '.5', '1.', '1e2', ' 1 ', '1.000000001', '10000000000000000']) expect(validSchedulePrice(value)).toBe(false)
})
it('validates trimmed UUID references without normalizing user input or looking up entities', () => {
  expect(validScheduleReference(' abcdefab-4444-4555-8666-777777777777 ')).toBe(true)
  for (const value of ['', 'bad', 'abcdefab']) expect(validScheduleReference(value)).toBe(false)
})
