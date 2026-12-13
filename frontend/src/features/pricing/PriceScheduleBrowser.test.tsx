import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, PricingApiError } from '../../api/pricing'
import { PriceScheduleBrowser } from './PriceScheduleBrowser'

const id = 'abcdefab-4444-4555-8666-777777777777'
const variant = '44444444-5555-4666-8777-888888888888'
const other = '55555555-6666-4777-8888-999999999999'
const context = { userId: id, businessId: id, authorizationEpoch: 1 } as BrowserContext
const schedule = { id, variantId: variant, unitId: other, branchId: null, version: 0, unitPrice: '120.00000000', taxInclusive: false,
  validFrom: '2026-12-01T00:00:00Z', validUntil: null, createdAt: '2026-11-30T10:00:00Z' }
afterEach(() => { cleanup(); vi.restoreAllMocks(); onlineManager.setOnline(true) })
function mount(currentContext = context) { return render(<QueryClientProvider client={new QueryClient()}><PriceScheduleBrowser context={currentContext} refreshRequest={null} /></QueryClientProvider>) }
function load(value = variant) {
  fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value } })
  fireEvent.click(screen.getByRole('button', { name: 'Load schedules' }))
}
it('orders returned schedule starts by instant instead of ISO text without additional reads', async () => {
  const list = vi.spyOn(pricingApi, 'schedules').mockResolvedValue([schedule, { ...schedule, id: other,
    validFrom: '2026-12-01T01:00:00+05:00' }])
  mount(); load(); await screen.findByRole('button', { name: `Inspect schedule ${id}` })
  const order = () => screen.getAllByRole('button', { name: /Inspect schedule/ }).map(button => button.getAttribute('aria-label'))
  fireEvent.change(screen.getByLabelText('Returned schedule order'), { target: { value: 'OLDEST' } })
  expect(order()).toEqual([`Inspect schedule ${other}`, `Inspect schedule ${id}`])
  fireEvent.change(screen.getByLabelText('Returned schedule order'), { target: { value: 'NEWEST' } })
  expect(order()).toEqual([`Inspect schedule ${id}`, `Inspect schedule ${other}`])
  expect(list).toHaveBeenCalledOnce()
})
it('filters half-open intervals by an explicit offset timestamp and distinguishes invalid input from no match', async () => {
  const list = vi.spyOn(pricingApi, 'schedules').mockResolvedValue([{ ...schedule, validUntil: '2026-12-02T00:00:00Z' },
    { ...schedule, id: other, validFrom: '2026-12-02T00:00:00Z' }])
  mount(); load(); await screen.findByRole('button', { name: `Inspect schedule ${id}` })
  const filter = screen.getByLabelText('Filter intervals containing timestamp (optional)')
  fireEvent.change(filter, { target: { value: '2026-12-02T05:00:00+05:00' } })
  expect(screen.queryByRole('button', { name: `Inspect schedule ${id}` })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: `Inspect schedule ${other}` })).toBeInTheDocument()
  fireEvent.change(filter, { target: { value: '2026-12-02T00:00:00' } })
  expect(screen.getByRole('alert')).toHaveTextContent('timezone offset')
  expect(screen.queryByText('No returned schedules match these filters.')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Inspect schedule/ })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Reset schedule filters' }))
  expect(filter).toHaveValue(''); expect(screen.getAllByRole('button', { name: /Inspect schedule/ })).toHaveLength(2)
  expect(list).toHaveBeenCalledOnce()
})
it('combines ID, stored scope and tax filters locally without another request', async () => {
  const list = vi.spyOn(pricingApi, 'schedules').mockResolvedValue([schedule,
    { ...schedule, id: other, branchId: other, unitId: id, taxInclusive: true }])
  mount({ ...context, activeBranchId: other }); load()
  await screen.findByRole('button', { name: `Inspect schedule ${id}` })
  fireEvent.change(screen.getByLabelText('Schedule scope filter'), { target: { value: 'BRANCH' } })
  expect(screen.queryByRole('button', { name: `Inspect schedule ${id}` })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: `Inspect schedule ${other}` })).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Stored tax flag filter'), { target: { value: 'EXCLUSIVE' } })
  expect(screen.getByText('No returned schedules match these filters.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Reset schedule filters' }))
  fireEvent.change(screen.getByLabelText('Filter returned schedules by schedule or unit ID'), { target: { value: ' ABCDEFAB ' } })
  expect(screen.getAllByRole('button', { name: /Inspect schedule/ })).toHaveLength(2)
  fireEvent.change(screen.getByLabelText('Stored tax flag filter'), { target: { value: 'EXCLUSIVE' } })
  expect(screen.getAllByRole('button', { name: /Inspect schedule/ })).toHaveLength(1)
  expect(list).toHaveBeenCalledOnce()
})
it('pages the returned window and resets paging on filter and variant changes', async () => {
  const rows = Array.from({ length: 21 }, (_, index) => ({ ...schedule,
    id: `${String(index).padStart(8, '0')}-4444-4555-8666-777777777777` }))
  const list = vi.spyOn(pricingApi, 'schedules').mockResolvedValue(rows)
  mount(); load(); await screen.findByRole('button', { name: `Inspect schedule ${rows[0].id}` })
  expect(screen.getAllByRole('button', { name: /Inspect schedule/ })).toHaveLength(20)
  fireEvent.click(screen.getByRole('button', { name: 'Next schedule page' }))
  expect(screen.getByRole('button', { name: `Inspect schedule ${rows[20].id}` })).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Filter returned schedules by schedule or unit ID'), { target: { value: '00000000' } })
  expect(screen.getByText('Schedule page 1')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: `Inspect schedule ${rows[0].id}` })).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value: other } })
  expect(screen.getByLabelText('Filter returned schedules by schedule or unit ID')).toHaveValue('')
  expect(screen.queryByText('Schedule page 1')).not.toBeInTheDocument()
  expect(list).toHaveBeenCalledOnce()
})
it('keeps an independently read selected detail open when local filters hide its row', async () => {
  vi.spyOn(pricingApi, 'schedules').mockResolvedValue([schedule])
  const read = vi.spyOn(pricingApi, 'schedule').mockResolvedValue({ ...schedule, unitPrice: '125.00000000' })
  mount(); load(); fireEvent.click(await screen.findByRole('button', { name: `Inspect schedule ${id}` }))
  await screen.findByRole('article', { name: 'Saved price schedule details' })
  fireEvent.change(screen.getByLabelText('Stored tax flag filter'), { target: { value: 'INCLUSIVE' } })
  expect(screen.getByText('No returned schedules match these filters.')).toBeInTheDocument()
  expect(screen.getByRole('article', { name: 'Saved price schedule details' })).toHaveTextContent('125.00000000')
  expect(read).toHaveBeenCalledOnce()
})
it('reads on submit and opens a fresh schedule detail with focus instead of trusting list prices', async () => {
  const list = vi.spyOn(pricingApi, 'schedules').mockResolvedValue([schedule])
  const read = vi.spyOn(pricingApi, 'schedule').mockResolvedValue({ ...schedule, unitPrice: '125.00000000' })
  mount(); expect(list).not.toHaveBeenCalled(); load()
  fireEvent.click(await screen.findByRole('button', { name: `Inspect schedule ${id}` }))
  const article = await screen.findByRole('article', { name: 'Saved price schedule details' })
  expect(within(article).getByText('125.00000000')).toBeInTheDocument()
  expect(screen.getByLabelText('Saved price schedule ID')).toHaveFocus()
  expect(read).toHaveBeenCalledWith(id, expect.any(AbortSignal))
})
it('rejects invalid variants without reading', async () => {
  const list = vi.spyOn(pricingApi, 'schedules'); mount(); load('bad')
  await screen.findByRole('alert'); expect(list).not.toHaveBeenCalled()
})
it('hides old rows on failed refresh and allows a read retry', async () => {
  const list = vi.spyOn(pricingApi, 'schedules').mockResolvedValueOnce([schedule]).mockRejectedValueOnce(new PricingApiError('FORBIDDEN', false)).mockResolvedValueOnce([schedule])
  mount(); load(); await screen.findByRole('button', { name: `Inspect schedule ${id}` })
  fireEvent.click(screen.getByRole('button', { name: 'Load schedules' })); await screen.findByRole('alert')
  expect(screen.queryByText('120.00000000')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Load schedules' })); await screen.findByRole('button', { name: `Inspect schedule ${id}` })
  expect(list).toHaveBeenCalledTimes(3)
})
it('cancels old variant reads and ignores late results', async () => {
  let finish!: (value: typeof schedule[]) => void
  const list = vi.spyOn(pricingApi, 'schedules').mockImplementationOnce(() => new Promise(resolve => { finish = resolve })).mockResolvedValueOnce([])
  mount(); load(); await waitFor(() => expect(list).toHaveBeenCalledOnce())
  load(other); await screen.findByText('No schedules were returned for this variant in your current scope.')
  expect(list.mock.calls[0][1]!.aborted).toBe(true); finish([schedule])
  await waitFor(() => expect(screen.queryByText('120.00000000')).not.toBeInTheDocument())
})
it('hides list rows offline and blocks new reads', async () => {
  vi.spyOn(pricingApi, 'schedules').mockResolvedValue([schedule]); mount(); load()
  await screen.findByRole('button', { name: `Inspect schedule ${id}` })
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false); fireEvent(window, new Event('offline'))
  expect(screen.queryByText('120.00000000')).not.toBeInTheDocument(); expect(screen.getByRole('button', { name: 'Load schedules' })).toBeDisabled()
})
it('validates the owner response window and variant binding', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify([{ ...schedule, variantId: other }]), { status: 200 }))
  await expect(pricingApi.schedules(variant)).rejects.toBeInstanceOf(PricingApiError)
  fetch.mockResolvedValue(new Response(JSON.stringify(Array.from({ length: 202 }, () => schedule)), { status: 200 }))
  await expect(pricingApi.schedules(variant)).rejects.toBeInstanceOf(PricingApiError)
})

it('rejects branch rows outside the current list scope', async () => {
  vi.spyOn(pricingApi, 'schedules').mockResolvedValue([{ ...schedule, branchId: other }])
  mount(); load(); await screen.findByRole('alert')
  expect(screen.queryByText('120.00000000')).not.toBeInTheDocument()
})
