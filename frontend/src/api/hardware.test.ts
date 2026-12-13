import { afterEach, describe, expect, it, vi } from 'vitest'
import { hardwareApi, HardwareApiError } from './hardware'
import { context, ids, json } from '../features/inventory/inventoryFixtures.test-support'
import { artifact, device, handed, queued } from '../features/hardware/hardwareFixtures.test-support'
afterEach(() => vi.restoreAllMocks())
describe('hardware transport and source pins', () => {
  it('creates only declared device fields without a fabricated parent revision', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: device.id, version: 0, status: 'REGISTERED', copyNumber: null }))
    const body = { registerId: ids.unit, kind: 'RECEIPT_PRINTER' as const, code: 'P1', name: 'Printer', model: 'Manual', reason: 'Checked' }
    await hardwareApi.execute(context, { operation: 'register', body }, ids.approval)
    expect(f.mock.calls[0][0]).toBe('/api/v1/hardware/devices'); expect(f.mock.calls[0][1]?.body).toBe(JSON.stringify(body))
    expect(f.mock.calls[0][1]?.headers).not.toHaveProperty('If-Match')
  })
  it('sends original key/revision/body with fresh CSRF and no tenant selectors', async () => {
    const fetcher = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: ids.source, version: 1, status: 'DELIVERY_UNCERTAIN', copyNumber: 0 }))
    await hardwareApi.execute(context, { operation: 'handoff', source: ids.source, version: 0, body: { reason: 'Checked' } }, ids.approval)
    expect(fetcher).toHaveBeenCalledWith(`/api/v1/hardware/print-jobs/${ids.source}/handoff`, expect.objectContaining({ method: 'POST', credentials: 'same-origin', cache: 'no-store', headers: expect.objectContaining({ 'Idempotency-Key': ids.approval, 'If-Match': '"0"', 'X-CSRF-Token': context.csrfToken }), body: '{"reason":"Checked"}' }))
  })
  it.each([500, 408, 429])('retains uncertain command for HTTP %s', async status => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'UNAVAILABLE' }, status))
    await expect(hardwareApi.execute(context, { operation: 'withdraw', source: device.id, version: 0, body: { reason: 'Checked' } }, ids.approval)).rejects.toMatchObject({ uncertain: true, status })
  })
  it('treats malformed success as unknown, definite refusal as correctable', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ id: ids.source, version: 0, status: 'QUEUED', copyNumber: 0 })).mockResolvedValueOnce(json({ code: 'DEVICE_WITHDRAWN' }, 409))
    const intent = { operation: 'handoff' as const, source: ids.source, version: 0 as const, body: { reason: 'Checked' } }
    await expect(hardwareApi.execute(context, intent, ids.approval)).rejects.toMatchObject({ uncertain: true })
    await expect(hardwareApi.execute(context, intent, ids.approval)).rejects.toMatchObject({ uncertain: false, code: 'DEVICE_WITHDRAWN' }); expect(f).toHaveBeenCalledTimes(2)
  })
  it.each([{ ...device, branchId: ids.variant }, { ...device, registerId: ids.variant }, { ...device, transport: 'HID_KEYBOARD' }])('rejects mismatched device rows', async row => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([row]))
    await expect(hardwareApi.devices(context, ids.unit)).rejects.toBeInstanceOf(HardwareApiError)
  })
  it('distinguishes notRequested from failed/invalid discovery', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ invoiceId: ids.posting, receiptVersion: 0, state: 'notRequested', jobs: [] })).mockResolvedValueOnce(json({ invoiceId: ids.posting, receiptVersion: 0, state: 'notRequested', jobs: [queued] }))
    expect((await hardwareApi.discover(context, ids.posting)).state).toBe('notRequested')
    await expect(hardwareApi.discover(context, ids.posting)).rejects.toBeInstanceOf(HardwareApiError)
  })
  it.each([{ ...artifact, copyLabel: 'COPY 1' }, { ...artifact, receiptDigest: 'a'.repeat(64) }, { ...artifact, receipt: { ...artifact.receipt, invoiceId: ids.variant } }, { ...artifact, receipt: { ...artifact.receipt, gross: 12.35 } }])('rejects changed frozen artifact pins or numeric money', async value => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(value))
    await expect(hardwareApi.artifact(context, handed)).rejects.toBeInstanceOf(HardwareApiError)
  })
  it('returns exact frozen strings on read without issuing a command', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(artifact))
    expect((await hardwareApi.artifact(context, handed)).receipt.unitPrice).toBe('12.34567890')
    expect(f.mock.calls[0][1]?.method).toBe('GET'); expect(f.mock.calls[0][1]?.body).toBeUndefined()
  })
})
