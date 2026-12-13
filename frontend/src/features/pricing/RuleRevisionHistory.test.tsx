import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, RuleRevision } from '../../api/pricing'
import { RuleRevisionHistory } from './RuleRevisionHistory'

const id = '33333333-4444-4555-8666-777777777777'
const context = { userId: id, businessId: id, authorizationEpoch: 1 } as BrowserContext
const original: RuleRevision = { id, revision: 0, name: 'Original', type: 'PERCENTAGE', value: '10.0000', priority: 0,
  stackingGroup: null, minimumQuantity: '0', includedVariantIds: [], excludedVariantIds: [], enabled: false, createdAt: '2026-12-08T00:00:00Z' }
const updated: RuleRevision = { ...original, revision: 1, name: 'Corrected', value: '12.0000', enabled: true, createdAt: '2026-12-08T01:00:00Z' }
afterEach(() => { cleanup(); vi.restoreAllMocks(); onlineManager.setOnline(true) })
function mount() { return render(<QueryClientProvider client={new QueryClient()}><RuleRevisionHistory context={context} ruleId={id} /></QueryClientProvider>) }

it('orders the returned window numerically without claiming that newest returned is latest stored', async () => {
  const read = vi.spyOn(pricingApi, 'history').mockResolvedValue([original, updated, { ...updated, revision: 10 }])
  mount(); await screen.findByRole('button', { name: 'Review revision 0' })
  fireEvent.click(screen.getByRole('button', { name: 'Review revision 1' }))
  fireEvent.change(screen.getByLabelText('Returned revision order'), { target: { value: 'NEWEST' } })
  expect(screen.queryByRole('table', { name: 'Recorded rule fields' })).not.toBeInTheDocument()
  expect(screen.getAllByRole('button', { name: /^Review revision / }).map(button => button.getAttribute('aria-label'))).toEqual(['Review revision 10', 'Review revision 1', 'Review revision 0'])
  expect(screen.getByText(/It may omit newer history/)).toBeInTheDocument(); expect(read).toHaveBeenCalledOnce()
})

it('reviews adjacent matches across page boundaries, resets baseline and focuses the review heading', async () => {
  const read = vi.spyOn(pricingApi, 'history').mockResolvedValue(Array.from({ length: 22 }, (_, index) => ({ ...original,
    revision: index * 2, name: `Recorded ${index}` })))
  mount(); fireEvent.click(await screen.findByRole('button', { name: 'Review revision 38' }))
  fireEvent.change(screen.getByLabelText('Comparison baseline'), { target: { value: '0' } })
  fireEvent.click(screen.getByRole('checkbox', { name: 'Hide matching fields' }))
  fireEvent.click(screen.getByRole('button', { name: 'Review next match' }))
  expect(screen.getByText('Revision page 2')).toBeInTheDocument()
  expect(screen.getByLabelText('Comparison baseline')).toHaveValue('PREVIOUS')
  expect(screen.getByRole('checkbox', { name: 'Hide matching fields' })).not.toBeChecked()
  expect(screen.getByText(/Previous values are unknown/)).toBeInTheDocument()
  expect(document.activeElement).toHaveTextContent('revision 40')
  fireEvent.click(screen.getByRole('button', { name: 'Review next match' }))
  expect(screen.getByRole('button', { name: 'Review next match' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: 'Review previous match' }))
  expect(document.activeElement).toHaveTextContent('revision 40')
  expect(read).toHaveBeenCalledOnce()
})

it('searches names or exact revision numbers locally and compares against an unfiltered predecessor', async () => {
  const read = vi.spyOn(pricingApi, 'history').mockResolvedValue([original, updated, { ...updated, revision: 10 }])
  mount(); await screen.findByRole('button', { name: 'Review revision 1' })
  fireEvent.change(screen.getByLabelText('Find returned revisions by name or exact revision number'), { target: { value: '1' } })
  expect(screen.queryByRole('button', { name: 'Review revision 10' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Review revision 1' }))
  expect(screen.getByRole('table', { name: 'Recorded rule fields' })).toHaveTextContent('10.0000')
  fireEvent.change(screen.getByLabelText('Find returned revisions by name or exact revision number'), { target: { value: ' ORIGINAL ' } })
  expect(screen.queryByRole('table', { name: 'Recorded rule fields' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Review revision 0' })).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Find returned revisions by name or exact revision number'), { target: { value: 'missing' } })
  expect(screen.getByText('No returned revisions match this search.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Reset revision search' }))
  expect(screen.getByRole('button', { name: 'Review revision 10' })).toBeInTheDocument()
  expect(read).toHaveBeenCalledOnce()
})

it('compares against a chosen earlier revision without assuming missing intermediate changes or reading current values', async () => {
  const read = vi.spyOn(pricingApi, 'history').mockResolvedValue([original, updated, { ...updated, revision: 3, value: '15.0000' }])
  mount(); fireEvent.click(await screen.findByRole('button', { name: 'Review revision 3' }))
  expect(screen.getByText(/Previous values are unknown/)).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Comparison baseline'), { target: { value: '0' } })
  const table = screen.getByRole('table', { name: 'Recorded rule fields' })
  expect(table).toHaveTextContent('Chosen baseline value'); expect(table).toHaveTextContent('10.0000'); expect(table).toHaveTextContent('15.0000')
  expect(screen.getByText(/does not describe every intervening change/)).toBeInTheDocument()
  fireEvent.click(screen.getByRole('checkbox', { name: 'Hide matching fields' }))
  expect(within(table).queryByRole('row', { name: /Priority/ })).not.toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Comparison baseline'), { target: { value: '1' } })
  expect(table).toHaveTextContent('12.0000')
  expect(screen.getByRole('checkbox', { name: 'Hide matching fields' })).not.toBeChecked()
  fireEvent.click(screen.getByRole('button', { name: 'Review revision 1' }))
  expect(screen.getByLabelText('Comparison baseline')).toHaveValue('PREVIOUS')
  expect(read).toHaveBeenCalledOnce()
})

it('compares recorded values with the exact predecessor while preserving zero, false, null and decimal strings', async () => {
  const read = vi.spyOn(pricingApi, 'history').mockResolvedValue([original, updated])
  mount(); fireEvent.click(await screen.findByRole('button', { name: 'Review revision 1' }))
  const table = screen.getByRole('table', { name: 'Recorded rule fields' })
  expect(table).toHaveTextContent('10.0000'); expect(table).toHaveTextContent('12.0000')
  expect(within(table).getByRole('row', { name: /Enabled for simulation/ })).toHaveTextContent('NoYes')
  expect(within(table).getByRole('row', { name: /Stacking group/ })).toHaveTextContent('Not set')
  fireEvent.click(screen.getByRole('checkbox', { name: 'Hide matching fields' }))
  expect(within(table).queryByRole('row', { name: /Priority/ })).not.toBeInTheDocument()
  expect(read).toHaveBeenCalledOnce()
})
it('distinguishes an initial revision from an unavailable predecessor', async () => {
  vi.spyOn(pricingApi, 'history').mockResolvedValue([original, { ...updated, revision: 3 }])
  mount(); fireEvent.click(await screen.findByRole('button', { name: 'Review revision 0' }))
  expect(screen.getByText('This is the initial recorded revision.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Review revision 3' }))
  expect(screen.getByText(/Previous values are unknown/)).toBeInTheDocument()
  expect(screen.getAllByText('Previous value unavailable')).toHaveLength(9)
})
it('clears comparisons on a failed refresh and hides history offline', async () => {
  vi.spyOn(pricingApi, 'history').mockResolvedValueOnce([original, updated]).mockRejectedValueOnce(new Error('unavailable'))
  mount(); fireEvent.click(await screen.findByRole('button', { name: 'Review revision 1' }))
  fireEvent.click(screen.getByRole('button', { name: 'Reload rule history' })); await screen.findByRole('alert')
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false); fireEvent(window, new Event('offline'))
  expect(screen.getByRole('button', { name: 'Reload rule history' })).toBeDisabled()
})
it('rejects history containing another rule or duplicate revision identities', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch')
  for (const rows of [[{ ...original, id: '44444444-5555-4666-8777-888888888888' }], [original, original]]) {
    fetch.mockResolvedValue(new Response(JSON.stringify(rows), { status: 200 }))
    await expect(pricingApi.history(id)).rejects.toBeInstanceOf(Error)
  }
})
