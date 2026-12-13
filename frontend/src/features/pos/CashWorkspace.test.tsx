import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { inventoryApi } from '../../api/inventory'
import { cashItemsApi } from '../../api/cashItems'
import { CashApiError, CashReceipt, cashApi } from '../../api/cash'
import { context, ids, time } from '../inventory/inventoryFixtures.test-support'
import { prepared } from './cashFixtures.test-support'
import { CashWorkspace } from './CashWorkspace'
import { cashJournalKey, cashScope, useCashCommand } from './useCashCommand'

const access = { userId: context.userId, displayName: 'Operator', authorizedBranches: [], fieldCapabilities: [], authorizationEpoch: 1, permissions: ['pos.cash.registers.read', 'pos.cash.sessions.read', 'pos.cash.sessions.open', 'pos.cash.sales.read', 'pos.cash.sales.post', 'pos.cash.sales.prepare'] }
const post = { operation: 'post', source: ids.source, body: { preparationDigest: 'a'.repeat(64), reason: 'Checked' } }
function seed(result: unknown = null) { sessionStorage.setItem(cashJournalKey, JSON.stringify({ scope: cashScope(context), key: ids.approval, intent: post, result })) }
function Harness({ extra = [] }: { extra?: string[] }) { const commands = useCashCommand(context); return <CashWorkspace context={context} access={{ ...access, permissions: [...access.permissions, ...extra] }} commands={commands} /> }
function mount(extra: string[] = []) { const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } }); return render(<QueryClientProvider client={client}><Harness extra={extra} /></QueryClientProvider>) }
const receipt: CashReceipt = { digest: 'b'.repeat(64), receipt: { invoiceId: ids.posting, number: 'CS-0000000001', branchId: ids.branch, registerId: ids.unit, operatorId: ids.actor, postedAt: time, businessDate: '2026-12-10', timezone: 'Asia/Karachi', currencyCode: 'PKR', issuer: { businessName: 'Frozen business', branchName: 'Frozen branch', registerCode: 'T1', registerName: 'Till one' }, item: { productSku: 'A', variantSku: 'A1', productName: 'Frozen product', unitCode: 'PC', unitName: 'Piece' }, variantId: ids.variant, baseUnitId: ids.unit, quantity: '1.000000', unitPrice: '12.34567890', net: '12.35', tax: '0.00', gross: '12.35', receivedCash: '20.00', change: '7.65', ratePercent: '0', taxBasis: 'EXCLUSIVE', taxMode: 'DISABLED', policyId: ids.source, policyVersion: 1, rounding: 'HALF_UP', scope: 'POSTED_CASH_SALE_RECEIPT' } }
beforeEach(() => { sessionStorage.clear(); vi.spyOn(cashApi, 'registers').mockResolvedValue([{ id: ids.unit, branchId: ids.branch, code: 'T1', name: 'Till one', reason: 'Setup', createdBy: ids.actor, createdAt: time, version: 0 }]) })
afterEach(() => { cleanup(); vi.restoreAllMocks(); sessionStorage.clear() })
describe('cash operator recovery workspace', () => {
  it('reviews exact server totals, posts its pinned digest and recovers without a replacement preparation', async () => {
    sessionStorage.setItem(cashJournalKey, JSON.stringify({ scope: cashScope(context), key: ids.approval, intent: { operation: 'prepare', source: ids.unit, body: { locationId: ids.location, variantId: ids.variant, baseQuantity: '1', receivedCash: '20.00', reason: 'Checked' } }, result: { id: ids.source, version: 0, status: 'PREPARED' } }))
    vi.spyOn(cashApi, 'preparation').mockResolvedValue(prepared)
    const execute = vi.spyOn(cashApi, 'execute').mockRejectedValueOnce(new CashApiError('TIMEOUT', true)).mockResolvedValueOnce({ id: ids.posting, version: 0, status: 'POSTED' })
    vi.spyOn(cashApi, 'receipt').mockResolvedValue(receipt)
    mount()
    const button = await screen.findByRole('button', { name: 'Post cash sale' })
    expect(button).toBeDisabled()
    expect(screen.getByText(/Unit price/)).toHaveTextContent('Unit price 12.34567890; net 12.35; tax 0.00; total 12.35 PKR')
    fireEvent.click(screen.getByRole('checkbox'))
    fireEvent.click(button)
    await screen.findByRole('button', { name: 'Recover original command' })
    expect(screen.queryByRole('button', { name: 'Discard preparation and edit' })).not.toBeInTheDocument()
    const key = execute.mock.calls[0][2]
    fireEvent.click(screen.getByRole('button', { name: 'Recover original command' }))
    await screen.findByText('CS-0000000001')
    expect(execute.mock.calls[0][1]).toEqual(post)
    expect(execute.mock.calls[1][1]).toEqual(post)
    expect(execute.mock.calls[1][2]).toBe(key)
  })

  it('blocks editing and new sales while a saved outcome is unknown', async () => {
    seed(); const execute = vi.spyOn(cashApi, 'execute').mockRejectedValue(new CashApiError('FORBIDDEN', false, 403))
    mount()
    expect(screen.getByRole('button', { name: 'Prepare cash sale' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: 'Recover original command' }))
    await waitFor(() => expect(execute).toHaveBeenCalledTimes(1))
    expect(execute).toHaveBeenCalledWith(context, post, ids.approval)
    expect(screen.getByRole('button', { name: 'Prepare cash sale' })).toBeDisabled()
  })
  it('keeps committed invoice when receipt fails, retries only GET and then shows frozen values', async () => {
    seed({ id: ids.posting, version: 0, status: 'POSTED' })
    const read = vi.spyOn(cashApi, 'receipt').mockRejectedValueOnce(new CashApiError('READ_FAILED')).mockResolvedValueOnce(receipt)
    const execute = vi.spyOn(cashApi, 'execute')
    mount()
    await screen.findByRole('button', { name: 'Retry receipt read' })
    expect(screen.queryByRole('button', { name: 'Start next sale' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Post cash sale' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Retry receipt read' }))
    await screen.findByText('CS-0000000001')
    expect(screen.getByText(/Frozen product/)).toHaveTextContent('1.000000 PC @ 12.34567890')
    expect(read).toHaveBeenCalledTimes(2); expect(execute).not.toHaveBeenCalled()
    expect(screen.getByRole('button', { name: 'Start next sale' })).toBeEnabled()
  })
  it('offers session opening only for explicit not-found, never a read outage', async () => {
    vi.spyOn(cashApi, 'current').mockRejectedValue(new CashApiError('CASH_REQUEST_FAILED', false, 503))
    mount(); await screen.findByRole('option', { name: 'T1 — Till one' })
    fireEvent.change(screen.getByLabelText('Register'), { target: { value: ids.unit } })
    await screen.findByRole('button', { name: 'Retry current session' })
    expect(screen.queryByRole('button', { name: 'Open cash session' })).not.toBeInTheDocument()
  })
  it('never lets stopped or another operator sessions prepare sales', async () => {
    vi.spyOn(cashApi, 'current').mockResolvedValue({ id: ids.source, branchId: ids.branch, registerId: ids.unit, ownerId: ids.actor, openingFloat: '0.00', contextId: ids.branch, contextVersion: 1, currencyCode: 'PKR', currencyScale: 2, timezone: 'Asia/Karachi', businessDate: '2026-12-10', openedAt: time, reason: 'Checked', status: 'STOPPED', version: 1 })
    mount(); await screen.findByRole('option', { name: 'T1 — Till one' })
    fireEvent.change(screen.getByLabelText('Register'), { target: { value: ids.unit } })
    expect(await screen.findByRole('button', { name: 'Use owned session' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Prepare cash sale' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Open cash session' })).not.toBeInTheDocument()
  })
})

async function useOpenSession() {
 const session = { id: ids.unit, branchId: ids.branch, registerId: ids.unit, ownerId: ids.actor, openingFloat: '0.00', contextId: ids.branch, contextVersion: 1, currencyCode: 'PKR' as const, currencyScale: 2 as const, timezone: 'Asia/Karachi', businessDate: '2026-12-10', openedAt: time, reason: 'Checked', status: 'OPEN' as const, version: 0 }
 vi.spyOn(cashApi, 'current').mockResolvedValue(session); vi.spyOn(cashApi, 'session').mockResolvedValue(session)
 await screen.findByRole('option', { name: /Till one/ })
 fireEvent.change(screen.getByLabelText('Register'), { target: { value: ids.unit } })
 fireEvent.click(await screen.findByRole('button', { name: 'Use owned session' }))
 await waitFor(() => expect(screen.getByRole('button', { name: 'Prepare cash sale' })).toBeEnabled())
}
describe('cash item and location handoff', () => {
 it('offers only sellable locations and displays unknown reviewed stock without inventing zero', async () => {
  const base = { branchId: ids.branch, reason: 'Setup', actorId: ids.actor, version: 0 as const, createdAt: time }
  vi.spyOn(inventoryApi, 'locations').mockResolvedValue([{ ...base, id: ids.location, code: 'SHOP', name: 'Counter', type: 'SELLABLE' }, { ...base, id: ids.source, code: 'HOLD', name: 'Quarantine', type: 'QUARANTINE' }])
  vi.spyOn(cashItemsApi, 'availability').mockRejectedValue(new CashApiError('NO_CURRENT_REVIEW'))
  mount(['inventory.read', 'inventory.availability.read'])
  await useOpenSession()
  expect(screen.getByRole('option', { name: 'SHOP - Counter' })).toBeInTheDocument()
  expect(screen.queryByRole('option', { name: 'HOLD - Quarantine' })).not.toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Sellable location'), { target: { value: ids.location } })
  expect(screen.getByLabelText('Location ID')).toHaveValue(ids.location)
  fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value: ids.variant } })
  await screen.findByText('Availability unknown. No zero stock or sale authority is inferred.')
  expect(screen.queryByText(/available to sell 0/)).not.toBeInTheDocument()
 })
 it('binds lookup to the base variant and blocks posting if preparation returns a different base unit', async () => {
  vi.spyOn(cashItemsApi, 'resolve').mockResolvedValue({ productId: ids.variant, variantId: ids.variant, unitId: ids.unit, baseFactor: '1', identifierKind: 'SKU', canonicalIdentity: 'A1', periodId: null, productVersion: 1, variantVersion: 1, asOf: time, validUntil: '2099-01-01T00:00:00Z', scope: 'CATALOG_IDENTITY_ONLY', sku: 'A1', baseUnitId: ids.unit })
  const execute = vi.spyOn(cashApi, 'execute').mockResolvedValue({ id: ids.source, version: 0, status: 'PREPARED' })
  vi.spyOn(cashApi, 'preparation').mockResolvedValue({ ...prepared, facts: { ...prepared.facts, catalog: { ...prepared.facts.catalog, baseUnitId: ids.location } } })
  mount(['catalog.read'])
  await useOpenSession()
  fireEvent.change(screen.getByLabelText('SKU or barcode'), { target: { value: 'A1' } })
  fireEvent.click(screen.getByRole('button', { name: 'Resolve item' }))
  await screen.findByText(/Selected SKU A1/)
  expect(screen.getByLabelText('Variant ID')).toHaveValue(ids.variant)
  expect(screen.getByLabelText('Variant ID')).toBeDisabled()
  expect(screen.getByLabelText('Base quantity')).toHaveValue('1')
  fireEvent.change(screen.getByLabelText('Location ID'), { target: { value: ids.location } })
  fireEvent.change(screen.getByLabelText('Received cash'), { target: { value: '20.00' } })
  fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Checked' } })
  fireEvent.click(screen.getByRole('button', { name: 'Prepare cash sale' }))
  await screen.findByText(/Prepared item\/base unit differs/)
  fireEvent.click(screen.getByRole('checkbox'))
  expect(screen.getByRole('button', { name: 'Post cash sale' })).toBeDisabled()
  expect(execute).toHaveBeenCalledTimes(1)
 })
})
