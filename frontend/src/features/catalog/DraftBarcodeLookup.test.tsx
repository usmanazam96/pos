import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { DraftBarcodeLookup } from './DraftBarcodeLookup'

const id = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1, csrfToken: 'csrf' } as BrowserContext
const record = { assignment: { id, variantId: id, unitId: id, symbology: 'UPC_A' as const,
  rawValue: '036000291452', canonicalGtin14: '00036000291452', baseFactor: '6.25', status: 'DRAFT' as const },
  productId: id, productSku: 'RICE-01', productNames: { en: 'Rice', ur: 'چاول' },
  productStatus: 'DRAFT' as const, productVersion: 2, variantSku: 'RICE-PACK', variantStatus: 'DRAFT' as const }
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount(online = true) {
  return render(<QueryClientProvider client={new QueryClient()}><DraftBarcodeLookup context={context} online={online} /></QueryClientProvider>)
}
function lookup(value = '0036000291452') {
  fireEvent.change(screen.getByLabelText('Lookup barcode digits'), { target: { value } })
  fireEvent.submit(screen.getByRole('button', { name: 'Find assignment' }).closest('form')!)
}

describe('DraftBarcodeLookup', () => {
  it.each(['DRAFT', 'RETIRED'] as const)('opens the exact resolved variant for inspection from a %s assignment', async status => {
    vi.spyOn(catalogApi, 'lookupDraftBarcode').mockResolvedValue({ ...record, assignment: { ...record.assignment, status } })
    const open = vi.fn()
    render(<QueryClientProvider client={new QueryClient()}><DraftBarcodeLookup context={context} online onOpenVariant={open} /></QueryClientProvider>)
    lookup()
    fireEvent.click(await screen.findByRole('button', { name: 'Open variant setup from barcode' }))
    expect(open).toHaveBeenCalledExactlyOnceWith(id)
  })

  it('disables navigation during a pending command and removes it when a result becomes unverified', async () => {
    vi.spyOn(catalogApi, 'lookupDraftBarcode').mockResolvedValue(record)
    const open = vi.fn(); const client = new QueryClient()
    const view = render(<QueryClientProvider client={client}><DraftBarcodeLookup context={context} online onOpenVariant={open} navigationDisabled /></QueryClientProvider>)
    lookup()
    const button = await screen.findByRole('button', { name: 'Open variant setup from barcode' })
    expect(button).toBeDisabled(); fireEvent.click(button); expect(open).not.toHaveBeenCalled()
    view.rerender(<QueryClientProvider client={client}><DraftBarcodeLookup context={context} online={false} onOpenVariant={open} /></QueryClientProvider>)
    expect(screen.queryByRole('button', { name: 'Open variant setup from barcode' })).not.toBeInTheDocument()
  })

  it('shows server identity and captured decimal strings with bilingual name direction', async () => {
    const read = vi.spyOn(catalogApi, 'lookupDraftBarcode').mockResolvedValue(record)
    mount()
    expect(read).not.toHaveBeenCalled()
    lookup()
    const result = await screen.findByRole('article', { name: 'Assigned barcode record' })
    expect(result).toHaveTextContent('RICE-01')
    expect(result).toHaveTextContent('RICE-PACK')
    expect(result).toHaveTextContent('6.25')
    expect(screen.getByText('Rice')).toHaveAttribute('lang', 'en')
    expect(screen.getByText('چاول')).toHaveAttribute('dir', 'rtl')
    expect(read).toHaveBeenCalledWith({ rawValue: '0036000291452', symbology: 'EAN_13' }, context, expect.any(AbortSignal))
  })

  it('marks retired assignments as reserved', async () => {
    vi.spyOn(catalogApi, 'lookupDraftBarcode').mockResolvedValue({ ...record, assignment: { ...record.assignment, status: 'RETIRED' } })
    mount()
    lookup()
    expect(await screen.findByRole('article')).toHaveTextContent('This assignment is retired. Its code remains reserved')
  })

  it('validates exact input before sending a lookup', async () => {
    const read = vi.spyOn(catalogApi, 'lookupDraftBarcode')
    mount()
    lookup(' 0036000291452')
    await screen.findByRole('alert')
    expect(screen.getByLabelText('Lookup barcode digits')).toHaveAttribute('aria-describedby', 'barcode-lookup-error')
    expect(read).not.toHaveBeenCalled()
  })

  it('clears old results on a new lookup and sanitizes not-found and denied responses', async () => {
    vi.spyOn(catalogApi, 'lookupDraftBarcode').mockResolvedValueOnce(record)
      .mockRejectedValueOnce(new CatalogApiError(404, 'NOT_FOUND'))
      .mockRejectedValueOnce(new CatalogApiError(403, 'FORBIDDEN'))
    mount()
    lookup()
    await screen.findByRole('article')
    lookup('4006381333931')
    expect(screen.queryByRole('article')).not.toBeInTheDocument()
    expect(await screen.findByRole('alert')).toHaveTextContent('No assignment was found in the current business.')
    fireEvent.submit(screen.getByRole('button', { name: 'Find assignment' }).closest('form')!)
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Check your access and connection'))
    expect(screen.queryByText('Rice')).not.toBeInTheDocument()
  })

  it('aborts a superseded lookup and hides its late result', async () => {
    let finish!: (value: typeof record) => void
    const read = vi.spyOn(catalogApi, 'lookupDraftBarcode').mockImplementation(() => new Promise(resolve => { finish = resolve }))
    mount()
    lookup()
    await waitFor(() => expect(read).toHaveBeenCalledTimes(1))
    fireEvent.change(screen.getByLabelText('Lookup barcode digits'), { target: { value: '4006381333931' } })
    expect(read.mock.calls[0][2]!.aborted).toBe(true)
    finish(record)
    await waitFor(() => expect(screen.queryByRole('article')).not.toBeInTheDocument())
  })

  it('disables lookups offline', () => {
    const read = vi.spyOn(catalogApi, 'lookupDraftBarcode')
    mount(false)
    expect(screen.getByRole('button', { name: 'Find assignment' })).toBeDisabled()
    expect(read).not.toHaveBeenCalled()
  })
})
