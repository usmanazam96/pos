import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { DraftBarcodeAssignments } from './DraftBarcodeAssignments'
import { useCatalogCommands } from './useCatalogCommands'

const variant = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const product = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const unit = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1, csrfToken: 'csrf' } as BrowserContext
function Harness({ canManage = true }: { canManage?: boolean }) {
  const commands = useCatalogCommands(context)
  return <><DraftBarcodeAssignments context={context} canManage={canManage} online commands={commands} />
    {commands.pending && <button onClick={commands.replay}>Retry same assignment</button>}
    {commands.stale && <p>Stale revision</p>}
  </>
}
function mount(canManage = true) {
  return render(<QueryClientProvider client={new QueryClient()}><Harness canManage={canManage} /></QueryClientProvider>)
}
const list = { variantId: variant, productId: product, version: 1, items: [] }
const barcode = { id: '137ba3d4-a9e2-4dab-8814-fbdd575e137a', variantId: variant, unitId: unit,
  rawValue: '6291041500213', canonicalGtin14: '06291041500213', symbology: 'EAN_13', baseFactor: '1', status: 'DRAFT' }
async function openPopulated() {
  fireEvent.change(screen.getByLabelText('Assignment variant ID'), { target: { value: variant } })
  fireEvent.click(screen.getByRole('button', { name: 'Open barcode assignments' }))
  await screen.findByText('6291041500213')
}
const response = (body: unknown, etag = '"1"', status = 200) => new Response(JSON.stringify(body),
  { status, headers: { 'Content-Type': 'application/json', ETag: etag } })
async function open() {
  fireEvent.change(screen.getByLabelText('Assignment variant ID'), { target: { value: variant } })
  fireEvent.click(screen.getByRole('button', { name: 'Open barcode assignments' }))
  await screen.findByText('No draft barcodes assigned.')
}
function submit() {
  fireEvent.change(screen.getByLabelText('Assignment unit ID'), { target: { value: unit } })
  fireEvent.change(screen.getByLabelText('Barcode digits'), { target: { value: '6291041500213' } })
  fireEvent.change(screen.getByLabelText('Assignment reason'), { target: { value: 'Manufacturer label' } })
  fireEvent.submit(screen.getByRole('button', { name: 'Save draft barcode assignment' }).closest('form')!)
}
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('DraftBarcodeAssignments', () => {
  it('selects a saved unit without changing barcode text, reason or the reviewed assignment ETag', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = new URL(String(input)).pathname
      if (path.endsWith('/pack-hierarchy')) return response({ variantId: variant, productId: product, version: 9,
        units: [{ unitId: unit, code: 'PACK-6', baseFactor: '6', active: true, historicalUsed: false }], edges: [] })
      if (init?.method === 'POST') return response({ id: product, version: 2, status: 'DRAFT' })
      return response(list)
    })
    mount()
    fireEvent.change(screen.getByLabelText('Assignment variant ID'), { target: { value: variant } })
    fireEvent.click(screen.getByRole('button', { name: 'Open barcode assignments' }))
    await screen.findByText('No draft barcodes assigned.')
    fireEvent.change(screen.getByLabelText('Barcode digits'), { target: { value: '6291041500213' } })
    fireEvent.change(screen.getByLabelText('Assignment reason'), { target: { value: 'Existing typed reason' } })
    fireEvent.click(screen.getByRole('button', { name: 'Choose barcode unit from saved setup' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Use this barcode unit' }))
    expect(screen.getByLabelText('Assignment unit ID')).toHaveValue(unit)
    expect(screen.getByLabelText('Assignment unit ID')).toHaveFocus()
    expect(screen.getByLabelText('Barcode digits')).toHaveValue('6291041500213')
    expect(screen.getByLabelText('Assignment reason')).toHaveValue('Existing typed reason')
    fireEvent.click(screen.getByRole('button', { name: 'Save draft barcode assignment' }))
    await waitFor(() => expect(fetch.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(true))
    const write = fetch.mock.calls.find(([, init]) => init?.method === 'POST')![1]!
    expect(new Headers(write.headers).get('If-Match')).toBe('"1"')
    expect(JSON.parse(String(write.body))).toEqual({ unitId: unit, rawValue: '6291041500213', symbology: 'EAN_13', reason: 'Existing typed reason' })
  })

  it('retires with a reason and preserves the same payload, key and ETag after a lost response', async () => {
    let retired = false
    const writes: { url: string; init: RequestInit }[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      if (init?.method === 'POST') {
        writes.push({ url: String(input), init })
        if (writes.length === 1) throw new TypeError('response lost')
        retired = true
        return response({ id: product, version: 3, status: 'DRAFT' }, '"3"')
      }
      return response({ ...list, version: retired ? 3 : 2, items: [{ ...barcode, status: retired ? 'RETIRED' : 'DRAFT' }] }, retired ? '"3"' : '"2"')
    })
    mount()
    await openPopulated()
    fireEvent.click(screen.getByRole('button', { name: 'Retire draft assignment' }))
    fireEvent.change(screen.getByLabelText('Retirement reason'), { target: { value: 'Wrong label' } })
    fireEvent.submit(screen.getByRole('button', { name: 'Confirm retirement' }).closest('form')!)
    fireEvent.click(await screen.findByRole('button', { name: 'Retry same assignment' }))
    await screen.findByText('Draft assignment retired. Its code remains reserved.')
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Retire draft assignment' })).not.toBeInTheDocument())
    expect(writes).toHaveLength(2)
    expect(writes[0].url).toContain(`/barcodes/${barcode.id}/retire`)
    expect(writes[0].init.body).toBe('{"reason":"Wrong label"}')
    expect(writes[0].init.body).toBe(writes[1].init.body)
    const first = new Headers(writes[0].init.headers)
    expect(first.get('If-Match')).toBe('"2"')
    expect(first.get('Idempotency-Key')).toBe(new Headers(writes[1].init.headers).get('Idempotency-Key'))
  })

  it('requires a retirement reason and allows cancellation without posting', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...list, items: [barcode] }))
    mount()
    await openPopulated()
    fireEvent.click(screen.getByRole('button', { name: 'Retire draft assignment' }))
    fireEvent.submit(screen.getByRole('button', { name: 'Confirm retirement' }).closest('form')!)
    await screen.findByRole('alert')
    expect(screen.getByLabelText('Retirement reason')).toHaveAttribute('aria-describedby', 'retire-reason-error')
    fireEvent.click(screen.getByRole('button', { name: 'Cancel retirement' }))
    expect(screen.queryByLabelText('Retirement reason')).not.toBeInTheDocument()
    expect(fetch.mock.calls.every(([, init]) => init?.method !== 'POST')).toBe(true)
  })

  it('does not expose retirement to readers without management access', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...list, items: [barcode] }))
    mount(false)
    await openPopulated()
    expect(screen.queryByRole('button', { name: 'Retire draft assignment' })).not.toBeInTheDocument()
  })

  it('saves with a reviewed parent ETag and replays an unknown result using the original identity', async () => {
    const writes: RequestInit[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_, init) => {
      if (init?.method === 'POST') {
        writes.push(init)
        if (writes.length === 1) throw new TypeError('response lost')
        return response({ id: product, version: 2, status: 'DRAFT' }, '"2"')
      }
      return response(list)
    })
    mount()
    await open()
    submit()
    fireEvent.click(await screen.findByRole('button', { name: 'Retry same assignment' }))
    await screen.findByText('Draft assignment accepted.')
    expect(writes).toHaveLength(2)
    expect(writes[0].body).toBe(writes[1].body)
    const first = new Headers(writes[0].headers)
    expect(first.get('If-Match')).toBe('"1"')
    expect(first.get('X-CSRF-Token')).toBe('csrf')
    expect(first.get('Idempotency-Key')).toBe(new Headers(writes[1].headers).get('Idempotency-Key'))
    expect(first.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/i)
  })

  it('allows readers to inspect without exposing assignment controls', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(list))
    mount(false)
    await open()
    expect(screen.queryByRole('button', { name: 'Save draft barcode assignment' })).not.toBeInTheDocument()
    expect(fetch).toHaveBeenCalledTimes(1)
  })

  it('preserves entered values on a stale precondition until an explicit reviewed reload', async () => {
    let version = 1
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_, init) => {
      if (init?.method === 'POST') { version = 2; return response({ code: 'VERSION_CONFLICT' }, '"2"', 412) }
      return response({ ...list, version }, `"${version}"`)
    })
    mount()
    await open()
    submit()
    await screen.findByText('Stale revision')
    expect(screen.getByLabelText('Barcode digits')).toHaveValue('6291041500213')
    fireEvent.click(screen.getByRole('button', { name: 'Reload and review assignments' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Reload and review assignments' })).not.toBeDisabled())
    expect(screen.getByLabelText('Assignment reason')).toHaveValue('Manufacturer label')
  })
  it.each(['ACTIVE', 'INACTIVE'])('inspects %s assignments without offering the draft retirement action', async status => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...list, items: [{ ...barcode, status }] }))
    mount()
    await openPopulated()
    expect(screen.getByText(new RegExp(status))).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Retire draft assignment' })).not.toBeInTheDocument()
  })

})
