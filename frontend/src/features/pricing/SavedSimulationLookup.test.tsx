import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, SavedEvaluation } from '../../api/pricing'
import { SavedSimulationLookup } from './SavedSimulationLookup'

const id = '33333333-4444-4555-8666-777777777777'
const otherId = '44444444-5555-4666-8777-888888888888'
const context = {
  userId: id, businessId: id, activeBranchId: otherId, authorizationEpoch: 1,
} as BrowserContext
const preview: SavedEvaluation = {
  id, sourceType: 'RETAIL_SIMULATION', sourceId: otherId, sourceVersion: 0,
  basis: 'RETAIL_SIMULATION', branchId: otherId,
  businessTime: '2026-10-01T00:00:00Z', createdAt: '2026-10-01T00:00:00Z',
  expiresAt: '2026-10-01T00:05:00Z', digest: 'a'.repeat(64), ruleRevisionIds: [], prices: [],
  evaluation: { businessTime: '2026-10-01T00:00:00Z', lines: [],
    subtotal: '10.00', discountTotal: '1.00', discountedSubtotal: '9.00' },
  authority: 'ADVISORY_ONLY_NO_TAX_OR_CHECKOUT_AUTHORITY',
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); onlineManager.setOnline(true) })

function mount() {
  return render(<QueryClientProvider client={new QueryClient()}>
    <SavedSimulationLookup context={context} />
  </QueryClientProvider>)
}

function open(value = id) {
  fireEvent.change(screen.getByLabelText('Saved snapshot ID'), { target: { value } })
  fireEvent.submit(screen.getByRole('button', { name: 'Open saved simulation' }).closest('form')!)
}

describe('SavedSimulationLookup', () => {
  it('hides saved amounts offline and disables snapshot reads', async () => {
    vi.spyOn(pricingApi, 'evaluation').mockResolvedValue(preview)
    mount(); open(); await screen.findByRole('article')
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false); fireEvent(window, new Event('offline'))
    expect(screen.queryByRole('article')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Open saved simulation' })).toBeDisabled()
  })

  it('rejects a snapshot returned for another branch', async () => {
    vi.spyOn(pricingApi, 'evaluation').mockResolvedValue({ ...preview, branchId: id })
    mount(); open(); await screen.findByRole('alert')
    expect(screen.queryByRole('article')).not.toBeInTheDocument()
  })

  it('opens a historical snapshot without creating another evaluation', async () => {
    const read = vi.spyOn(pricingApi, 'evaluation').mockResolvedValue(preview)
    const create = vi.spyOn(pricingApi, 'evaluate')
    mount()
    expect(read).not.toHaveBeenCalled()
    open(` ${id} `)
    expect(await screen.findByRole('article', { name: 'Recovered pricing preview' })).toHaveTextContent('9.00')
    expect(screen.getByText(preview.expiresAt)).toHaveAttribute('datetime', preview.expiresAt)
    expect(read).toHaveBeenCalledWith(id, expect.any(AbortSignal))
    expect(create).not.toHaveBeenCalled()
  })

  it('rejects malformed identifiers before sending a request', async () => {
    const read = vi.spyOn(pricingApi, 'evaluation')
    mount()
    open('bad-id')
    expect(screen.getByRole('alert')).toHaveTextContent('valid snapshot UUID')
    expect(read).not.toHaveBeenCalled()
  })

  it('clears previous amounts when another snapshot fails and permits explicit retry', async () => {
    vi.spyOn(pricingApi, 'evaluation').mockResolvedValueOnce(preview)
      .mockRejectedValueOnce(new Error('denied')).mockResolvedValueOnce({ ...preview, id: otherId })
    mount()
    open()
    await screen.findByRole('article', { name: 'Recovered pricing preview' })
    open(otherId)
    expect(screen.queryByRole('article')).not.toBeInTheDocument()
    await screen.findByRole('alert')
    fireEvent.submit(screen.getByRole('button', { name: 'Open saved simulation' }).closest('form')!)
    expect(await screen.findByRole('article')).toHaveTextContent(otherId)
  })

  it('cancels a superseded request and ignores its late result', async () => {
    let finish!: (value: SavedEvaluation) => void
    const read = vi.spyOn(pricingApi, 'evaluation')
      .mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
      .mockResolvedValueOnce({ ...preview, id: otherId })
    mount()
    open()
    await waitFor(() => expect(read).toHaveBeenCalledTimes(1))
    const signal = read.mock.calls[0][1]!
    open(otherId)
    expect(await screen.findByRole('article')).toHaveTextContent(otherId)
    expect(signal.aborted).toBe(true)
    finish(preview)
    await waitFor(() => expect(screen.getByRole('article')).not.toHaveTextContent(id))
  })
})
