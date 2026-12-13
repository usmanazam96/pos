import { describe, expect, it } from 'vitest'
import { openingSchemas } from './openingSchemas'
import { ids } from './inventoryFixtures.test-support'

const input = { locationId: ids.location, variantId: ids.variant, baseQuantity: '0.123456', totalCostPkr: '0.00000000', evidenceReference: 'COUNT', reason: 'Opening' }
describe('opening input constraints', () => {
  it('preserves explicit exact decimals and rejects zero/rounded/exponent/overflow/ambiguous quantities', () => {
    expect(openingSchemas.propose.parse(input)).toEqual(input)
    for (const value of ['', '0', '0.000000', '1.0000001', '1e2', '-1', '1,5', '01', '100000000000000', ' 1'])
      expect(openingSchemas.propose.safeParse({ ...input, baseQuantity: value }).success, value).toBe(false)
    for (const value of ['', '-1', '1.123456789', '1e2', '100000000000000'])
      expect(openingSchemas.propose.safeParse({ ...input, totalCostPkr: value }).success, value).toBe(false)
  })
  it('requires explicit policy/location/identity/reason inputs without hidden defaults or selectors', () => {
    expect(openingSchemas.policy.safeParse({ maximumBranchValuePkr: '0', reason: 'Reviewed' }).success).toBe(true)
    expect(openingSchemas.policy.safeParse({ reason: 'Reviewed' }).success).toBe(false)
    expect(openingSchemas.location.safeParse({ code: 'main', name: 'Main', type: 'SELLABLE', reason: 'Setup' }).success).toBe(false)
    expect(openingSchemas.propose.safeParse({ ...input, locationId: 'invalid' }).success).toBe(false)
    expect(openingSchemas.propose.safeParse({ ...input, branchId: ids.branch }).success).toBe(false)
    expect(openingSchemas.propose.safeParse({ ...input, reason: 'Injected\nreason' }).success).toBe(false)
  })
})
