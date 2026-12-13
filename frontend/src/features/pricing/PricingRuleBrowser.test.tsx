import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, RuleRevision } from '../../api/pricing'
import { PricingRuleBrowser } from './PricingRuleBrowser'

const id = '33333333-4444-4555-8666-777777777777'
const context = { userId: id, businessId: id, authorizationEpoch: 1 } as BrowserContext
const rule: RuleRevision = { id, revision: 0, name: 'Summer', type: 'PERCENTAGE', value: '10.0000', priority: 0,
  stackingGroup: null, minimumQuantity: '0', includedVariantIds: [], excludedVariantIds: [], enabled: true, createdAt: '2026-12-08T00:00:00Z' }
afterEach(() => { cleanup(); vi.restoreAllMocks(); onlineManager.setOnline(true) })
function mount(commandBusy = false) {
  const onRevise = vi.fn(); const onHistory = vi.fn()
  render(<QueryClientProvider client={new QueryClient()}><PricingRuleBrowser context={context} canManage
    commandBusy={commandBusy} refreshVersion={0} onRevise={onRevise} onHistory={onHistory} /></QueryClientProvider>)
  return { onRevise, onHistory }
}
it('inspects bounded reference pages with exact IDs and distinguishes empty inclusion/exclusion configuration', async () => {
  const refs = Array.from({ length: 21 }, (_, index) => `${String(index).padStart(8, '0')}-4444-4555-8666-777777777777`)
  const read = vi.spyOn(pricingApi, 'rules').mockResolvedValue([{ ...rule, includedVariantIds: refs }])
  mount(); fireEvent.click(await screen.findByRole('button', { name: `Inspect variant scope ${id}` }))
  const included = within(screen.getByRole('region', { name: 'Included variant references' }))
  expect(included.getAllByRole('listitem')).toHaveLength(20)
  expect(screen.getByText('No variant exclusions are stored.')).toBeInTheDocument()
  fireEvent.click(included.getByRole('button', { name: 'Next included references' }))
  expect(included.getAllByRole('listitem')).toHaveLength(1); expect(included.getByText(refs[20])).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: `Inspect variant scope ${id}` }))
  fireEvent.click(screen.getByRole('button', { name: `Inspect variant scope ${id}` }))
  expect(within(screen.getByRole('region', { name: 'Included variant references' })).getByRole('button', { name: 'Previous included references' })).toBeDisabled()
  expect(read).toHaveBeenCalledOnce()
})
it('filters configured variant scope with exclusions taking precedence and rejects malformed UUID input locally', async () => {
  const variant = 'abcdefab-4444-4555-8666-777777777777'
  const read = vi.spyOn(pricingApi, 'rules').mockResolvedValue([rule,
    { ...rule, id: 'aaaaaaaa-4444-4555-8666-777777777777', name: 'Included', includedVariantIds: [variant] },
    { ...rule, id: 'bbbbbbbb-4444-4555-8666-777777777777', name: 'Excluded', excludedVariantIds: [variant] }])
  mount(); await screen.findByText('Summer')
  const input = screen.getByLabelText('Filter configured scope by variant UUID (optional)')
  fireEvent.change(input, { target: { value: ` ${variant.toUpperCase()} ` } })
  expect(screen.getByText('Summer')).toBeInTheDocument(); expect(screen.getByText('Included')).toBeInTheDocument()
  expect(screen.queryByText('Excluded')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: `Inspect variant scope ${id}` }))
  expect(screen.getByText('No inclusion restriction is stored; exclusions still apply.')).toBeInTheDocument()
  fireEvent.change(input, { target: { value: 'bad' } })
  expect(screen.getByRole('alert')).toHaveTextContent('valid variant UUID')
  expect(screen.queryByText('No returned rules match these filters.')).not.toBeInTheDocument()
  expect(screen.queryByText('Summer')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Reset rule filters' }))
  expect(input).toHaveValue(''); expect(screen.getByText('Excluded')).toBeInTheDocument(); expect(read).toHaveBeenCalledOnce()
})
it('orders numeric priorities with stable ID ties and keeps revise bound to the selected record', async () => {
  const high = { ...rule, id: 'aaaaaaaa-4444-4555-8666-777777777777', name: 'High', priority: 1000 }
  const tied = { ...high, id: 'bbbbbbbb-4444-4555-8666-777777777777', name: 'Tied' }
  const read = vi.spyOn(pricingApi, 'rules').mockResolvedValue([tied, rule, high])
  const actions = mount(); await screen.findByText('Summer')
  const names = () => screen.getAllByRole('listitem').map(item => item.querySelector('strong')?.textContent)
  fireEvent.change(screen.getByLabelText('Returned rule priority order'), { target: { value: 'HIGH' } })
  expect(names()).toEqual(['High', 'Tied', 'Summer'])
  fireEvent.click(screen.getAllByRole('button', { name: 'Revise' })[0]); expect(actions.onRevise).toHaveBeenCalledWith(high)
  fireEvent.change(screen.getByLabelText('Returned rule priority order'), { target: { value: 'LOW' } })
  expect(names()).toEqual(['Summer', 'High', 'Tied'])
  fireEvent.click(screen.getByRole('button', { name: 'Reset rule filters' }))
  expect(names()).toEqual(['Tied', 'Summer', 'High']); expect(read).toHaveBeenCalledOnce()
})
it('combines stacking-group presence and literal text filters without assuming eligibility', async () => {
  const read = vi.spyOn(pricingApi, 'rules').mockResolvedValue([rule,
    { ...rule, id: 'aaaaaaaa-4444-4555-8666-777777777777', name: 'Grouped', stackingGroup: 'SUMMER.OFFER' }])
  mount(); await screen.findByText('Summer')
  fireEvent.change(screen.getByLabelText('Stacking group filter'), { target: { value: 'GROUPED' } })
  expect(screen.queryByText('Summer')).not.toBeInTheDocument(); expect(screen.getByText('Grouped')).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Find stacking group text'), { target: { value: ' summer.offer ' } })
  expect(screen.getByText('Grouped')).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Stacking group filter'), { target: { value: 'UNGROUPED' } })
  expect(screen.getByText('No returned rules match these filters.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Reset rule filters' }))
  expect(screen.getByLabelText('Find stacking group text')).toHaveValue('')
  expect(screen.getByText('Summer')).toBeInTheDocument()
  expect(read).toHaveBeenCalledOnce()
})
it('combines literal name/ID, status and type filters without another request', async () => {
  const read = vi.spyOn(pricingApi, 'rules').mockResolvedValue([rule, { ...rule, id: 'aaaaaaaa-4444-4555-8666-777777777777', name: 'Winter', enabled: false, type: 'FIXED_PER_UNIT' }])
  mount(); await screen.findByText('Summer')
  fireEvent.change(screen.getByLabelText('Find returned rules by name or ID'), { target: { value: 'AAAA' } })
  expect(screen.queryByText('Summer')).not.toBeInTheDocument(); expect(screen.getByText('Winter')).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Simulation status filter'), { target: { value: 'ENABLED' } })
  expect(screen.getByText('No returned rules match these filters.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Reset rule filters' }))
  fireEvent.change(screen.getByLabelText('Discount type filter'), { target: { value: 'PERCENTAGE' } })
  expect(screen.getByText('Summer')).toBeInTheDocument(); expect(screen.queryByText('Winter')).not.toBeInTheDocument()
  expect(read).toHaveBeenCalledOnce()
})
it('pages twenty returned rules and resets the page when filtering', async () => {
  vi.spyOn(pricingApi, 'rules').mockResolvedValue(Array.from({ length: 21 }, (_, index) => ({ ...rule, id: `${String(index).padStart(8, '0')}-4444-4555-8666-777777777777`, name: `Rule ${index}` })))
  mount(); await screen.findByText('Rule 0')
  expect(screen.queryByText('Rule 20')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Next rule page' })); expect(screen.getByText('Rule 20')).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Find returned rules by name or ID'), { target: { value: 'Rule 0' } })
  expect(screen.getByText('Rule 0')).toBeInTheDocument(); expect(screen.getByText('Rule page 1')).toBeInTheDocument()
})
it('hides stale rules after failed refresh and permits an explicit read retry', async () => {
  vi.spyOn(pricingApi, 'rules').mockResolvedValueOnce([rule]).mockRejectedValueOnce(new Error('private diagnostic')).mockResolvedValueOnce([rule])
  mount(); await screen.findByText('Summer'); fireEvent.click(screen.getByRole('button', { name: 'Refresh rules' }))
  await screen.findByRole('alert'); expect(screen.queryByText('Summer')).not.toBeInTheDocument()
  expect(screen.queryByText('private diagnostic')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Refresh rules' })); await screen.findByText('Summer')
})
it('blocks editor replacement during an unknown command while retaining read-only history', async () => {
  vi.spyOn(pricingApi, 'rules').mockResolvedValue([rule]); const actions = mount(true)
  await screen.findByText('Summer'); expect(screen.getByRole('button', { name: 'Revise' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: 'Revision history' })); expect(actions.onHistory).toHaveBeenCalledWith(id)
  expect(actions.onRevise).not.toHaveBeenCalled()
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false); fireEvent(window, new Event('offline'))
  await waitFor(() => expect(screen.queryByText('Summer')).not.toBeInTheDocument())
})
it('rejects duplicate rule identities and oversized returned windows at the transport boundary', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(new Response(JSON.stringify([rule, rule]), { status: 200 }))
    .mockResolvedValueOnce(new Response(JSON.stringify(Array.from({ length: 502 }, () => rule)), { status: 200 }))
  await expect(pricingApi.rules()).rejects.toMatchObject({ code: 'INVALID_PRICING_RESPONSE' })
  await expect(pricingApi.rules()).rejects.toMatchObject({ code: 'INVALID_PRICING_RESPONSE' })
})
