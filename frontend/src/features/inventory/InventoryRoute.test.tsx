import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { inventoryText as text } from '../../locales/en/inventory'
import { InventoryRoute } from './InventoryRoute'
import { access, context, ids, json, sourceDetail } from './inventoryFixtures.test-support'

afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/app/inventory']}>
    <Routes><Route path="/app/inventory" element={<InventoryRoute />} /><Route path="/app/sign-in" element={<p>Sign in target</p>} /></Routes>
  </MemoryRouter></QueryClientProvider>)
}
describe('inventory session route', () => {
  it('uses live grants rather than context capability hints and performs no inventory reads without them', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      if (String(input) === '/api/v1/browser/context') return json({ ...context, capabilities: ['inventory.read'] })
      if (String(input) === '/api/v1/access/me') return json({ ...access, permissions: [] })
      throw new Error('Unexpected business request')
    })
    mount(); expect(await screen.findByText(text.denied)).toBeInTheDocument(); expect(fetch).toHaveBeenCalledTimes(2)
  })
  it('requires a selected branch and clears to sign in after session loss', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => String(input) === '/api/v1/browser/context'
      ? json({ ...context, activeBranchId: undefined }) : json(access))
    mount(); expect(await screen.findByText(text.branchRequired, { exact: false })).toBeInTheDocument()
    cleanup(); vi.restoreAllMocks()
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => String(input) === '/api/v1/browser/context' ? json(context) : json({ code: 'SESSION_EXPIRED' }, 401))
    mount(); expect(await screen.findByText('Sign in target')).toBeInTheDocument()
  })
  it('keeps an unknown original command through live access refresh and replays the same request', async () => {
    const requests: RequestInit[] = []; let attempts = 0
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      if (String(input) === '/api/v1/browser/context') return json(context)
      if (String(input) === '/api/v1/access/me') return json(access)
      if (String(input) === '/api/v1/inventory/openings') {
        requests.push(init!); if (++attempts === 1) throw new Error('Lost reply')
        return json({ id: ids.source, status: 'AWAITING_APPROVAL', version: 0 })
      }
      throw new Error('Unexpected read')
    })
    mount(); const form = await screen.findByRole('form', { name: text.source })
    for (const [label, value] of [[text.fields.locationId, ids.location], [text.fields.variantId, ids.variant], [text.fields.baseQuantity, '1'],
      [text.fields.totalCostPkr, '0'], [text.fields.evidenceReference, 'COUNT'], [text.fields.reason, 'Opening']])
      fireEvent.change(within(form).getByLabelText(label), { target: { value } })
    fireEvent.click(within(form).getByRole('checkbox')); fireEvent.submit(form)
    await screen.findByText(text.unknown)
    fireEvent.click(screen.getByRole('button', { name: 'Refresh access' }))
    const retry = await screen.findByRole('button', { name: text.retryOriginal }); fireEvent.click(retry)
    await screen.findByText(text.sourceIdHelp)
    expect(requests).toHaveLength(2); expect(requests[1].body).toBe(requests[0].body)
    expect(requests[1].headers).toEqual(requests[0].headers)
  })
  it('removes protected source values when access refresh revokes valuation', async () => {
    let grants = access.permissions
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      if (String(input) === '/api/v1/browser/context') return json(context)
      if (String(input) === '/api/v1/access/me') return json({ ...access, permissions: grants })
      if (String(input) === `/api/v1/inventory/openings/${ids.source}`) return json(sourceDetail())
      throw new Error('Unexpected request')
    })
    mount(); const section = await screen.findByRole('region', { name: text.loadSource })
    fireEvent.change(within(section).getByLabelText(text.lookup), { target: { value: ids.source } })
    fireEvent.click(within(section).getByRole('button', { name: text.load })); await screen.findByText('123.12345678')
    grants = ['inventory.read']; fireEvent.click(screen.getByRole('button', { name: 'Refresh access' }))
    await waitFor(() => expect(screen.queryByText('123.12345678')).not.toBeInTheDocument())
    await screen.findByRole('region', { name: text.balanceRead })
    expect(screen.queryByRole('region', { name: text.loadSource })).not.toBeInTheDocument()
  })
})
