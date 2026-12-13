import { afterEach, describe, expect, it, vi } from 'vitest'
import { InventoryApiError, inventoryApi } from './inventory'
import { context, ids, json, sourceDetail, time } from '../features/inventory/inventoryFixtures.test-support'

afterEach(() => vi.restoreAllMocks())
describe('inventory transport', () => {
  it('sends exact decimal strings, session CSRF and the original command identity without tenant selectors', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: ids.source, status: 'AWAITING_APPROVAL', version: 0 }))
    const body = { locationId: ids.location, variantId: ids.variant, baseQuantity: '0.123456', totalCostPkr: '0.00000000', evidenceReference: 'COUNT', reason: 'Opening' }
    await inventoryApi.execute(context, { operation: 'propose', body }, ids.source)
    expect(fetch).toHaveBeenCalledWith('/api/v1/inventory/openings', expect.objectContaining({ credentials: 'same-origin', cache: 'no-store',
      body: JSON.stringify(body), headers: expect.objectContaining({ 'X-CSRF-Token': 'test-csrf', 'Idempotency-Key': ids.source }) }))
    expect(JSON.parse(fetch.mock.calls[0][1]!.body as string)).not.toHaveProperty('branchId')
  })
  it('binds approval/post to their original source and revision, including revision zero', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ id: ids.source, status: 'APPROVED_PENDING_POSTING', version: 1 }))
      .mockResolvedValueOnce(json({ sourceId: ids.source, postingId: ids.posting, movementId: ids.posting, costEventId: ids.posting, status: 'POSTED', version: 2 }))
    await inventoryApi.execute(context, { operation: 'approve', sourceId: ids.source, version: 0, body: { reason: 'Checked' } }, ids.approval)
    await inventoryApi.execute(context, { operation: 'post', sourceId: ids.source, version: 1, body: { reason: 'Post' } }, ids.posting)
    expect(fetch.mock.calls[0][1]?.headers).toMatchObject({ 'If-Match': '"0"', 'Idempotency-Key': ids.approval })
    expect(fetch.mock.calls[1][1]?.headers).toMatchObject({ 'If-Match': '"1"', 'Idempotency-Key': ids.posting })
  })
  it('rejects a foreign branch, wrong source, inconsistent approval and wrong mutation identity', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    const foreign = sourceDetail(); foreign.source.branchId = ids.tenant
    fetch.mockResolvedValueOnce(json(foreign)); await expect(inventoryApi.source(context, ids.source)).rejects.toMatchObject({ uncertain: false })
    fetch.mockResolvedValueOnce(json(sourceDetail())); await expect(inventoryApi.source(context, ids.posting)).rejects.toBeInstanceOf(InventoryApiError)
    const invalid = sourceDetail(); invalid.status = 'POSTED'; invalid.version = 2
    fetch.mockResolvedValueOnce(json(invalid)); await expect(inventoryApi.source(context, ids.source)).rejects.toBeInstanceOf(InventoryApiError)
    fetch.mockResolvedValueOnce(json({ id: ids.posting, version: 1, status: 'APPROVED_PENDING_POSTING' }))
    await expect(inventoryApi.execute(context, { operation: 'approve', sourceId: ids.source, version: 0, body: { reason: 'Check' } }, ids.approval))
      .rejects.toMatchObject({ uncertain: true })
  })
  it('never accepts a numeric quantity or hidden valuation in a quantity-only response', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ locationId: ids.location, variantId: ids.variant, baseUnitId: ids.unit,
      segmentKey: 'UNTRACKED', onHand: 1, version: 1 })).mockResolvedValueOnce(json({ locationId: ids.location, variantId: ids.variant, baseUnitId: ids.unit,
      segmentKey: 'UNTRACKED', onHand: '1', version: 1, carryingValuePkr: '100' }))
    await expect(inventoryApi.balance(context, ids.location, ids.variant)).rejects.toBeInstanceOf(InventoryApiError)
    await expect(inventoryApi.balance(context, ids.location, ids.variant)).rejects.toBeInstanceOf(InventoryApiError)
    expect(fetch).toHaveBeenCalledTimes(2)
  })
  it('classifies network/invalid acknowledgement/503 as unknown and preserves sanitized definitive denials', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new Error('network')).mockResolvedValueOnce(json({}, 200))
      .mockResolvedValueOnce(json({ code: 'SETUP_UNAVAILABLE', message: 'Sensitive database details' }, 503))
      .mockResolvedValueOnce(json({ code: 'FORBIDDEN' }, 403))
    const intent = { operation: 'propose' as const, body: {} }
    for (let i = 0; i < 3; i++) await expect(inventoryApi.execute(context, intent, ids.source)).rejects.toMatchObject({ uncertain: true })
    await expect(inventoryApi.execute(context, intent, ids.source)).rejects.toMatchObject({ uncertain: false, code: 'FORBIDDEN', status: 403 })
    expect(fetch).toHaveBeenCalledTimes(4)
  })
  it('requires matching region/location/policy branches and bounds location lists', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    fetch.mockResolvedValueOnce(json({ id: ids.branch, branchId: ids.tenant, timezone: 'UTC', reason: 'Setup', actorId: ids.actor, version: 0, createdAt: time }))
    await expect(inventoryApi.region(context)).rejects.toBeInstanceOf(InventoryApiError)
    fetch.mockResolvedValueOnce(json({ id: ids.branch, branchId: ids.tenant, maximumBranchValuePkr: '0', reason: 'Setup', actorId: ids.actor, createdAt: time }))
    await expect(inventoryApi.policy(context)).rejects.toBeInstanceOf(InventoryApiError)
    const item = { id: ids.location, branchId: ids.branch, code: 'MAIN', name: 'Main', type: 'SELLABLE', reason: 'Setup', actorId: ids.actor, version: 0, createdAt: time }
    fetch.mockResolvedValueOnce(json([item, item])); await expect(inventoryApi.locations(context)).rejects.toBeInstanceOf(InventoryApiError)
  })
  it('checks balance, valuation and movement identities and forwards read cancellation', async () => {
    const controller = new AbortController()
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ locationId: ids.posting, variantId: ids.variant, baseUnitId: ids.unit, segmentKey: 'UNTRACKED', onHand: '1', version: 1 }))
      .mockResolvedValueOnce(json({ branchId: ids.branch, variantId: ids.posting, ownedQuantity: '1', carryingValuePkr: '0', averageBaseCostPkr: '0', averageResidualPkr: '0', version: 1 }))
      .mockResolvedValueOnce(json({ id: ids.posting, sourceId: ids.source, postingId: ids.posting, locationId: ids.location, variantId: ids.variant, baseUnitId: ids.unit,
        baseQuantity: '1', baseFactor: '1', unitVersion: 0, trackingVersion: 0, businessDate: '2026-12-10', timezone: 'UTC', occurredAt: time, actorId: ids.actor, reason: 'Post' }))
    await expect(inventoryApi.balance(context, ids.location, ids.variant, controller.signal)).rejects.toBeInstanceOf(InventoryApiError)
    await expect(inventoryApi.valuation(context, ids.variant)).rejects.toBeInstanceOf(InventoryApiError)
    await expect(inventoryApi.movement(context, ids.source)).rejects.toBeInstanceOf(InventoryApiError)
    expect(fetch.mock.calls[0][1]?.signal).toBe(controller.signal)
  })
})
