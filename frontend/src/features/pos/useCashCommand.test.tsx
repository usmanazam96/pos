import { act, cleanup, renderHook, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { CashApiError, CashIntent, cashApi } from '../../api/cash'
import { context, ids } from '../inventory/inventoryFixtures.test-support'
import { cashJournalKey, useCashCommand } from './useCashCommand'

const intent = (): CashIntent => ({ operation: 'post', source: ids.source, body: { preparationDigest: 'a'.repeat(64), reason: 'Checked cash' } })
const posted = { id: ids.posting, status: 'POSTED' as const, version: 0 as const }
beforeEach(() => sessionStorage.clear())
afterEach(() => { cleanup(); vi.restoreAllMocks(); sessionStorage.clear() })
describe('durable cash command', () => {
  it('saves before sending, blocks double clicks and recovers identical key/body after remount', async () => {
    const execute = vi.spyOn(cashApi, 'execute').mockImplementationOnce(async () => {
      expect(JSON.parse(sessionStorage.getItem(cashJournalKey)!).intent).toEqual(intent())
      throw new CashApiError('NETWORK', true)
    }).mockResolvedValueOnce(posted)
    const first = renderHook(() => useCashCommand(context))
    const original = intent()
    act(() => { first.result.current.submit(original); first.result.current.submit(intent()) })
    await waitFor(() => expect(first.result.current.error).toBe('NETWORK'))
    const key = first.result.current.journal!.key
    original.body.reason = 'Changed'
    first.unmount()
    const second = renderHook(() => useCashCommand(context))
    act(() => { second.result.current.submit(intent()); second.result.current.replay() })
    await waitFor(() => expect(second.result.current.journal?.result).toEqual(posted))
    expect(execute).toHaveBeenCalledTimes(2)
    expect(execute.mock.calls[1][1]).toEqual(intent())
    expect(execute.mock.calls[1][2]).toBe(key)
    expect(JSON.parse(sessionStorage.getItem(cashJournalKey)!).result).toEqual(posted)
  })
  it('retains an unknown result when recovery becomes forbidden', async () => {
    vi.spyOn(cashApi, 'execute').mockRejectedValueOnce(new CashApiError('NETWORK', true)).mockRejectedValueOnce(new CashApiError('FORBIDDEN', false, 403))
    const { result } = renderHook(() => useCashCommand(context))
    act(() => result.current.submit(intent()))
    await waitFor(() => expect(result.current.error).toBe('NETWORK'))
    const saved = sessionStorage.getItem(cashJournalKey)
    act(() => result.current.replay())
    await waitFor(() => expect(result.current.error).toBe('FORBIDDEN'))
    expect(sessionStorage.getItem(cashJournalKey)).toBe(saved)
    act(() => result.current.acknowledge())
    expect(result.current.journal).not.toBeNull()
  })
  it('blocks another branch and resumes with fresh CSRF after authorization epoch changes', async () => {
    const execute = vi.spyOn(cashApi, 'execute').mockRejectedValueOnce(new CashApiError('NETWORK', true)).mockResolvedValueOnce(posted)
    const { result, rerender } = renderHook(({ value }) => useCashCommand(value), { initialProps: { value: context } })
    act(() => result.current.submit(intent()))
    await waitFor(() => expect(result.current.error).toBe('NETWORK'))
    rerender({ value: { ...context, activeBranchId: ids.location } })
    act(() => { result.current.replay(); result.current.submit(intent()); result.current.acknowledge() })
    expect(result.current.matches).toBe(false); expect(execute).toHaveBeenCalledTimes(1)
    rerender({ value: { ...context, csrfToken: 'fresh', authorizationEpoch: 2 } })
    act(() => result.current.replay())
    await waitFor(() => expect(result.current.journal?.result).toEqual(posted))
    expect(execute.mock.calls[1][0].csrfToken).toBe('fresh')
  })
  it('keeps a late successful result for its original owner after context changes', async () => {
    let finish!: (value: typeof posted) => void
    vi.spyOn(cashApi, 'execute').mockReturnValue(new Promise(resolve => { finish = resolve }))
    const { result, rerender } = renderHook(({ value }) => useCashCommand(value), { initialProps: { value: context } })
    act(() => result.current.submit(intent()))
    rerender({ value: { ...context, userId: ids.proposer } })
    await act(async () => finish(posted))
    expect(result.current.matches).toBe(false)
    expect(JSON.parse(sessionStorage.getItem(cashJournalKey)!).result).toEqual(posted)
  })
  it('releases a first definite rejection for correction', async () => {
    vi.spyOn(cashApi, 'execute').mockRejectedValue(new CashApiError('CASH_PREPARATION_STALE', false, 409))
    const { result } = renderHook(() => useCashCommand(context))
    act(() => result.current.submit(intent()))
    await waitFor(() => expect(result.current.error).toBe('CASH_PREPARATION_STALE'))
    expect(result.current.journal).toBeNull(); expect(sessionStorage.getItem(cashJournalKey)).toBeNull()
  })
  it.each(['invalid JSON', '{"scope":"missing identity"}'])('fails closed on invalid stored state: %s', raw => {
    sessionStorage.setItem(cashJournalKey, raw)
    const execute = vi.spyOn(cashApi, 'execute')
    const { result } = renderHook(() => useCashCommand(context))
    act(() => result.current.submit(intent()))
    expect(result.current.blocked).toBe(true); expect(execute).not.toHaveBeenCalled()
  })
  it('does not send when journal persistence is unavailable', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw Error('quota') })
    const execute = vi.spyOn(cashApi, 'execute')
    const { result } = renderHook(() => useCashCommand(context))
    act(() => result.current.submit(intent()))
    expect(result.current.blocked).toBe(true); expect(execute).not.toHaveBeenCalled()
  })
  it('retains acknowledged success on reload and never replays it', async () => {
    const execute = vi.spyOn(cashApi, 'execute').mockResolvedValue(posted)
    const first = renderHook(() => useCashCommand(context))
    act(() => first.result.current.submit(intent()))
    await waitFor(() => expect(first.result.current.journal?.result).toEqual(posted))
    first.unmount()
    const second = renderHook(() => useCashCommand(context))
    act(() => { second.result.current.replay(); second.result.current.submit(intent()) })
    expect(execute).toHaveBeenCalledTimes(1)
    act(() => second.result.current.acknowledge())
    expect(second.result.current.journal).toBeNull()
  })
})
