import { afterEach, describe, expect, it, vi } from 'vitest'
import { catalogApi } from './catalog'
import { cashItemsApi } from './cashItems'
import { context, ids, json, time } from '../features/inventory/inventoryFixtures.test-support'
const resolved = { productId: ids.variant, variantId: ids.variant, unitId: ids.unit, baseFactor: '1.000000', identifierKind: 'SKU', canonicalIdentity: 'ITEM-1', periodId: null, productVersion: 2, variantVersion: 1, asOf: time, validUntil: '2099-01-01T00:00:00Z', scope: 'CATALOG_IDENTITY_ONLY' }
const variant = { id: ids.variant, productId: ids.variant, sku: 'ITEM-1', attributes: {}, baseUnitId: ids.unit, status: 'ACTIVE', version: 1 }
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })
function setup(value: unknown = resolved) {
 const fetch = vi.fn().mockResolvedValue(json(value)); vi.stubGlobal('fetch', fetch)
 vi.spyOn(catalogApi, 'getVariant').mockResolvedValue({ data: variant, etag: '"1"' }); return fetch
}
describe('cash identity owner integration', () => {
 it('resolves exact SKU with CSRF and no write command identity', async () => {
  const fetch = setup()
  expect(await cashItemsApi.resolve(context, { sku: ' ITEM-1 ' })).toMatchObject({ variantId: ids.variant, baseUnitId: ids.unit })
  expect(fetch.mock.calls[0][1]).toMatchObject({ method: 'POST', credentials: 'same-origin', cache: 'no-store', body: '{"sku":"ITEM-1"}' })
  expect(fetch.mock.calls[0][1].headers['X-CSRF-Token']).toBe(context.csrfToken)
  expect(fetch.mock.calls[0][1].headers['Idempotency-Key']).toBeUndefined()
 })
 it('preserves barcode leading zeroes and declared symbology', async () => {
  const fetch = setup({ ...resolved, identifierKind: 'BARCODE', periodId: ids.source })
  await cashItemsApi.resolve(context, { rawValue: '012345678905', symbology: 'UPC_A' })
  expect(JSON.parse(fetch.mock.calls[0][1].body)).toEqual({ rawValue: '012345678905', symbology: 'UPC_A' })
 })
 it.each([{ unitId: ids.location, baseFactor: '1' }, { unitId: ids.unit, baseFactor: '12' }])('rejects alternate mapping %s', async mapping => {
  setup({ ...resolved, ...mapping })
  await expect(cashItemsApi.resolve(context, { sku: 'ITEM-1' })).rejects.toMatchObject({ code: 'CASH_ALTERNATE_UNIT_UNSUPPORTED' })
 })
 it('rejects metadata changed between reads', async () => {
  setup({ ...resolved, variantVersion: 2 })
  await expect(cashItemsApi.resolve(context, { sku: 'ITEM-1' })).rejects.toMatchObject({ code: 'CASH_ITEM_CHANGED_RESOLVE_AGAIN' })
 })
 it('rejects expired identities', async () => {
  setup({ ...resolved, validUntil: time })
  await expect(cashItemsApi.resolve(context, { sku: 'ITEM-1' })).rejects.toMatchObject({ code: 'CASH_ITEM_EXPIRED_RESOLVE_AGAIN' })
 })
 it('preserves owner gate refusal without draft fallback', async () => {
  const fetch = setup(); fetch.mockResolvedValue(json({ code: 'COMPLIANCE_NOT_READY' }, 409))
  await expect(cashItemsApi.resolve(context, { sku: 'ITEM-1' })).rejects.toMatchObject({ code: 'COMPLIANCE_NOT_READY' })
  expect(catalogApi.getVariant).not.toHaveBeenCalled()
 })
 it('rejects malformed raw identifiers before fetch', async () => {
  const fetch = setup()
  await expect(cashItemsApi.resolve(context, { rawValue: '1e12', symbology: 'EAN_13' })).rejects.toThrow()
  expect(fetch).not.toHaveBeenCalled()
 })
})
const availability = { branchId: ids.branch, locationId: ids.location, variantId: ids.variant, baseUnitId: ids.unit, physicalOnHand: null, eligibleOnHand: null, activeCommitments: '0', availableToSell: null, confirmedIncoming: null, unreservedDemand: null, projectedAvailable: null, status: 'UNKNOWN', reasonCodes: ['NO_REVIEW'], asOf: time, validUntil: null, source: null, eligibilityReviewId: null, eligibilityVersion: null, taxDecisionId: ids.source, complianceDecisionId: ids.approval, completeness: 'INCOMPLETE', scope: 'REVIEWED_RECEIPT_REMAINDER_NO_RESERVATION_WRITES' }
describe('reviewed availability reads', () => {
 it('preserves null unknown and exact known zero', async () => {
  setup(availability)
  expect((await cashItemsApi.availability(context, ids.location, ids.variant)).availableToSell).toBeNull()
  setup({ ...availability, status: 'OUT', availableToSell: '0.000000' })
  expect((await cashItemsApi.availability(context, ids.location, ids.variant)).availableToSell).toBe('0.000000')
 })
 it.each([{ branchId: ids.unit }, { locationId: ids.unit }, { variantId: ids.unit }])('rejects wrong scoped source %s', async changed => {
  setup({ ...availability, ...changed })
  await expect(cashItemsApi.availability(context, ids.location, ids.variant)).rejects.toMatchObject({ code: 'INVALID_CASH_ITEM_SCOPE' })
 })
})
