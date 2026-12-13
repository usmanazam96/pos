import { expect, it } from 'vitest'
import { ruleReferenceValidation, validRuleMinimum, validRulePriority, validRuleValue } from './ruleValidation'

it('checks percentage bounds and decimal text without monetary floating-point conversion', () => {
  for (const value of ['0.00000001', '99.99999999', '100.00000000']) expect(validRuleValue(value, 'PERCENTAGE')).toBe(true)
  for (const value of ['0', '100.00000001', '101', '1e2', '01', '1.000000001']) expect(validRuleValue(value, 'PERCENTAGE')).toBe(false)
  expect(validRuleValue('9999999999999999.99999999', 'FIXED_PER_UNIT')).toBe(true)
})
it('checks minimum precision after trailing zeros and bounded integer priorities', () => {
  for (const value of ['0', '0.00000000', '1.12345600']) expect(validRuleMinimum(value)).toBe(true)
  for (const value of ['-1', '1.12345601', '.5']) expect(validRuleMinimum(value)).toBe(false)
  for (const value of ['0', '1000']) expect(validRulePriority(value)).toBe(true)
  for (const value of ['1001', '-1', '1.5', '1e2']) expect(validRulePriority(value)).toBe(false)
})
it('rejects malformed, duplicate, overlapping and oversized scope lists', () => {
  const id = 'abcdefab-4444-4555-8666-777777777777'
  expect(ruleReferenceValidation('', '')).toEqual({ included: true, excluded: true })
  expect(ruleReferenceValidation(` ${id} `, '')).toEqual({ included: true, excluded: true })
  expect(ruleReferenceValidation(`${id},${id.toUpperCase()}`, '').included).toBe(false)
  expect(ruleReferenceValidation(`${id},`, '').included).toBe(false)
  expect(ruleReferenceValidation(id, id.toUpperCase())).toEqual({ included: false, excluded: false })
  const ids = Array.from({ length: 501 }, (_, index) => `${String(index).padStart(8, '0')}-4444-4555-8666-777777777777`)
  expect(ruleReferenceValidation(ids.slice(0, 500).join(','), '').included).toBe(true)
  expect(ruleReferenceValidation(ids.join(','), '').included).toBe(false)
})
