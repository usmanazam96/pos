import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, PricingApiError } from '../../api/pricing'
import { PriceScheduleInspector } from './PriceScheduleInspector'

const id = 'abcdefab-4444-4555-8666-777777777777'
const other = '44444444-5555-4666-8777-888888888888'
const context = { userId: id, businessId: id, authorizationEpoch: 1 } as BrowserContext
const schedule = { id, variantId: other, unitId: id, branchId: null, version: 0, unitPrice: '120.00000000', taxInclusive: false,
  validFrom: '2026-12-01T00:00:00Z', validUntil: null, createdAt: '2026-11-30T10:00:00Z' }
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount() { return render(<QueryClientProvider client={new QueryClient()}><PriceScheduleInspector context={context} /></QueryClientProvider>) }
function open(value = id) {
  fireEvent.change(screen.getByLabelText('Saved price schedule ID'), { target: { value } })
  fireEvent.click(screen.getByRole('button', { name: 'Open price schedule' }))
}
it('offers only verified stored values for a new schedule and blocks unresolved commands and foreign branch copies', async () => {
  vi.spyOn(pricingApi, 'schedule').mockResolvedValue(schedule)
  const copy = vi.fn(); const client = new QueryClient()
  const viewFor = (commandBusy: boolean) => <QueryClientProvider client={client}><PriceScheduleInspector context={context}
    onUseForNew={copy} commandBusy={commandBusy} /></QueryClientProvider>
  const view = render(viewFor(false)); open()
  fireEvent.click(await screen.findByRole('button', { name: 'Use values for a new schedule' }))
  expect(copy).toHaveBeenCalledWith(schedule)
  view.rerender(viewFor(true)); expect(screen.getByRole('button', { name: 'Use values for a new schedule' })).toBeDisabled()
  copy.mockClear(); fireEvent.click(screen.getByRole('button', { name: 'Use values for a new schedule' })); expect(copy).not.toHaveBeenCalled()
  view.rerender(viewFor(false))
  vi.mocked(pricingApi.schedule).mockResolvedValue({ ...schedule, branchId: other })
  fireEvent.click(screen.getByRole('button', { name: 'Open price schedule' }))
  await waitFor(() => expect(screen.getByRole('button', { name: 'Use values for a new schedule' })).toBeDisabled())
  expect(copy).not.toHaveBeenCalled()
})
it('reads only explicitly and displays stored decimals, default scope and open dates without resolving prices', async () => {
  const read = vi.spyOn(pricingApi, 'schedule').mockResolvedValue(schedule)
  const create = vi.spyOn(pricingApi, 'createSchedule'); mount(); expect(read).not.toHaveBeenCalled(); open()
  expect(await screen.findByRole('article', { name: 'Saved price schedule details' })).toHaveTextContent('120.00000000')
  expect(screen.getByText('Business default')).toBeInTheDocument(); expect(screen.getByText('No end date stored')).toBeInTheDocument()
  expect(screen.getByText('No')).toBeInTheDocument(); expect(create).not.toHaveBeenCalled()
  expect(read).toHaveBeenCalledWith(id, expect.any(AbortSignal))
  expect(screen.queryByRole('button', { name: 'Use values for a new schedule' })).not.toBeInTheDocument()
})
it('displays the stored branch and finite timestamps without interpreting current applicability', async () => {
  vi.spyOn(pricingApi, 'schedule').mockResolvedValue({ ...schedule, branchId: other, taxInclusive: true, validUntil: '2026-12-31T00:00:00Z' })
  mount(); open(); await screen.findByRole('article')
  expect(screen.getByText('Yes')).toBeInTheDocument()
  expect(screen.getByText('2026-12-31T00:00:00Z')).toHaveAttribute('dateTime', '2026-12-31T00:00:00Z')
  expect(screen.queryByText('Business default')).not.toBeInTheDocument()
})
it('rejects invalid IDs without a request', async () => {
  const read = vi.spyOn(pricingApi, 'schedule'); mount(); open('bad')
  await screen.findByRole('alert'); expect(read).not.toHaveBeenCalled()
})
it('hides previous prices after a failed refresh and permits an explicit read retry', async () => {
  const read = vi.spyOn(pricingApi, 'schedule').mockResolvedValueOnce(schedule).mockRejectedValueOnce(new PricingApiError('FORBIDDEN', false)).mockResolvedValueOnce(schedule)
  mount(); open(); await screen.findByRole('article')
  fireEvent.click(screen.getByRole('button', { name: 'Open price schedule' })); await screen.findByRole('alert')
  expect(screen.queryByRole('article')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Open price schedule' })); await screen.findByRole('article')
  expect(read).toHaveBeenCalledTimes(3)
})
it('cancels an old lookup and ignores late responses after the input changes', async () => {
  let finish!: (value: typeof schedule) => void
  const read = vi.spyOn(pricingApi, 'schedule').mockImplementation(() => new Promise(resolve => { finish = resolve }))
  mount(); open(); await waitFor(() => expect(read).toHaveBeenCalledOnce())
  fireEvent.change(screen.getByLabelText('Saved price schedule ID'), { target: { value: other } })
  expect(read.mock.calls[0][1]!.aborted).toBe(true); finish(schedule)
  await waitFor(() => expect(screen.queryByRole('article')).not.toBeInTheDocument())
})
it('hides stored prices and disables reads offline', async () => {
  vi.spyOn(pricingApi, 'schedule').mockResolvedValue(schedule); mount(); open(); await screen.findByRole('article')
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false); fireEvent(window, new Event('offline'))
  expect(screen.queryByRole('article')).not.toBeInTheDocument(); expect(screen.getByRole('button', { name: 'Open price schedule' })).toBeDisabled()
})
it('binds the transport response to its requested identity and rejects numeric prices', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify(schedule), { status: 200 }))
  expect(await pricingApi.schedule(id.toUpperCase())).toEqual(schedule)
  expect(fetch.mock.calls[0][1]?.credentials).toBe('same-origin'); expect(fetch.mock.calls[0][1]?.cache).toBe('no-store')
  for (const invalid of [{ ...schedule, id: other }, { ...schedule, unitPrice: 120 }, { ...schedule, unitPrice: 'NaN' }]) {
    fetch.mockResolvedValue(new Response(JSON.stringify(invalid), { status: 200 }))
    await expect(pricingApi.schedule(id)).rejects.toBeInstanceOf(PricingApiError)
  }
})
