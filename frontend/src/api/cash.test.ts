import { afterEach, describe, expect, it, vi } from 'vitest'
import { prepared } from '../features/pos/cashFixtures.test-support'
import { cashApi } from './cash'
import { context, ids, json } from '../features/inventory/inventoryFixtures.test-support'

afterEach(() => vi.unstubAllGlobals())
const post = { operation: 'post' as const, source: ids.source, body: { preparationDigest: 'a'.repeat(64), reason: 'Verified' } }
describe('cash transport', () => {
  it('reads exact server preparation facts without turning a historical source into readiness', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(prepared)))
    expect(await cashApi.preparation(context, ids.source)).toEqual(prepared)
  })
  it('rejects preparation from another branch or owner', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ ...prepared, branchId: ids.location })))
    await expect(cashApi.preparation(context, ids.source)).rejects.toMatchObject({ code: 'INVALID_CASH_SCOPE' })
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ ...prepared, ownerId: ids.proposer })))
    await expect(cashApi.preparation(context, ids.source)).rejects.toMatchObject({ code: 'INVALID_CASH_SOURCE' })
  })

  it('sends only original digest/reason, original revision/key and fresh CSRF', async () => {
    const fetch = vi.fn().mockResolvedValue(json({ invoiceId: ids.posting, version: 0, status: 'POSTED' }, 201)); vi.stubGlobal('fetch', fetch)
    expect(await cashApi.execute(context, post, ids.approval)).toEqual({ id: ids.posting, version: 0, status: 'POSTED' })
    expect(fetch).toHaveBeenCalledWith(`/api/v1/pos/cash-preparations/${ids.source}/post`, expect.objectContaining({ method: 'POST', credentials: 'same-origin', cache: 'no-store', body: JSON.stringify(post.body), headers: expect.objectContaining({ 'If-Match': '"0"', 'Idempotency-Key': ids.approval, 'X-CSRF-Token': context.csrfToken }) }))
  })
  it.each([408, 429, 500, 503])('treats %s writes as unknown outcomes', async status => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ code: 'RETRY_LATER' }, status)))
    await expect(cashApi.execute(context, post, ids.approval)).rejects.toMatchObject({ uncertain: true, status })
  })
  it('treats malformed successful write as unknown and suppresses untrusted messages', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ invoiceId: 'bad' }, 201)))
    await expect(cashApi.execute(context, post, ids.approval)).rejects.toMatchObject({ code: 'INVALID_CASH_RESPONSE', uncertain: true })
  })
  it('distinguishes definite gate refusal from timeout', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ code: 'CASH_PREPARATION_STALE' }, 409)))
    await expect(cashApi.execute(context, post, ids.approval)).rejects.toMatchObject({ code: 'CASH_PREPARATION_STALE', uncertain: false })
  })
  it('retains exact wide decimal input without client arithmetic', async () => {
    const fetch = vi.fn().mockResolvedValue(json({ id: ids.source, version: 0, status: 'PREPARED' }, 201)); vi.stubGlobal('fetch', fetch)
    const body = { locationId: ids.location, variantId: ids.variant, baseQuantity: '0.000001', receivedCash: '99999999999999999.99', reason: 'Checked' }
    await cashApi.execute(context, { operation: 'prepare', source: ids.source, body }, ids.approval)
    expect(fetch.mock.calls[0][1].body).toBe(JSON.stringify(body))
  })
  it('rejects invalid identifiers before any fetch', async () => {
    const fetch = vi.fn(); vi.stubGlobal('fetch', fetch)
    await expect(cashApi.execute(context, { ...post, source: '../escape' }, ids.approval)).rejects.toThrow()
    expect(fetch).not.toHaveBeenCalled()
  })
})
