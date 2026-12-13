import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { VariantSetupReview } from './VariantSetupReview'

const id = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const other = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1 } as BrowserContext
const codes = ['CATALOG_REFERENCES', 'BASE_UNIT', 'UNIT_MAPPINGS', 'SALE_UNITS', 'PURCHASE_UNITS',
  'TRACKING_POLICY', 'TRACKING_MAPPING_COMPATIBILITY', 'TRADING_READINESS'] as const
const report: Awaited<ReturnType<typeof catalogApi.reviewVariantSetup>> = {
  variantId: id, productId: other, version: 2, asOf: '2026-12-04T10:00:00Z', scope: 'DRAFT_CONFIGURATION_ONLY', activationAvailable: false,
  checks: codes.map(code => ({ code, status: code === 'TRADING_READINESS' ? 'NOT_ASSESSED' : 'CONFIGURED', issueCode: null })),
}
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount() {
  return render(<QueryClientProvider client={new QueryClient()}><VariantSetupReview context={context} variantId={id} /></QueryClientProvider>)
}

describe('VariantSetupReview', () => {
  it('summarizes all outcomes and filters configured checks without hiding unassessed trading readiness', async () => {
    vi.spyOn(catalogApi, 'reviewVariantSetup').mockResolvedValue({ ...report, checks: report.checks.map(check =>
      check.code === 'UNIT_MAPPINGS' ? { ...check, status: 'NOT_CONFIGURED' } :
      check.code === 'TRACKING_POLICY' ? { ...check, status: 'NEEDS_REVIEW', issueCode: 'INVALID_TRACKING_POLICY' } : check) })
    mount()
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    await screen.findByRole('table')
    const summary = screen.getByLabelText('Saved configuration summary')
    expect(within(summary).getByText('Configured').nextElementSibling).toHaveTextContent('5')
    fireEvent.click(screen.getByRole('checkbox', { name: 'Show only checks needing setup, review or assessment' }))
    const rows = within(screen.getByRole('table')).getAllByRole('row')
    expect(rows).toHaveLength(4)
    expect(screen.getByRole('row', { name: /Trading readiness/ })).toHaveTextContent('Trading assessment is not available')
    expect(screen.queryByRole('row', { name: /Base unit/ })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('checkbox'))
    expect(within(screen.getByRole('table')).getAllByRole('row')).toHaveLength(9)
  })

  it('offers navigation only for supplied destinations and unfinished configuration', async () => {
    vi.spyOn(catalogApi, 'reviewVariantSetup').mockResolvedValue({ ...report, checks: report.checks.map(check =>
      check.code === 'UNIT_MAPPINGS' || check.code === 'TRACKING_POLICY' ? { ...check, status: 'NOT_CONFIGURED' } : check) })
    const navigate = vi.fn()
    render(<QueryClientProvider client={new QueryClient()}><VariantSetupReview context={context} variantId={id}
      destinations={{ units: navigate }} /></QueryClientProvider>)
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Go to unit mappings' }))
    expect(navigate).toHaveBeenCalledOnce()
    expect(screen.queryByRole('button', { name: 'Go to tracking settings' })).not.toBeInTheDocument()
    expect(screen.getByRole('row', { name: /Tracking policy Not configured/ })).toHaveTextContent('Review or save an explicit tracking policy')
  })

  it('reads only when opened and keeps configured checks separate from trading readiness', async () => {
    const read = vi.spyOn(catalogApi, 'reviewVariantSetup').mockResolvedValue(report)
    mount()
    expect(read).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    const table = await screen.findByRole('table', { name: 'Variant setup review' })
    expect(within(table).getAllByRole('row')).toHaveLength(9)
    expect(within(table).getByRole('row', { name: /Trading readiness/ })).toHaveTextContent('Not assessed')
    expect(screen.getByText(/Activation is not available/)).toBeInTheDocument()
    expect(read).toHaveBeenCalledWith(id, context, expect.any(AbortSignal))
  })

  it('explains current unit problems without exposing raw error codes as interface copy', async () => {
    vi.spyOn(catalogApi, 'reviewVariantSetup').mockResolvedValue({ ...report,
      checks: report.checks.map(check => check.code === 'BASE_UNIT'
        ? { ...check, status: 'NEEDS_REVIEW', issueCode: 'INACTIVE_UNIT' } : check) })
    mount()
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    await screen.findByRole('table')
    expect(screen.getByRole('row', { name: /Base unit Needs review/ })).toHaveTextContent('The base unit or a mapped unit is inactive.')
  })

  it('hides prior results during a failed refresh and offers an explicit read retry', async () => {
    const read = vi.spyOn(catalogApi, 'reviewVariantSetup').mockResolvedValueOnce(report)
      .mockRejectedValueOnce(new CatalogApiError(403, 'FORBIDDEN')).mockResolvedValueOnce(report)
    mount()
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    await screen.findByRole('table')
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    await screen.findByRole('alert')
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Saved configuration summary')).not.toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(read).toHaveBeenCalledTimes(2)
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    await screen.findByRole('table')
    expect(read).toHaveBeenCalledTimes(3)
  })

  it('aborts the old read on variant changes and never displays a late previous review', async () => {
    let finish!: (value: typeof report) => void
    const read = vi.spyOn(catalogApi, 'reviewVariantSetup')
      .mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
      .mockRejectedValueOnce(new CatalogApiError(404, 'NOT_FOUND'))
    const client = new QueryClient()
    const view = render(<QueryClientProvider client={client}><VariantSetupReview context={context} variantId={id} /></QueryClientProvider>)
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    await waitFor(() => expect(read).toHaveBeenCalledTimes(1))
    const signal = read.mock.calls[0][2]!
    view.rerender(<QueryClientProvider client={client}><VariantSetupReview context={context} variantId={other} /></QueryClientProvider>)
    await screen.findByRole('alert')
    expect(signal.aborted).toBe(true)
    finish(report)
    await waitFor(() => expect(screen.queryByRole('table')).not.toBeInTheDocument())
  })

  it('hides a completed report and disables refresh when offline', async () => {
    vi.spyOn(catalogApi, 'reviewVariantSetup').mockResolvedValue(report)
    mount()
    fireEvent.click(screen.getByRole('button', { name: 'Review saved setup' }))
    await screen.findByRole('table')
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
    fireEvent(window, new Event('offline'))
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Saved configuration summary')).not.toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Review saved setup' })).toBeDisabled()
  })
})
