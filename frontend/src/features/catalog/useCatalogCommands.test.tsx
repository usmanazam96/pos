import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi } from '../../api/catalog'
import { useCatalogCommands } from './useCatalogCommands'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 2, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const productId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const command = catalogApi.createProductCommand({ sku: 'RICE-01', names: { en: 'Rice' }, description: '',
  categoryId: '137ba3d4-a9e2-4dab-8814-fbdd575e137f', manufacturerId: null, brandId: null, type: 'STOCKED_GOOD' })

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

describe('catalog command completion', () => {
  it('publishes only a confirmed success and does not classify a follow-up read failure as unknown', async () => {
    vi.spyOn(catalogApi, 'runCommand').mockResolvedValue({
      data: { id: productId, version: 0, status: 'DRAFT' }, etag: '"0"',
    })
    const committed = vi.fn()
    const { result } = renderHook(() => useCatalogCommands(context, committed))

    act(() => result.current.submit(command, catalogApi.mutationSchema, 'Create product', async () => {
      throw new Error('follow-up read failed')
    }))

    await waitFor(() => expect(result.current.followUpFailed).toBe(true))
    expect(committed).toHaveBeenCalledTimes(1)
    expect(result.current.pending).toBeNull()
    expect(result.current.error).toBeNull()
  })

  it('does not publish an unknown result and publishes after the identical replay is confirmed', async () => {
    const run = vi.spyOn(catalogApi, 'runCommand')
      .mockRejectedValueOnce(new Error('network unavailable'))
      .mockResolvedValueOnce({ data: { id: productId, version: 0, status: 'DRAFT' }, etag: '"0"' })
    const committed = vi.fn()
    const { result } = renderHook(() => useCatalogCommands(context, committed))

    act(() => result.current.submit(command, catalogApi.mutationSchema, 'Create product'))
    await waitFor(() => expect(result.current.pending).not.toBeNull())
    expect(committed).not.toHaveBeenCalled()
    const original = result.current.pending?.command

    act(() => result.current.replay())
    await waitFor(() => expect(result.current.pending).toBeNull())
    expect(committed).toHaveBeenCalledTimes(1)
    expect(run.mock.calls[0][0]).toBe(original)
    expect(run.mock.calls[1][0]).toBe(original)
  })
})
