import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import { InventoryApiError, inventoryApi } from '../../api/inventory'
import { inventoryText as text } from '../../locales/en/inventory'
import { InventoryWorkspace } from './InventoryWorkspace'
import { useInventoryCommands } from './useInventoryCommands'
import { access, context, ids, sourceDetail } from './inventoryFixtures.test-support'
import { CurrentAccess } from '../../api/currentAccess'

afterEach(() => { cleanup(); vi.restoreAllMocks() })
function setup(currentAccess: CurrentAccess = access, userId = context.userId) {
  const current = { ...context, userId }
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  function Host() {
    const commands = useInventoryCommands(current)
    return <InventoryWorkspace context={current} access={currentAccess} commands={commands} onSignOut={vi.fn()} signOutPending={false} signOutFailed={false} />
  }
  return render(<QueryClientProvider client={client}><MemoryRouter><Host /></MemoryRouter></QueryClientProvider>)
}
function fill(form: HTMLElement, values: Record<string, string>) {
  for (const [field, value] of Object.entries(values)) fireEvent.change(within(form).getByLabelText(field), { target: { value } })
}
function confirm(form: HTMLElement) { fireEvent.click(within(form).getByRole('checkbox')); fireEvent.submit(form) }
async function loadSource() {
  const section = screen.getByRole('region', { name: text.loadSource })
  fireEvent.change(within(section).getByLabelText(text.lookup), { target: { value: ids.source } })
  fireEvent.click(within(section).getByRole('button', { name: text.load }))
  await screen.findByText('123.12345678')
  return section
}
describe('operator opening workflow', () => {
  it('is permission gated and makes no automatic business reads', () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    setup({ ...access, permissions: ['inventory.read'] })
    expect(screen.queryByRole('form', { name: text.source })).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: text.valuationRead })).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: text.loadSource })).not.toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
  })
  it('submits exact source quantities and explicit zero cost only after validation and confirmation', async () => {
    const execute = vi.spyOn(inventoryApi, 'execute').mockResolvedValue({ operation: 'propose', id: ids.source, version: 0, status: 'AWAITING_APPROVAL' })
    setup(); const form = screen.getByRole('form', { name: text.source })
    fill(form, { [text.fields.locationId]: ids.location, [text.fields.variantId]: ids.variant, [text.fields.baseQuantity]: '0.123456',
      [text.fields.totalCostPkr]: '0.00000000', [text.fields.evidenceReference]: 'COUNT-1', [text.fields.reason]: 'Opening' })
    fireEvent.submit(form); await screen.findByText(text.confirmRequired); expect(execute).not.toHaveBeenCalled()
    confirm(form)
    await waitFor(() => expect(execute).toHaveBeenCalledTimes(1))
    expect(execute.mock.calls[0][1]).toEqual({ operation: 'propose', body: { locationId: ids.location, variantId: ids.variant,
      baseQuantity: '0.123456', totalCostPkr: '0.00000000', evidenceReference: 'COUNT-1', reason: 'Opening' } })
    expect(await screen.findByText(text.sourceIdHelp)).toBeInTheDocument()
  })
  it('captures explicit setup inputs without default timezone or value ceiling', async () => {
    const execute = vi.spyOn(inventoryApi, 'execute').mockResolvedValue({ operation: 'region', id: ids.branch, version: 0, status: 'CONFIGURED' })
    setup(); const form = screen.getByRole('form', { name: text.region })
    expect(within(form).getByLabelText(text.fields.timezone)).toHaveValue('')
    expect(screen.getByLabelText(text.fields.maximumBranchValuePkr)).toHaveValue('')
    fill(form, { [text.fields.timezone]: 'Asia/Karachi', [text.fields.reason]: 'Initial branch policy' }); confirm(form)
    await waitFor(() => expect(execute).toHaveBeenCalledWith(context, { operation: 'region', body: { timezone: 'Asia/Karachi', reason: 'Initial branch policy' } }, expect.any(String)))
  })
  it('requires a loaded independent source and binds approval to reviewed revision zero', async () => {
    vi.spyOn(inventoryApi, 'source').mockResolvedValue(sourceDetail())
    const execute = vi.spyOn(inventoryApi, 'execute').mockResolvedValue({ operation: 'approve', id: ids.source, status: 'APPROVED_PENDING_POSTING', version: 1 })
    setup(); await loadSource()
    const form = screen.getByRole('form', { name: text.approve })
    fill(form, { [text.fields.reason]: 'Independently checked' }); confirm(form)
    await waitFor(() => expect(execute).toHaveBeenCalledWith(context, { operation: 'approve', sourceId: ids.source, version: 0, body: { reason: 'Independently checked' } }, expect.any(String)))
  })
  it('prevents self review and prevents a different reviewer from posting', async () => {
    const source = sourceDetail(); source.source.proposerId = ids.actor
    vi.spyOn(inventoryApi, 'source').mockResolvedValue(source)
    setup(); await loadSource()
    expect(screen.getByText(text.selfReview)).toBeInTheDocument(); expect(screen.queryByRole('form', { name: text.approve })).not.toBeInTheDocument()
    cleanup()
    source.source.proposerId = ids.proposer; source.version = 1; source.status = 'APPROVED_PENDING_POSTING'
    source.approval = { id: ids.approval, sourceId: ids.source, approverId: ids.tenant, approvedAt: '2026-12-10T00:00:00Z', reason: 'Checked' }
    setup(); await loadSource()
    expect(screen.getByText(text.otherReviewer)).toBeInTheDocument(); expect(screen.queryByRole('form', { name: text.post })).not.toBeInTheDocument()
  })
  it('only lets the original independent approver post the loaded revision', async () => {
    const source = sourceDetail(); source.version = 1; source.status = 'APPROVED_PENDING_POSTING'
    source.approval = { id: ids.approval, sourceId: ids.source, approverId: ids.actor, approvedAt: '2026-12-10T00:00:00Z', reason: 'Checked' }
    vi.spyOn(inventoryApi, 'source').mockResolvedValue(source)
    const execute = vi.spyOn(inventoryApi, 'execute').mockResolvedValue({ operation: 'post', id: ids.source, version: 2, status: 'POSTED', movementId: ids.posting })
    setup(); await loadSource(); const form = screen.getByRole('form', { name: text.post })
    fill(form, { [text.fields.reason]: 'Post reviewed source' }); confirm(form)
    await waitFor(() => expect(execute).toHaveBeenCalledWith(context, { operation: 'post', sourceId: ids.source, version: 1, body: { reason: 'Post reviewed source' } }, expect.any(String)))
  })
  it('hides the previous source when its lookup input changes or a refresh fails', async () => {
    vi.spyOn(inventoryApi, 'source').mockResolvedValueOnce(sourceDetail()).mockRejectedValueOnce(new InventoryApiError('NETWORK', false))
    setup(); const section = await loadSource()
    fireEvent.click(within(section).getByRole('button', { name: text.refresh }))
    await screen.findByText(/The record could not be verified/)
    expect(screen.queryByText('123.12345678')).not.toBeInTheDocument()
    fireEvent.change(within(section).getByLabelText(text.lookup), { target: { value: ids.posting } })
    expect(screen.queryByRole('form', { name: text.approve })).not.toBeInTheDocument()
  })
})
