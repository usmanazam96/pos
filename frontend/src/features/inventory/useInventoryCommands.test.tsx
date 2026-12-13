import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { InventoryApiError, inventoryApi } from '../../api/inventory'
import { useInventoryCommands } from './useInventoryCommands'
import { context, ids } from './inventoryFixtures.test-support'

afterEach(() => { cleanup(); vi.restoreAllMocks() })
const receipt = { operation: 'post' as const, id: ids.source, status: 'POSTED', version: 2, movementId: ids.posting, costEventId: ids.posting }
const intent = () => ({ operation: 'post' as const, sourceId: ids.source, version: 1 as const, body: { reason: 'Checked original' } })
function wrapper() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  return ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
}
describe('inventory command recovery', () => {
  it('keeps the original payload/key/revision and blocks another command until unknown outcome resolves', async () => {
    const execute = vi.spyOn(inventoryApi, 'execute').mockRejectedValueOnce(new InventoryApiError('NETWORK', true)).mockResolvedValueOnce(receipt)
    const { result } = renderHook(() => useInventoryCommands(context), { wrapper: wrapper() })
    const original = intent()
    act(() => result.current.submit(original))
    await waitFor(() => expect(result.current.pending?.uncertain).toBe(true))
    original.body.reason = 'Changed after failure'
    act(() => result.current.submit(intent()))
    expect(execute).toHaveBeenCalledTimes(1)
    const key = result.current.pending!.key
    act(() => result.current.replay())
    await waitFor(() => expect(result.current.receipt).toEqual(receipt))
    expect(execute.mock.calls[1][1]).toEqual({ ...intent(), body: { reason: 'Checked original' } })
    expect(execute.mock.calls[0][2]).toBe(key); expect(execute.mock.calls[1][2]).toBe(key)
    expect(result.current.pending).toBeNull()
  })
  it('does not resolve a prior unknown outcome merely because a replay is now forbidden', async () => {
    vi.spyOn(inventoryApi, 'execute').mockRejectedValueOnce(new InventoryApiError('NETWORK', true))
      .mockRejectedValueOnce(new InventoryApiError('FORBIDDEN', false, 403))
    const { result } = renderHook(() => useInventoryCommands(context), { wrapper: wrapper() })
    act(() => result.current.submit(intent()))
    await waitFor(() => expect(result.current.pending?.uncertain).toBe(true))
    const key = result.current.pending!.key
    act(() => result.current.replay())
    await waitFor(() => expect(result.current.error).toBe('FORBIDDEN'))
    expect(result.current.pending?.key).toBe(key)
  })
  it('prevents double-submit while sending and guards page unload', async () => {
    let finish!: (value: typeof receipt) => void
    const execute = vi.spyOn(inventoryApi, 'execute').mockReturnValue(new Promise(resolve => { finish = resolve }))
    const { result } = renderHook(() => useInventoryCommands(context), { wrapper: wrapper() })
    act(() => { result.current.submit(intent()); result.current.submit(intent()) })
    expect(execute).toHaveBeenCalledTimes(1)
    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event); expect(event.defaultPrevented).toBe(true)
    await act(async () => { finish(receipt) })
    const completed = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(completed)
    expect(completed.defaultPrevented).toBe(false)
  })
  it('clears private state on scope replacement and ignores late old-branch acknowledgements', async () => {
    let finish!: (value: typeof receipt) => void
    vi.spyOn(inventoryApi, 'execute').mockReturnValue(new Promise(resolve => { finish = resolve }))
    const { result, rerender } = renderHook(({ current }) => useInventoryCommands(current), { wrapper: wrapper(), initialProps: { current: context } })
    act(() => result.current.submit(intent()))
    rerender({ current: { ...context, activeBranchId: ids.tenant } })
    await act(async () => { finish(receipt) })
    expect(result.current.pending).toBeNull(); expect(result.current.receipt).toBeNull()
  })
  it('allows explicit correction after a definitive initial rejection and never sends offline', async () => {
    const execute = vi.spyOn(inventoryApi, 'execute').mockRejectedValueOnce(new InventoryApiError('OPENING_VERSION_MISMATCH', false, 412))
    const { result } = renderHook(() => useInventoryCommands(context), { wrapper: wrapper() })
    act(() => result.current.submit(intent()))
    await waitFor(() => expect(result.current.error).toBe('OPENING_VERSION_MISMATCH'))
    expect(result.current.pending).toBeNull()
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
    act(() => result.current.submit(intent())); expect(execute).toHaveBeenCalledTimes(1)
  })
})
