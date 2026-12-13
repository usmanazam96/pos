import { expect, it } from 'vitest'
import { validSimulationId, validSimulationQuantity } from './simulationValidation'

it('accepts bounded positive decimals without rounding or exponent normalization', () => {
  for (const value of ['1', '1.00000000', '0.00000001', '9999999999999999.99999999']) expect(validSimulationQuantity(value)).toBe(true)
  for (const value of ['', '0', '0.00000000', '-1', '01', '.5', '1.', '1e2', ' 1 ', '1.000000001', '10000000000000000']) expect(validSimulationQuantity(value)).toBe(false)
})
it('validates trimmed UUID references', () => {
  expect(validSimulationId(' 33333333-4444-4555-8666-777777777777 ')).toBe(true)
  expect(validSimulationId('not-an-id')).toBe(false)
})
