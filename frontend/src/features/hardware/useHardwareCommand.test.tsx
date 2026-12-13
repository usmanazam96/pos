import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { hardwareApi, HardwareApiError, HardwareIntent } from '../../api/hardware'
import { context, ids } from '../inventory/inventoryFixtures.test-support'
import { hardwareJournalKey, useHardwareCommand } from './useHardwareCommand'
const intent = (): HardwareIntent => ({ operation: 'handoff', source: ids.source, version: 0, body: { reason: 'Checked' } })
const done = { id: ids.source, version: 1 as const, status: 'DELIVERY_UNCERTAIN' as const, copyNumber: 0 }
beforeEach(() => sessionStorage.clear())
afterEach(() => { cleanup(); vi.restoreAllMocks(); sessionStorage.clear() })
it('persists before fetch, blocks double commands, reloads and recovers identical intent/key', async () => {
  const execute = vi.spyOn(hardwareApi, 'execute').mockImplementationOnce(async () => { expect(JSON.parse(sessionStorage.getItem(hardwareJournalKey)!).intent).toEqual(intent()); throw new HardwareApiError('NETWORK', true) }).mockResolvedValue(done)
  const first = renderHook(() => useHardwareCommand(context)); const original = intent()
  act(() => { first.result.current.submit(original); first.result.current.submit(intent()) })
  await waitFor(() => expect(first.result.current.error).toBe('NETWORK'))
  const key = first.result.current.journal!.key; original.body.reason = 'Changed'; first.unmount()
  const second = renderHook(() => useHardwareCommand(context))
  act(() => { second.result.current.submit(intent()); second.result.current.replay() })
  await waitFor(() => expect(second.result.current.journal?.result).toEqual(done))
  expect(execute).toHaveBeenCalledTimes(2); expect(execute.mock.calls[1].slice(1)).toEqual([intent(), key])
  act(() => second.result.current.replay()); expect(execute).toHaveBeenCalledTimes(2)
})
it('blocks another context, uses fresh CSRF and retains forbidden recovery', async () => {
  const execute = vi.spyOn(hardwareApi, 'execute').mockRejectedValueOnce(new HardwareApiError('NETWORK', true)).mockRejectedValueOnce(new HardwareApiError('FORBIDDEN', false, 403)).mockResolvedValue(done)
  const { result, rerender } = renderHook(({ c }) => useHardwareCommand(c), { initialProps: { c: context } })
  act(() => result.current.submit(intent())); await waitFor(() => expect(result.current.error).toBe('NETWORK'))
  const saved = sessionStorage.getItem(hardwareJournalKey)
  rerender({ c: { ...context, activeBranchId: ids.variant } }); act(() => result.current.replay()); expect(execute).toHaveBeenCalledTimes(1)
  rerender({ c: { ...context, csrfToken: 'fresh', authorizationEpoch: 2 } }); act(() => result.current.replay())
  await waitFor(() => expect(result.current.error).toBe('FORBIDDEN')); expect(sessionStorage.getItem(hardwareJournalKey)).toBe(saved)
  act(() => result.current.acknowledge()); expect(result.current.journal).not.toBeNull()
  act(() => result.current.replay()); await waitFor(() => expect(result.current.journal?.result).toEqual(done))
  expect(execute.mock.calls[2][0].csrfToken).toBe('fresh')
})
it('fails closed before fetch when storage cannot save', () => {
  const execute = vi.spyOn(hardwareApi, 'execute'); vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw Error('quota') })
  const { result } = renderHook(() => useHardwareCommand(context)); act(() => result.current.submit(intent()))
  expect(result.current.blocked).toBe(true); expect(execute).not.toHaveBeenCalled()
})
it('releases only an initial definite rejection', async () => {
  vi.spyOn(hardwareApi, 'execute').mockRejectedValue(new HardwareApiError('DEVICE_WITHDRAWN', false, 409))
  const { result } = renderHook(() => useHardwareCommand(context)); act(() => result.current.submit(intent()))
  await waitFor(() => expect(result.current.error).toBe('DEVICE_WITHDRAWN')); expect(result.current.journal).toBeNull()
})
it('blocks corrupt stored state', () => {
  sessionStorage.setItem(hardwareJournalKey, '{'); const execute = vi.spyOn(hardwareApi, 'execute')
  const { result } = renderHook(() => useHardwareCommand(context)); act(() => result.current.submit(intent()))
  expect(result.current.blocked).toBe(true); expect(execute).not.toHaveBeenCalled()
})
