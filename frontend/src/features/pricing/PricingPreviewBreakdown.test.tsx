import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { pricingApi, SavedEvaluation } from '../../api/pricing'
import { PricingPreviewBreakdown } from './PricingPreviewBreakdown'
import { BrowserContext } from '../../api/browserSession'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'

const id = '33333333-4444-4555-8666-777777777777'
const other = '44444444-5555-4666-8777-888888888888'
export const snapshot: SavedEvaluation = { id, sourceType: 'RETAIL_SIMULATION', sourceId: other, sourceVersion: 0,
  basis: 'RETAIL_SIMULATION', branchId: other, businessTime: '2026-12-07T00:00:00Z', createdAt: '2026-12-07T00:00:00Z',
  expiresAt: '2026-12-07T00:05:00Z', digest: 'a'.repeat(64), ruleRevisionIds: [],
  prices: [{ lineId: id, priceId: other, priceVersion: 0, unitPrice: '10.00000000', taxInclusive: false,
    priceValidUntil: null, mappingId: id, mappingVersion: 3 }],
  evaluation: { businessTime: '2026-12-07T00:00:00Z', subtotal: '20.00', discountTotal: '1.25', discountedSubtotal: '18.75',
    lines: [{ lineId: id, variantId: other, quantity: '2.000000', unitPrice: '10.00000000', grossAmount: '20.00',
      ruleDiscounts: { [id]: '1.25' }, discountAmount: '1.25', discountedSubtotal: '18.75' }] }, authority: 'ADVISORY_ONLY_NO_TAX_OR_CHECKOUT_AUTHORITY' }
afterEach(() => { cleanup(); vi.restoreAllMocks() })

it('inspects a captured price through an independent read without replacing snapshot amounts or creating commands', async () => {
  const read = vi.spyOn(pricingApi, 'schedule').mockResolvedValue({ id: other, variantId: other, unitId: id, branchId: null,
    version: 9, unitPrice: '999.00000000', taxInclusive: true, validFrom: snapshot.businessTime, validUntil: null, createdAt: snapshot.createdAt })
  const create = vi.spyOn(pricingApi, 'createSchedule')
  render(<QueryClientProvider client={new QueryClient()}><PricingPreviewBreakdown preview={snapshot}
    scheduleContext={{ userId: id, businessId: other, activeBranchId: other, authorizationEpoch: 1 } as BrowserContext} /></QueryClientProvider>)
  expect(read).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: `Review line ${id}` }))
  fireEvent.click(screen.getByRole('button', { name: `Inspect captured price schedule ${other}` }))
  expect(await screen.findByRole('article', { name: 'Saved price schedule details' })).toHaveTextContent('999.00000000')
  expect(screen.getByRole('table', { name: 'Recorded preview line breakdown' })).toHaveTextContent('10.00000000')
  expect(screen.getByLabelText('Saved price schedule ID')).toHaveFocus()
  expect(read).toHaveBeenCalledWith(other, expect.any(AbortSignal)); expect(create).not.toHaveBeenCalled()
})

it('searches and pages recorded lines locally without implying filtered totals', () => {
  const fetch = vi.spyOn(globalThis, 'fetch')
  const lines = Array.from({ length: 21 }, (_, index) => ({ ...snapshot.evaluation.lines[0],
    lineId: `${String(index).padStart(8, '0')}-4444-4555-8666-777777777777` }))
  render(<PricingPreviewBreakdown preview={{ ...snapshot, evaluation: { ...snapshot.evaluation, lines } }} />)
  expect(screen.getAllByRole('button', { name: /Review line/ })).toHaveLength(20)
  fireEvent.click(screen.getByRole('button', { name: `Review line ${lines[0].lineId}` }))
  fireEvent.click(screen.getByRole('button', { name: 'Next recorded lines' }))
  expect(screen.getAllByRole('button', { name: /Review line/ })).toHaveLength(1)
  expect(screen.queryByRole('button', { name: /Close line/ })).not.toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Find recorded lines by variant or line ID'), { target: { value: '00000000' } })
  expect(screen.getByText('Recorded lines page 1')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: `Review line ${lines[0].lineId}` })).toBeInTheDocument()
  expect(screen.getByText(/Snapshot totals include all recorded lines/)).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Find recorded lines by variant or line ID'), { target: { value: 'no match' } })
  expect(screen.getByText('No recorded lines match this search.')).toBeInTheDocument()
  expect(fetch).not.toHaveBeenCalled()
})

it('reviews captured rule revisions with bounded paging, ID search and no current-rule reads', () => {
  const fetch = vi.spyOn(globalThis, 'fetch')
  const rules = Array.from({ length: 21 }, (_, index) => ({ id: `${String(index).padStart(8, '0')}-4444-4555-8666-777777777777`, revision: index }))
  render(<PricingPreviewBreakdown preview={{ ...snapshot, ruleRevisionIds: rules }} />)
  expect(screen.queryByRole('table', { name: 'Captured rule revisions' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Captured rule revisions' }))
  expect(within(screen.getByRole('table', { name: 'Captured rule revisions' })).getAllByRole('row')).toHaveLength(21)
  expect(within(screen.getByRole('table', { name: 'Captured rule revisions' })).getByText('0')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Next captured rules' }))
  expect(within(screen.getByRole('table', { name: 'Captured rule revisions' })).getAllByRole('row')).toHaveLength(2)
  fireEvent.change(screen.getByLabelText('Find captured rule IDs'), { target: { value: '00000000' } })
  expect(screen.getByRole('button', { name: 'Previous captured rules' })).toBeDisabled()
  fireEvent.change(screen.getByLabelText('Find captured rule IDs'), { target: { value: 'missing' } })
  expect(screen.getByText('No captured rule IDs match this search.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Captured rule revisions' }))
  fireEvent.click(screen.getByRole('button', { name: 'Captured rule revisions' }))
  expect(screen.getByLabelText('Find captured rule IDs')).toHaveValue('')
  expect(fetch).not.toHaveBeenCalled()
})

it('shows recorded decimal strings and captured references without fetching or calculating prices', () => {
  const fetch = vi.spyOn(globalThis, 'fetch'); render(<PricingPreviewBreakdown preview={snapshot} />)
  const table = screen.getByRole('table', { name: 'Recorded preview line breakdown' })
  expect(table).toHaveTextContent('2.000000'); expect(table).toHaveTextContent('10.00000000'); expect(table).toHaveTextContent('18.75')
  fireEvent.click(screen.getByRole('button', { name: `Review line ${id}` }))
  expect(screen.getByText('No')).toBeInTheDocument(); expect(screen.getByText('No end date captured')).toBeInTheDocument()
  expect(screen.getByRole('table', { name: 'Recorded rule discount allocations' })).toHaveTextContent('1.25')
  expect(screen.getByText('Captured mapping revision').nextElementSibling).toHaveTextContent('3')
  expect(fetch).not.toHaveBeenCalled()
})
it('keeps rule allocations bounded to twenty rows and resets paging after closing a line', () => {
  const ruleDiscounts = Object.fromEntries(Array.from({ length: 21 }, (_, index) => [
    `${(index + 1).toString(16).padStart(8, '0')}-0000-4000-8000-000000000000`, index === 20 ? '0.25' : '0.05',
  ]))
  render(<PricingPreviewBreakdown preview={{ ...snapshot, evaluation: { ...snapshot.evaluation, lines: [{ ...snapshot.evaluation.lines[0], ruleDiscounts }] } }} />)
  fireEvent.click(screen.getByRole('button', { name: `Review line ${id}` }))
  expect(within(screen.getByRole('table', { name: 'Recorded rule discount allocations' })).getAllByRole('row')).toHaveLength(21)
  fireEvent.click(screen.getByRole('button', { name: 'Next rule allocations' }))
  expect(within(screen.getByRole('table', { name: 'Recorded rule discount allocations' })).getAllByRole('row')).toHaveLength(2)
  expect(screen.getByRole('button', { name: 'Next rule allocations' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: `Close line ${id}` })); fireEvent.click(screen.getByRole('button', { name: `Review line ${id}` }))
  expect(screen.getByRole('button', { name: 'Previous rule allocations' })).toBeDisabled()
})
it('distinguishes missing captures and empty snapshots without inventing price facts', () => {
  const view = render(<PricingPreviewBreakdown preview={{ ...snapshot, prices: [] }} />)
  fireEvent.click(screen.getByRole('button', { name: `Review line ${id}` }))
  expect(screen.getByText('No price capture was returned for this line.')).toBeInTheDocument()
  view.rerender(<PricingPreviewBreakdown preview={{ ...snapshot, prices: [], evaluation: { ...snapshot.evaluation, lines: [] } }} />)
  expect(screen.getByText('No recorded lines were returned.')).toBeInTheDocument()
})
it('rejects mismatched snapshot IDs, excessive lines and duplicate captures at the read boundary', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch')
  for (const value of [{ ...snapshot, id: other }, { ...snapshot, prices: [snapshot.prices[0], snapshot.prices[0]] },
    { ...snapshot, evaluation: { ...snapshot.evaluation, lines: Array.from({ length: 101 }, () => snapshot.evaluation.lines[0]) } }]) {
    fetch.mockResolvedValue(new Response(JSON.stringify(value), { status: 200 }))
    await expect(pricingApi.evaluation(id)).rejects.toBeInstanceOf(Error)
  }
})
