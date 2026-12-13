import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { PricingWorkspace } from './PricingWorkspace'

const context: BrowserContext = {
  userId: '8ac52a3e-ecf2-4384-8815-60810e326e87',
  businessId: '11111111-2222-4333-8444-555555555555',
  activeBranchId: '22222222-3333-4444-8555-666666666666',
  displayName: 'Pricing operator', capabilities: [], authorizationEpoch: 1,
  csrfToken: 'session-csrf', idleExpiresAt: '2026-10-01T01:00:00Z', absoluteExpiresAt: '2026-10-02T00:00:00Z',
}
const access: CurrentAccess = {
  userId: context.userId, displayName: context.displayName, authorizedBranches: [],
  permissions: ['pricing.read', 'pricing.manage', 'pricing.simulate', 'catalog.read'],
  fieldCapabilities: [], authorizationEpoch: 1,
}
const ruleId = '33333333-4444-4555-8666-777777777777'
const variantId = '44444444-5555-4666-8777-888888888888'
const unitId = '55555555-6666-4777-8888-999999999999'
const stamp = '2026-10-01T00:00:00Z'

afterEach(() => { cleanup(); vi.restoreAllMocks() })

function mount(currentAccess = access) {
  const client = new QueryClient()
  const wrap = (currentContext = context) => <QueryClientProvider client={client}><MemoryRouter><PricingWorkspace context={currentContext} access={currentAccess}
    onSignOut={() => undefined} signOutPending={false} signOutFailed={false} /></MemoryRouter></QueryClientProvider>
  const view = render(wrap())
  return { ...view, changeContext: (next: BrowserContext) => view.rerender(wrap(next)) }
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

function fillSchedule() {
  const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
  for (const [label, value] of [['Variant ID', variantId], ['Unit ID', unitId], ['Unit price', '123.00000000'], ['Valid from', '2026-12-07T10:00']]) {
    fireEvent.change(editor.getByLabelText(label), { target: { value } })
  }
  fireEvent.click(editor.getByRole('button', { name: 'Save schedule' }))
}

describe('PricingWorkspace', () => {
  it('adds only verified schedule variant/unit references as a fresh basket line without replacing existing inputs or saving', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => String(input).endsWith(`/price-schedules/${ruleId}`)
      ? json({ id: ruleId, variantId, unitId, branchId: null, version: 2, unitPrice: '999.00000000', taxInclusive: true,
        validFrom: stamp, validUntil: null, createdAt: stamp }) : json([]))
    mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    fireEvent.change(simulator.getByLabelText('Variant ID'), { target: { value: 'unsaved reference' } })
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '7.0000' } })
    const originalId = simulator.getByLabelText('Variant ID').getAttribute('data-simulation-line')
    const sourceId = (simulator.getByLabelText('Simulation source ID') as HTMLInputElement).value
    fireEvent.change(screen.getByLabelText('Saved price schedule ID'), { target: { value: ruleId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open price schedule' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Add variant and unit to basket' }))
    expect(simulator.getAllByLabelText('Variant ID')).toHaveLength(2)
    expect(simulator.getAllByLabelText('Variant ID')[0]).toHaveValue('unsaved reference')
    expect(simulator.getAllByLabelText('Quantity')[0]).toHaveValue('7.0000')
    expect(simulator.getAllByLabelText('Variant ID')[1]).toHaveValue(variantId)
    expect(simulator.getAllByLabelText('Unit ID')[1]).toHaveValue(unitId)
    expect(simulator.getAllByLabelText('Quantity')[1]).toHaveValue('1')
    expect(simulator.getAllByLabelText('Variant ID')[1].getAttribute('data-simulation-line')).not.toBe(originalId)
    expect(simulator.getAllByLabelText('Variant ID')[1]).toHaveFocus()
    expect(simulator.getByLabelText('Simulation source ID')).toHaveValue(sourceId)
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
  })

  it('identifies malformed schedule references without requests, preserves inputs and submits trimmed corrections', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: ruleId, version: 0, status: 'READY' }, 201))
    mount({ ...access, permissions: ['catalog.manage'] })
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    for (const [label, value] of [['Variant ID', 'bad variant'], ['Unit ID', 'bad unit'], ['Unit price', '1.25000000'], ['Valid from', '2026-12-07T10:00']]) {
      fireEvent.change(editor.getByLabelText(label), { target: { value } })
    }
    const submit = () => fireEvent.submit(editor.getByRole('button', { name: 'Save schedule' }).closest('form')!)
    submit(); expect(editor.getByRole('alert')).toHaveTextContent('No schedule command was sent')
    expect(editor.getByLabelText('Variant ID')).toHaveFocus(); expect(editor.getByLabelText('Unit ID')).toHaveAttribute('aria-invalid', 'true')
    expect(editor.getByLabelText('Unit price')).toHaveValue('1.25000000'); expect(fetch).not.toHaveBeenCalled()
    fireEvent.change(editor.getByLabelText('Variant ID'), { target: { value: ` ${variantId} ` } })
    fireEvent.change(editor.getByLabelText('Unit ID'), { target: { value: ` ${unitId} ` } })
    submit(); await screen.findByText(/Price schedule saved\./)
    expect(JSON.parse(String(fetch.mock.calls[0][1]?.body))).toMatchObject({ variantId, unitId, unitPrice: '1.25000000' })
  })

  it('rejects exponent schedule prices before commands and accepts exact zero after correction', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: ruleId, version: 0, status: 'READY' }, 201))
    mount({ ...access, permissions: ['catalog.manage'] })
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    for (const [label, value] of [['Variant ID', variantId], ['Unit ID', unitId], ['Unit price', '1e2'], ['Valid from', '2026-12-07T10:00']]) {
      fireEvent.change(editor.getByLabelText(label), { target: { value } })
    }
    const submit = () => fireEvent.submit(editor.getByRole('button', { name: 'Save schedule' }).closest('form')!)
    submit(); expect(editor.getByLabelText('Unit price')).toHaveFocus(); expect(fetch).not.toHaveBeenCalled()
    fireEvent.change(editor.getByLabelText('Unit price'), { target: { value: '0.00000000' } })
    expect(editor.queryByRole('alert')).not.toBeInTheDocument(); submit()
    await screen.findByText(/Price schedule saved\./)
    expect(JSON.parse(String(fetch.mock.calls[0][1]?.body)).unitPrice).toBe('0.00000000')
  })

  it('blocks invalid rule numbers without commands and sends exact corrected decimals', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => init?.method === 'POST'
      ? json({ id: ruleId, version: 0, status: 'DRAFT' }, 201) : json([]))
    mount(); fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'Validated rule' } })
    fireEvent.change(screen.getByLabelText('Value'), { target: { value: '100.00000001' } })
    fireEvent.change(screen.getByLabelText('Minimum quantity'), { target: { value: '1.12345601' } })
    const submit = () => fireEvent.submit(screen.getByRole('button', { name: 'Save draft rule' }).closest('form')!)
    submit(); expect(screen.getByRole('alert')).toHaveTextContent('No rule command was sent')
    expect(screen.getByLabelText('Value')).toHaveFocus()
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
    fireEvent.change(screen.getByLabelText('Value'), { target: { value: '100.00000000' } })
    fireEvent.change(screen.getByLabelText('Minimum quantity'), { target: { value: '1.12345600' } })
    submit(); await waitFor(() => expect(screen.getByLabelText('Rule name')).toHaveValue(''))
    expect(JSON.parse(String(fetch.mock.calls.find(([, init]) => init?.method === 'POST')![1]?.body))).toMatchObject({ value: '100.00000000', minimumQuantity: '1.12345600' })
  })

  it('identifies overlapping variant scope and preserves entered lists until corrected', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([])); mount()
    fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'Scoped rule' } })
    const included = screen.getByLabelText('Included variant IDs (comma separated; empty means all)')
    const excluded = screen.getByLabelText('Excluded variant IDs (comma separated)')
    fireEvent.change(included, { target: { value: variantId } }); fireEvent.change(excluded, { target: { value: variantId.toUpperCase() } })
    fireEvent.submit(screen.getByRole('button', { name: 'Save draft rule' }).closest('form')!)
    expect(included).toHaveAttribute('aria-invalid', 'true'); expect(excluded).toHaveAttribute('aria-invalid', 'true')
    expect(included).toHaveValue(variantId); expect(included).toHaveFocus()
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
    fireEvent.change(excluded, { target: { value: unitId } })
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('copies exact rule values to a disabled new draft after dirty confirmation and creates without source identity or ETag', async () => {
    const saved = { id: ruleId, revision: 7, name: 'Template rule', type: 'FIXED_PER_UNIT', value: '2.50000000', priority: 0,
      stackingGroup: 'PROMO', minimumQuantity: '0.00000000', includedVariantIds: [variantId], excludedVariantIds: [unitId], enabled: true, createdAt: stamp }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => init?.method === 'POST'
      ? json({ id: unitId, version: 0, status: 'DRAFT' }, 201) : json([saved]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    mount(); await screen.findByText('Template rule')
    fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'My draft' } })
    fireEvent.click(screen.getByRole('button', { name: 'Copy to new draft' }))
    expect(screen.getByLabelText('Rule name')).toHaveValue('My draft')
    confirm.mockReturnValue(true); fireEvent.click(screen.getByRole('button', { name: 'Copy to new draft' }))
    expect(screen.getByLabelText('Rule name')).toHaveValue('Template rule')
    expect(screen.getByLabelText('Value')).toHaveValue('2.50000000')
    expect(screen.getByLabelText('Enabled for simulation')).not.toBeChecked()
    expect(screen.getByLabelText('Rule name')).toHaveFocus()
    expect(screen.getByText('Unsaved pricing-rule edits')).toBeInTheDocument()
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
    fireEvent.submit(screen.getByRole('button', { name: 'Save draft rule' }).closest('form')!)
    await waitFor(() => expect(screen.getByLabelText('Rule name')).toHaveValue(''))
    const write = fetch.mock.calls.find(([, init]) => init?.method === 'POST')!
    expect(write[0]).toBe('/api/v1/pricing/rules')
    expect(new Headers(write[1]?.headers).get('If-Match')).toBeNull()
    expect(JSON.parse(String(write[1]?.body))).toEqual({ name: saved.name, type: saved.type, value: saved.value, priority: 0,
      stackingGroup: 'PROMO', minimumQuantity: saved.minimumQuantity, includedVariantIds: [variantId], excludedVariantIds: [unitId], enabled: false })
  })

  it('clears the create-rule form only after dirty confirmation and restores clean defaults without writes', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false); mount()
    fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'Unsaved rule' } })
    fireEvent.change(screen.getByLabelText('Value'), { target: { value: '7.0000' } })
    fireEvent.click(screen.getByRole('button', { name: 'Clear rule form' }))
    expect(screen.getByLabelText('Value')).toHaveValue('7.0000')
    confirm.mockReturnValue(true); fireEvent.click(screen.getByRole('button', { name: 'Clear rule form' }))
    expect(screen.getByLabelText('Rule name')).toHaveValue('')
    expect(screen.getByLabelText('Value')).toHaveValue('10')
    expect(screen.getByLabelText('Enabled for simulation')).toBeChecked()
    expect(screen.queryByText('Unsaved pricing-rule edits')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Rule name')).toHaveFocus()
    confirm.mockClear(); fireEvent.click(screen.getByRole('button', { name: 'Clear rule form' }))
    expect(confirm).not.toHaveBeenCalled()
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
  })

  it('undoes removal with original IDs and exact values without replacing later edits on surviving lines', () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([])); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    expect(simulator.getByRole('button', { name: 'Undo last line removal' })).toBeDisabled()
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '3.00000000' } })
    fireEvent.click(simulator.getByRole('button', { name: 'Duplicate line' }))
    const removedId = simulator.getAllByLabelText('Variant ID')[0].getAttribute('data-simulation-line')
    fireEvent.click(simulator.getAllByRole('button', { name: 'Remove line' })[0])
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '7.5000' } })
    fireEvent.click(simulator.getByRole('button', { name: 'Undo last line removal' }))
    expect(simulator.getAllByLabelText('Quantity').map(input => (input as HTMLInputElement).value)).toEqual(['3.00000000', '7.5000'])
    expect(simulator.getAllByLabelText('Variant ID')[0].getAttribute('data-simulation-line')).toBe(removedId)
    expect(simulator.getAllByLabelText('Variant ID')[0]).toHaveFocus()
    expect(simulator.getByRole('button', { name: 'Undo last line removal' })).toBeDisabled()
  })

  it('bulk-removes only empty default lines, retains one line and restores the latest group without a request', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([])); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    for (let count = 0; count < 3; count++) fireEvent.click(simulator.getByRole('button', { name: 'Add basket line' }))
    fireEvent.change(simulator.getAllByLabelText('Quantity')[1], { target: { value: '1.0000' } })
    fireEvent.change(simulator.getAllByLabelText('Variant ID')[2], { target: { value: 'unfinished' } })
    fireEvent.click(simulator.getByRole('button', { name: 'Remove empty lines' }))
    expect(simulator.getAllByLabelText('Quantity')).toHaveLength(2)
    expect(simulator.getAllByLabelText('Quantity')[0]).toHaveValue('1.0000')
    expect(simulator.getAllByLabelText('Variant ID')[1]).toHaveValue('unfinished')
    fireEvent.click(simulator.getByRole('button', { name: 'Undo last line removal' }))
    expect(simulator.getAllByLabelText('Quantity')).toHaveLength(4)
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true)
    fireEvent.click(simulator.getByRole('button', { name: 'Start new basket' }))
    expect(confirm).toHaveBeenCalledOnce()
    expect(simulator.getByRole('button', { name: 'Undo last line removal' })).toBeDisabled()
    fireEvent.click(simulator.getByRole('button', { name: 'Add basket line' }))
    fireEvent.click(simulator.getByRole('button', { name: 'Remove empty lines' }))
    expect(simulator.getAllByLabelText('Quantity')).toHaveLength(1)
    expect(fetch).toHaveBeenCalledOnce()
    expect(fetch.mock.calls[0][0]).toBe('/api/v1/pricing/rules')
    expect(fetch.mock.calls[0][1]?.method ?? 'GET').toBe('GET')
  })

  it('moves basket lines without replacing identities or exact values and submits their reviewed order', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'POST') throw new TypeError('response lost')
      return json([])
    }); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    fireEvent.change(simulator.getByLabelText('Variant ID'), { target: { value: variantId } })
    fireEvent.change(simulator.getByLabelText('Unit ID'), { target: { value: unitId } })
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '1.0000' } })
    fireEvent.click(simulator.getByRole('button', { name: 'Duplicate line' }))
    fireEvent.change(simulator.getAllByLabelText('Quantity')[1], { target: { value: '2.00000000' } })
    const ids = simulator.getAllByLabelText('Variant ID').map(input => input.getAttribute('data-simulation-line'))
    expect(simulator.getAllByRole('button', { name: 'Move line up' })[0]).toBeDisabled()
    expect(simulator.getAllByRole('button', { name: 'Move line down' })[1]).toBeDisabled()
    fireEvent.click(simulator.getAllByRole('button', { name: 'Move line up' })[1])
    expect(simulator.getAllByLabelText('Quantity').map(input => (input as HTMLInputElement).value)).toEqual(['2.00000000', '1.0000'])
    expect(simulator.getAllByLabelText('Variant ID')[0]).toHaveFocus()
    expect(simulator.getAllByLabelText('Variant ID').map(input => input.getAttribute('data-simulation-line'))).toEqual([ids[1], ids[0]])
    fireEvent.submit(simulator.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)
    await screen.findByRole('heading', { name: 'Command outcome unknown' })
    const posts = () => fetch.mock.calls.filter(([, init]) => init?.method === 'POST')
    expect(JSON.parse(String(posts()[0][1]?.body)).lines.map((line: { lineId: string }) => line.lineId)).toEqual([ids[1], ids[0]])
    for (const button of simulator.getAllByRole('button', { name: /Move line/ })) expect(button).toBeDisabled()
    expect(simulator.getByRole('button', { name: 'Undo last line removal' })).toBeDisabled()
    expect(simulator.getByRole('button', { name: 'Remove empty lines' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: 'Retry same command' }))
    await waitFor(() => expect(posts()).toHaveLength(2))
    expect(posts()[1][1]?.body).toBe(posts()[0][1]?.body)
  })

  it('rejects invalid basket fields locally and preserves exact corrected quantity text', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'POST') throw new TypeError('response lost')
      return json([])
    }); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    fireEvent.change(simulator.getByLabelText('Simulation source ID'), { target: { value: 'bad' } })
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '0.00000000' } })
    const submit = () => fireEvent.submit(simulator.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)
    submit()
    expect(simulator.getByRole('alert')).toHaveTextContent('No preview command was sent')
    expect(simulator.getByLabelText('Simulation source ID')).toHaveFocus()
    expect(simulator.getByLabelText('Quantity')).toHaveAttribute('aria-invalid', 'true')
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
    fireEvent.change(simulator.getByLabelText('Simulation source ID'), { target: { value: ruleId } })
    fireEvent.change(simulator.getByLabelText('Variant ID'), { target: { value: ` ${variantId} ` } })
    fireEvent.change(simulator.getByLabelText('Unit ID'), { target: { value: unitId } })
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '0.00000001' } })
    expect(simulator.queryByRole('alert')).not.toBeInTheDocument(); submit()
    await screen.findByRole('heading', { name: 'Command outcome unknown' })
    const request = JSON.parse(String(fetch.mock.calls.find(([, init]) => init?.method === 'POST')![1]?.body))
    expect(request.lines[0]).toMatchObject({ variantId, unitId, quantity: '0.00000001' })
  })

  it('captures explicit UTC schedule dates and locks their interpretation during original-command recovery', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('response lost'))
    mount({ ...access, permissions: ['catalog.manage'] })
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    fireEvent.change(editor.getByLabelText('Schedule date interpretation'), { target: { value: 'UTC' } })
    fillSchedule()
    await screen.findByRole('button', { name: 'Retry same command' })
    expect(editor.getByLabelText('Schedule date interpretation')).toBeDisabled()
    const body = JSON.parse(String(fetch.mock.calls[0][1]?.body))
    expect(body.validFrom).toBe('2026-12-07T10:00:00.000Z'); expect(body.validUntil).toBeNull()
    expect(editor.getByText(body.validFrom)).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Retry same command' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Retry same command' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2))
    expect(fetch.mock.calls[1][1]?.body).toBe(fetch.mock.calls[0][1]?.body)
  })

  it('blocks equal/reversed schedule periods locally and previews the corrected UTC interval before saving', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: ruleId, version: 0, status: 'READY' }, 201))
    mount({ ...access, permissions: ['catalog.manage'] })
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    for (const [label, value] of [['Variant ID', variantId], ['Unit ID', unitId], ['Unit price', '123.00000000'],
      ['Valid from', '2026-12-07T10:00'], ['Valid until (optional)', '2026-12-07T10:00']]) {
      fireEvent.change(editor.getByLabelText(label), { target: { value } })
    }
    const submit = () => fireEvent.submit(editor.getByRole('button', { name: 'Save schedule' }).closest('form')!)
    submit(); expect(editor.getByRole('alert')).toHaveTextContent('strictly later than the start')
    expect(editor.getByLabelText('Valid from')).toHaveAttribute('aria-invalid', 'true')
    fireEvent.change(editor.getByLabelText('Valid until (optional)'), { target: { value: '2026-12-07T09:00' } })
    submit(); expect(fetch).not.toHaveBeenCalled()
    fireEvent.change(editor.getByLabelText('Valid until (optional)'), { target: { value: '2026-12-07T11:00' } })
    expect(editor.queryByRole('alert')).not.toBeInTheDocument()
    const from = new Date('2026-12-07T10:00').toISOString(); const until = new Date('2026-12-07T11:00').toISOString()
    expect(editor.getByText(from)).toBeInTheDocument(); expect(editor.getByText(until)).toBeInTheDocument()
    submit(); await screen.findByText(/Price schedule saved\./)
    expect(JSON.parse(String(fetch.mock.calls[0][1]?.body))).toMatchObject({ validFrom: from, validUntil: until, unitPrice: '123.00000000' })
  })

  it('copies an inspected record into a new schedule only after dirty confirmation without saving or reusing dates', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: ruleId, variantId, unitId, branchId: null,
      version: 3, unitPrice: '0.00000000', taxInclusive: true, validFrom: stamp, validUntil: null, createdAt: stamp }))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    mount({ ...access, permissions: ['catalog.read', 'catalog.manage'] })
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    fireEvent.change(editor.getByLabelText('Unit price'), { target: { value: '9.5000' } })
    fireEvent.change(editor.getByLabelText('Valid from'), { target: { value: '2026-12-10T10:00' } })
    fireEvent.change(screen.getByLabelText('Saved price schedule ID'), { target: { value: ruleId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open price schedule' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Use values for a new schedule' }))
    expect(editor.getByLabelText('Unit price')).toHaveValue('9.5000')
    expect(editor.getByLabelText('Valid from')).toHaveValue('2026-12-10T10:00')
    confirm.mockReturnValue(true); fireEvent.click(screen.getByRole('button', { name: 'Use values for a new schedule' }))
    expect(editor.getByLabelText('Variant ID')).toHaveValue(variantId)
    expect(editor.getByLabelText('Unit ID')).toHaveValue(unitId)
    expect(editor.getByLabelText('Unit price')).toHaveValue('0.00000000')
    expect(editor.getByLabelText('Price is tax inclusive')).toBeChecked()
    expect(editor.getByLabelText('Default schedule for all authorized branches')).toBeChecked()
    expect(editor.getByLabelText('Valid from')).toHaveValue('')
    expect(editor.getByLabelText('Valid until (optional)')).toHaveValue('')
    expect(editor.getByLabelText('Variant ID')).toHaveFocus()
    expect(editor.getByText('Unsaved price-schedule edits')).toBeInTheDocument()
    expect(fetch).toHaveBeenCalledOnce(); expect(fetch.mock.calls[0][1]?.method ?? 'GET').toBe('GET')
  })

  it('preserves schedule inputs on declined clear and resets all fields only on confirmation', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    mount({ ...access, permissions: ['catalog.manage'] })
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    for (const [label, value] of [['Variant ID', variantId], ['Unit ID', unitId], ['Unit price', '0.00000000'],
      ['Valid from', '2026-12-07T10:00'], ['Valid until (optional)', '2026-12-08T10:00']]) {
      fireEvent.change(editor.getByLabelText(label), { target: { value } })
    }
    fireEvent.click(editor.getByLabelText('Price is tax inclusive'))
    fireEvent.click(editor.getByLabelText('Default schedule for all authorized branches'))
    fireEvent.click(editor.getByRole('button', { name: 'Clear schedule form' }))
    expect(confirm).toHaveBeenCalledWith('Discard unsaved price-schedule inputs and clear the form?')
    expect(editor.getByLabelText('Unit price')).toHaveValue('0.00000000')
    expect(editor.getByLabelText('Price is tax inclusive')).toBeChecked()
    expect(editor.getByLabelText('Variant ID')).toHaveFocus()
    confirm.mockReturnValue(true)
    fireEvent.click(editor.getByRole('button', { name: 'Clear schedule form' }))
    for (const label of ['Variant ID', 'Unit ID', 'Unit price', 'Valid from', 'Valid until (optional)']) expect(editor.getByLabelText(label)).toHaveValue('')
    expect(editor.getByLabelText('Price is tax inclusive')).not.toBeChecked()
    expect(editor.getByLabelText('Default schedule for all authorized branches')).not.toBeChecked()
    expect(editor.queryByText('Unsaved price-schedule edits')).not.toBeInTheDocument()
    expect(editor.getByLabelText('Variant ID')).toHaveFocus()
    const unload = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(unload)
    expect(unload.defaultPrevented).toBe(false)
    confirm.mockClear(); fireEvent.click(editor.getByRole('button', { name: 'Clear schedule form' }))
    expect(confirm).not.toHaveBeenCalled(); expect(fetch).not.toHaveBeenCalled()
  })

  it('protects exact schedule edits on unload and cancelled departure, and clears dirtiness on reversion', () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    mount({ ...access, permissions: ['catalog.manage'] })
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    fireEvent.change(editor.getByLabelText('Unit price'), { target: { value: '0.00000000' } })
    fireEvent.click(editor.getByLabelText('Price is tax inclusive'))
    expect(editor.getByText('Unsaved price-schedule edits')).toBeInTheDocument()
    const unload = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(unload)
    expect(unload.defaultPrevented).toBe(true)
    const departure = new MouseEvent('click', { bubbles: true, cancelable: true })
    fireEvent(screen.getByRole('link', { name: 'Catalog workspace' }), departure)
    expect(departure.defaultPrevented).toBe(true); expect(confirm).toHaveBeenCalledOnce()
    expect(editor.getByLabelText('Unit price')).toHaveValue('0.00000000')
    expect(editor.getByLabelText('Price is tax inclusive')).toBeChecked()
    fireEvent.change(editor.getByLabelText('Unit price'), { target: { value: '' } })
    fireEvent.click(editor.getByLabelText('Price is tax inclusive'))
    expect(editor.queryByText('Unsaved price-schedule edits')).not.toBeInTheDocument()
    const clean = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(clean)
    expect(clean.defaultPrevented).toBe(false)
  })

  it('keeps rejected schedule edits dirty and permits correction after a definite rejection', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'PRICE_SCHEDULE_OVERLAP' }, 409))
    mount({ ...access, permissions: ['catalog.manage'] }); fillSchedule()
    await screen.findByText('PRICE_SCHEDULE_OVERLAP')
    const editor = within(screen.getByRole('region', { name: 'Add catalog price schedule' }))
    expect(editor.getByText('Unsaved price-schedule edits')).toBeInTheDocument()
    expect(editor.getByLabelText('Unit price')).toBeEnabled()
    expect(editor.getByLabelText('Unit price')).toHaveValue('123.00000000')
    expect(screen.queryByRole('button', { name: 'Retry same command' })).not.toBeInTheDocument()
  })

  it('guards dirty basket unload and workspace links while preserving exact inputs on cancellation', () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    const initial = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(initial)
    expect(initial.defaultPrevented).toBe(false)
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '1.0000' } })
    expect(simulator.getByText('Unsaved simulation edits')).toBeInTheDocument()
    const dirty = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(dirty)
    expect(dirty.defaultPrevented).toBe(true)
    const cancelledLink = new MouseEvent('click', { bubbles: true, cancelable: true })
    fireEvent(screen.getByRole('link', { name: 'Catalog workspace' }), cancelledLink)
    expect(cancelledLink.defaultPrevented).toBe(true)
    expect(confirm).toHaveBeenCalledWith('Leave this workspace and discard unsaved pricing edits?')
    expect(simulator.getByLabelText('Quantity')).toHaveValue('1.0000')
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '1' } })
    expect(simulator.queryByText('Unsaved simulation edits')).not.toBeInTheDocument()
    const reverted = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(reverted)
    expect(reverted.defaultPrevented).toBe(false)
    confirm.mockClear()
    fireEvent.click(screen.getByRole('link', { name: 'Access and session' }))
    expect(confirm).not.toHaveBeenCalled()
  })

  it('keeps a basket on cancelled reset and starts a fresh scenario only after confirmation', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    const originalSource = (simulator.getByLabelText('Simulation source ID') as HTMLInputElement).value
    const originalLine = simulator.getByLabelText('Variant ID').getAttribute('data-simulation-line')
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '3.0000' } })
    fireEvent.click(simulator.getByRole('button', { name: 'Duplicate line' }))
    fireEvent.change(simulator.getByLabelText('Evaluation time'), { target: { value: 'SPECIFIED' } })
    fireEvent.change(simulator.getByLabelText('Evaluation timestamp (ISO 8601 with timezone)'), { target: { value: 'bad time' } })
    fireEvent.submit(simulator.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)
    fireEvent.click(simulator.getByRole('button', { name: 'Start new basket' }))
    expect(simulator.getAllByLabelText('Quantity')).toHaveLength(2)
    expect(simulator.getAllByLabelText('Quantity')[0]).toHaveValue('3.0000')
    expect(simulator.getByLabelText('Simulation source ID')).toHaveValue(originalSource)
    expect(simulator.getByRole('alert')).toBeInTheDocument()
    confirm.mockReturnValue(true)
    fireEvent.click(simulator.getByRole('button', { name: 'Start new basket' }))
    expect(simulator.getAllByLabelText('Quantity')).toHaveLength(1)
    expect(simulator.getByLabelText('Quantity')).toHaveValue('1')
    expect(simulator.getByLabelText('Variant ID')).toHaveValue('')
    expect(simulator.getByLabelText('Unit ID')).toHaveValue('')
    expect(simulator.getByLabelText('Simulation source ID')).not.toHaveValue(originalSource)
    expect(simulator.getByLabelText('Variant ID').getAttribute('data-simulation-line')).not.toBe(originalLine)
    expect(simulator.getByLabelText('Variant ID')).toHaveFocus()
    expect(simulator.getByLabelText('Evaluation time')).toHaveValue('NOW')
    expect(simulator.queryByRole('alert')).not.toBeInTheDocument()
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
  })

  it('rejects evaluation timestamps without a timezone before sending a preview command', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([])); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    fireEvent.change(simulator.getByLabelText('Evaluation time'), { target: { value: 'SPECIFIED' } })
    fireEvent.change(simulator.getByLabelText('Evaluation timestamp (ISO 8601 with timezone)'), { target: { value: '2026-12-08T10:00:00' } })
    fireEvent.submit(simulator.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)
    expect(simulator.getByRole('alert')).toHaveTextContent('Enter a valid ISO 8601 timestamp')
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(0)
    fireEvent.change(simulator.getByLabelText('Evaluation time'), { target: { value: 'NOW' } })
    expect(simulator.queryByRole('alert')).not.toBeInTheDocument()
    expect(simulator.queryByLabelText('Evaluation timestamp (ISO 8601 with timezone)')).not.toBeInTheDocument()
  })

  it('normalizes an explicit evaluation offset and retains the captured instant on recovery', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'POST') throw new TypeError('response lost')
      return json([])
    }); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    fireEvent.change(simulator.getByLabelText('Evaluation time'), { target: { value: 'SPECIFIED' } })
    fireEvent.change(simulator.getByLabelText('Evaluation timestamp (ISO 8601 with timezone)'), { target: { value: '2026-12-08T10:00:00+05:00' } })
    fireEvent.change(simulator.getByLabelText('Variant ID'), { target: { value: variantId } })
    fireEvent.change(simulator.getByLabelText('Unit ID'), { target: { value: unitId } })
    fireEvent.submit(simulator.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)
    await screen.findByRole('heading', { name: 'Command outcome unknown' })
    expect(simulator.getByLabelText('Evaluation time')).toBeDisabled()
    expect(simulator.getByRole('button', { name: 'Start new basket' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeDisabled()
    const blockedLink = new MouseEvent('click', { bubbles: true, cancelable: true })
    fireEvent(screen.getByRole('link', { name: 'Catalog workspace' }), blockedLink)
    expect(blockedLink.defaultPrevented).toBe(true)
    expect(simulator.getByLabelText('Evaluation timestamp (ISO 8601 with timezone)')).toBeDisabled()
    const posts = () => fetch.mock.calls.filter(([, init]) => init?.method === 'POST')
    expect(JSON.parse(String(posts()[0][1]?.body)).businessTime).toBe('2026-12-08T05:00:00.000Z')
    fireEvent.click(screen.getByRole('button', { name: 'Retry same command' }))
    await waitFor(() => expect(posts()).toHaveLength(2))
    expect(posts()[1][1]?.body).toBe(posts()[0][1]?.body)
    expect(new Headers(posts()[1][1]?.headers).get('Idempotency-Key')).toBe(new Headers(posts()[0][1]?.headers).get('Idempotency-Key'))
  })

  it('duplicates exact basket inputs with a fresh line identity and preserves them during command recovery', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'POST') throw new TypeError('response lost')
      return json([])
    })
    mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    fireEvent.change(simulator.getByLabelText('Variant ID'), { target: { value: variantId } })
    fireEvent.change(simulator.getByLabelText('Unit ID'), { target: { value: unitId } })
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '2.0000' } })
    fireEvent.click(simulator.getByRole('button', { name: 'Duplicate line' }))
    const lines = simulator.getAllByRole('group', { name: /Basket line/ })
    expect(lines).toHaveLength(2)
    expect(within(lines[1]).getByLabelText('Variant ID')).toHaveValue(variantId)
    expect(within(lines[1]).getByLabelText('Unit ID')).toHaveValue(unitId)
    expect(within(lines[1]).getByLabelText('Quantity')).toHaveValue('2.0000')
    expect(within(lines[1]).getByLabelText('Variant ID')).toHaveFocus()
    fireEvent.submit(simulator.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)
    await screen.findByRole('heading', { name: 'Command outcome unknown' })
    const posts = () => fetch.mock.calls.filter(([, init]) => init?.method === 'POST')
    const request = JSON.parse(String(posts()[0][1]?.body))
    expect(request.lines[0].lineId).not.toBe(request.lines[1].lineId)
    expect(request.lines.map((line: { quantity: string }) => line.quantity)).toEqual(['2.0000', '2.0000'])
    expect(simulator.getAllByRole('button', { name: 'Duplicate line' })[0]).toBeDisabled()
    expect(simulator.getByRole('button', { name: 'Add basket line' })).toBeDisabled()
    expect(simulator.getAllByLabelText('Quantity')[0]).toBeDisabled()
    fireEvent.submit(simulator.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)
    expect(posts()).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: 'Retry same command' }))
    await waitFor(() => expect(posts()).toHaveLength(2))
    expect(posts()[1][1]?.body).toBe(posts()[0][1]?.body)
    expect(new Headers(posts()[1][1]?.headers).get('Idempotency-Key')).toBe(new Headers(posts()[0][1]?.headers).get('Idempotency-Key'))
  })

  it('inserts a duplicate beside its source and removes it without changing other line inputs', () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([])); mount()
    const simulator = within(screen.getByRole('region', { name: 'Simulate a retail basket' }))
    fireEvent.change(simulator.getByLabelText('Quantity'), { target: { value: '1.2500' } })
    fireEvent.click(simulator.getByRole('button', { name: 'Add basket line' }))
    fireEvent.change(simulator.getAllByLabelText('Quantity')[1], { target: { value: '7' } })
    fireEvent.click(simulator.getAllByRole('button', { name: 'Duplicate line' })[0])
    expect(simulator.getAllByLabelText('Quantity').map(input => (input as HTMLInputElement).value)).toEqual(['1.2500', '1.2500', '7'])
    fireEvent.click(simulator.getAllByRole('button', { name: 'Remove line' })[1])
    expect(simulator.getAllByLabelText('Quantity').map(input => (input as HTMLInputElement).value)).toEqual(['1.2500', '7'])
  })

  it('preserves dirty create fields when replacement is declined and focuses the editor', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([{ id: ruleId, revision: 4, name: 'Saved rule', type: 'PERCENTAGE', value: '10', priority: 100,
      stackingGroup: null, minimumQuantity: '0', includedVariantIds: [], excludedVariantIds: [], enabled: true, createdAt: stamp }]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    mount(); await screen.findByText('Saved rule')
    fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'My unsaved draft' } })
    fireEvent.change(screen.getByLabelText('Value'), { target: { value: '13.0000' } })
    fireEvent.click(screen.getByRole('button', { name: 'Revise' }))
    expect(confirm).toHaveBeenCalledWith('Discard unsaved pricing-rule edits?')
    expect(screen.getByLabelText('Rule name')).toHaveValue('My unsaved draft')
    expect(screen.getByLabelText('Value')).toHaveValue('13.0000')
    expect(screen.getByLabelText('Rule name')).toHaveFocus()
    expect(screen.getByRole('button', { name: 'Save draft rule' })).toBeInTheDocument()
  })

  it('preserves the original revision through filtering and declined cancellation', async () => {
    const saved = { id: ruleId, revision: 4, name: 'Saved rule', type: 'PERCENTAGE', value: '10', priority: 100,
      stackingGroup: null, minimumQuantity: '0', includedVariantIds: [], excludedVariantIds: [], enabled: true, createdAt: stamp }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) =>
      init?.method === 'PUT' ? json({ id: ruleId, version: 5, status: 'DRAFT' }) : json([saved]))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    mount(); await screen.findByText('Saved rule'); fireEvent.click(screen.getByRole('button', { name: 'Revise' }))
    expect(confirm).not.toHaveBeenCalled()
    fireEvent.change(screen.getByLabelText('Value'), { target: { value: '12.0000' } })
    fireEvent.change(screen.getByLabelText('Find returned rules by name or ID'), { target: { value: 'no matches' } })
    fireEvent.click(screen.getByRole('button', { name: 'Cancel revision' }))
    expect(screen.getByLabelText('Value')).toHaveValue('12.0000')
    fireEvent.submit(screen.getByRole('button', { name: 'Save new revision' }).closest('form')!)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Save draft rule' })).toBeInTheDocument())
    const write = fetch.mock.calls.find(([, init]) => init?.method === 'PUT')!
    expect(new Headers(write[1]?.headers).get('If-Match')).toBe('"4"')
    expect(screen.getByLabelText('Rule name')).toHaveValue('')
    expect(screen.queryByText('Unsaved pricing-rule edits')).not.toBeInTheDocument()
  })

  it('confirms revision cancellation and guards browser unload only while dirty', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json([{ id: ruleId, revision: 0, name: 'Saved rule', type: 'PERCENTAGE', value: '10', priority: 100,
      stackingGroup: null, minimumQuantity: '0', includedVariantIds: [], excludedVariantIds: [], enabled: true, createdAt: stamp }]))
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    mount(); await screen.findByText('Saved rule'); fireEvent.click(screen.getByRole('button', { name: 'Revise' }))
    fireEvent.change(screen.getByLabelText('Value'), { target: { value: '11' } })
    const dirtyUnload = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(dirtyUnload)
    expect(dirtyUnload.defaultPrevented).toBe(true)
    fireEvent.click(screen.getByRole('button', { name: 'Cancel revision' }))
    expect(screen.getByLabelText('Rule name')).toHaveValue('')
    const cleanUnload = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(cleanUnload)
    expect(cleanUnload.defaultPrevented).toBe(false)
  })

  it('keeps a confirmed price write separate from a failed list refresh and retries only the read', async () => {
    let writes = 0; let reads = 0
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'POST') { writes++; return json({ id: ruleId, version: 0, status: 'READY' }, 201) }
      reads++; return reads === 1 ? json({ code: 'TEMP_READ_UNAVAILABLE' }, 503) : json([])
    })
    mount({ ...access, permissions: ['catalog.read', 'catalog.manage'] }); fillSchedule()
    await screen.findByText('Schedules could not be verified. Check your access and connection, then retry the read.')
    expect(screen.getByText(/Price schedule saved\./)).toHaveTextContent(ruleId)
    expect(screen.queryByRole('button', { name: 'Retry same command' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save schedule' })).toBeEnabled()
    expect(screen.getByLabelText('Unit price')).toHaveValue('123.00000000')
    expect(screen.queryByText('Unsaved price-schedule edits')).not.toBeInTheDocument()
    const cleanUnload = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(cleanUnload)
    expect(cleanUnload.defaultPrevented).toBe(false)
    fireEvent.click(screen.getByRole('button', { name: 'Load schedules' }))
    await screen.findByText('No schedules were returned for this variant in your current scope.')
    expect(writes).toBe(1); expect(reads).toBe(2)
    fireEvent.change(screen.getByLabelText('Unit price'), { target: { value: '123.0000000' } })
    expect(screen.getByText('Unsaved price-schedule edits')).toBeInTheDocument()
  })

  it('does not refresh schedule lists when a price write response is lost', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Response lost'))
    mount({ ...access, permissions: ['catalog.read', 'catalog.manage'] }); fillSchedule()
    await screen.findByRole('button', { name: 'Retry same command' })
    expect(fetch).toHaveBeenCalledOnce(); expect(fetch.mock.calls[0][1]?.method).toBe('POST')
    expect(screen.getByLabelText('Unit price')).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Clear schedule form' })).toBeDisabled()
    expect(screen.getByText('Unsaved price-schedule edits')).toBeInTheDocument()
    fireEvent.submit(screen.getByRole('button', { name: 'Save schedule' }).closest('form')!)
    expect(fetch).toHaveBeenCalledOnce()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Retry same command' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Retry same command' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2))
    expect(fetch.mock.calls[1][1]?.body).toBe(fetch.mock.calls[0][1]?.body)
    expect(new Headers(fetch.mock.calls[1][1]?.headers).get('Idempotency-Key')).toBe(new Headers(fetch.mock.calls[0][1]?.headers).get('Idempotency-Key'))
  })

  it('allows catalog-only schedule inspection without enabling promotion reads or writes', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: ruleId, variantId, unitId, branchId: null,
      version: 0, unitPrice: '120.00000000', taxInclusive: false, validFrom: stamp, validUntil: null, createdAt: stamp }))
    mount({ ...access, permissions: ['catalog.read'] })
    expect(fetch).not.toHaveBeenCalled()
    expect(screen.queryByRole('heading', { name: 'Draft rule revisions' })).not.toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Saved price schedule ID'), { target: { value: ruleId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open price schedule' }))
    await screen.findByRole('article', { name: 'Saved price schedule details' })
    expect(fetch).toHaveBeenCalledOnce(); expect(String(fetch.mock.calls[0][0])).toContain(`/catalog/price-schedules/${ruleId}`)
    expect(screen.queryByRole('button', { name: 'Save draft rule' })).not.toBeInTheDocument()
  })

  it('does not expose saved simulation reads without pricing.read', () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    mount({ ...access, permissions: ['pricing.manage'] })
    expect(screen.queryByLabelText('Saved snapshot ID')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Saved price schedule ID')).not.toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
  })

  it('creates a draft rule with verified-session CSRF and command identity', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = new URL(String(input), window.location.origin).pathname
      if (path === '/api/v1/pricing/rules' && init?.method === 'POST') return json({ id: ruleId, version: 0, status: 'DRAFT' }, 201)
      if (path === '/api/v1/pricing/rules') return json([{
        id: ruleId, revision: 0, name: 'Summer savings', type: 'PERCENTAGE', value: '10', priority: 100,
        stackingGroup: null, minimumQuantity: '0', includedVariantIds: [], excludedVariantIds: [],
        enabled: true, createdAt: stamp,
      }])
      throw new Error(`Unexpected pricing request: ${path}`)
    })
    mount()
    fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'Summer savings' } })
    fireEvent.submit(screen.getByRole('button', { name: 'Save draft rule' }).closest('form')!)

    expect(await screen.findByText(/Summer savings/)).toBeInTheDocument()
    const [, init] = fetch.mock.calls.find(([input, options]) =>
      new URL(String(input), window.location.origin).pathname === '/api/v1/pricing/rules' && options?.method === 'POST')!
    const headers = new Headers(init?.headers)
    expect(headers.get('X-CSRF-Token')).toBe('session-csrf')
    expect(headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/i)
    expect(JSON.parse(String(init?.body))).toMatchObject({ name: 'Summer savings', enabled: true })
  })

  it('retries an unknown write with the same idempotency key', async () => {
    let postCount = 0
    const keys: string[] = []
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = new URL(String(input), window.location.origin).pathname
      if (path === '/api/v1/pricing/rules' && init?.method === 'POST') {
        postCount++
        keys.push(new Headers(init.headers).get('Idempotency-Key') ?? '')
        if (postCount === 1) throw new TypeError('network disconnected')
        return json({ id: ruleId, version: 0, status: 'DRAFT' }, 201)
      }
      if (path === '/api/v1/pricing/rules') return json([])
      throw new Error(`Unexpected pricing request: ${path}`)
    })
    mount()
    fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'Retry draft' } })
    fireEvent.submit(screen.getByRole('button', { name: 'Save draft rule' }).closest('form')!)
    expect(await screen.findByRole('heading', { name: 'Command outcome unknown' })).toBeInTheDocument()
    expect(screen.getByLabelText('Rule name')).toBeDisabled()
    expect(screen.getByLabelText('Value')).toBeDisabled()
    expect(screen.getByLabelText('Rule name')).toHaveValue('Retry draft')
    fireEvent.submit(screen.getByRole('button', { name: 'Save draft rule' }).closest('form')!)
    expect(postCount).toBe(1)
    fireEvent.click(screen.getByRole('button', { name: 'Retry same command' }))
    await waitFor(() => expect(postCount).toBe(2))
    expect(keys[0]).not.toBe('')
    expect(keys[1]).toBe(keys[0])
    expect(fetch).toHaveBeenCalled()
  })

  it('revises a draft optimistically and displays its immutable history', async () => {
    let revision = 0
    const v0 = { id: ruleId, revision: 0, name: 'Original draft', type: 'PERCENTAGE', value: '10', priority: 100,
      stackingGroup: null, minimumQuantity: '0', includedVariantIds: [], excludedVariantIds: [], enabled: true, createdAt: stamp }
    const v1 = { ...v0, revision: 1, name: 'Revised draft', value: '12', createdAt: '2026-10-01T00:01:00Z' }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = new URL(String(input), window.location.origin).pathname
      if (path === `/api/v1/pricing/rules/${ruleId}/history`) return json([v0, v1])
      if (path === '/api/v1/pricing/rules' && (init?.method ?? 'GET') === 'GET') return json([revision === 0 ? v0 : v1])
      if (path === `/api/v1/pricing/rules/${ruleId}` && init?.method === 'PUT') {
        revision = 1
        return json({ id: ruleId, version: 1, status: 'DRAFT' }, 200)
      }
      throw new Error(`Unexpected pricing request: ${path}`)
    })
    mount()
    expect(await screen.findByText(/Original draft/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Revise' }))
    fireEvent.change(screen.getByLabelText('Rule name'), { target: { value: 'Revised draft' } })
    fireEvent.change(screen.getByLabelText('Value'), { target: { value: '12' } })
    fireEvent.submit(screen.getByRole('button', { name: 'Save new revision' }).closest('form')!)
    expect(await screen.findByText(/Revised draft/)).toBeInTheDocument()
    const [, init] = fetch.mock.calls.find(([input, options]) =>
      new URL(String(input), window.location.origin).pathname === `/api/v1/pricing/rules/${ruleId}` && options?.method === 'PUT')!
    expect(new Headers(init?.headers).get('If-Match')).toBe('"0"')
    fireEvent.click(screen.getByRole('button', { name: 'Revision history' }))
    expect(await screen.findByRole('heading', { name: 'Revision history' })).toBeInTheDocument()
    expect(await screen.findByText(/Original draft · revision 0/)).toBeInTheDocument()
    expect(await screen.findByText(/Revised draft · revision 1/)).toBeInTheDocument()
  })

  it('renders a saved preview without presenting it as checkout authority', async () => {
    const evaluationId = '66666666-7777-4888-8999-aaaaaaaaaaaa'
    let saved: unknown; let reads = 0; let finishRead!: (response: Response) => void
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = new URL(String(input), window.location.origin).pathname
      if (path === '/api/v1/pricing/rules') return json([])
      if (path === '/api/v1/pricing/evaluations' && init?.method === 'POST') { saved = {
        id: evaluationId, sourceType: 'RETAIL_SIMULATION', sourceId: context.userId, sourceVersion: 0,
        basis: 'RETAIL_SIMULATION', branchId: context.activeBranchId, businessTime: stamp,
        createdAt: stamp, expiresAt: '2026-10-01T00:15:00Z', digest: 'a'.repeat(64),
        ruleRevisionIds: [], prices: [{ lineId: ruleId, priceId: ruleId, priceVersion: 0, unitPrice: '5',
          taxInclusive: false, priceValidUntil: null, mappingId: unitId, mappingVersion: 0 }],
        evaluation: { businessTime: stamp, lines: [{ lineId: ruleId, variantId, quantity: '1', unitPrice: '5',
          grossAmount: '5.00', ruleDiscounts: {}, discountAmount: '1.00', discountedSubtotal: '4.00' }],
          subtotal: '5.00', discountTotal: '1.00', discountedSubtotal: '4.00' },
        authority: 'ADVISORY_ONLY_NO_TAX_OR_CHECKOUT_AUTHORITY',
      }; return json(saved, 201) }
      if (path === `/api/v1/pricing/evaluations/${evaluationId}`) {
        reads++; if (reads === 3) return new Promise<Response>(resolve => { finishRead = resolve })
        return reads === 1 ? json({ code: 'FORBIDDEN' }, 403) : json(saved)
      }
      throw new Error(`Unexpected pricing request: ${path}`)
    })
    const view = mount()
    const variantInputs = screen.getAllByLabelText('Variant ID')
    fireEvent.change(variantInputs.at(-1)!, { target: { value: variantId } })
    fireEvent.change(screen.getAllByLabelText('Unit ID').at(-1)!, { target: { value: unitId } })
    fireEvent.submit(screen.getByRole('button', { name: 'Save advisory preview' }).closest('form')!)

    expect(await screen.findByText(/ADVISORY_ONLY_NO_TAX_OR_CHECKOUT_AUTHORITY/)).toBeInTheDocument()
    expect(screen.queryByText('Unsaved simulation edits')).not.toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Quantity'), { target: { value: '2.0000' } })
    expect(screen.getByText('Unsaved simulation edits')).toBeInTheDocument()
    expect(screen.getByText(/Basket inputs have changed since this snapshot/)).toBeInTheDocument()
    expect(screen.getByText(/discounted subtotal 4.00/)).toBeInTheDocument()
    expect(screen.getByRole('table', { name: 'Recorded preview line breakdown' })).toHaveTextContent('4.00')
    fireEvent.click(screen.getByRole('button', { name: `Review line ${ruleId}` }))
    fireEvent.click(screen.getByRole('button', { name: 'Recover saved preview' }))
    await screen.findByText(/The saved preview could not be verified/)
    expect(screen.queryByRole('article', { name: 'Saved pricing preview' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Recover saved preview' }))
    await screen.findByRole('article', { name: 'Saved pricing preview' })
    expect(screen.getByLabelText('Quantity')).toHaveValue('2.0000')
    expect(screen.getByText('Unsaved simulation edits')).toBeInTheDocument()
    expect(reads).toBe(2)
    expect(fetch.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: 'Recover saved preview' }))
    await waitFor(() => expect(reads).toBe(3))
    const readSignal = fetch.mock.calls.filter(([input]) => String(input).endsWith(`/${evaluationId}`)).at(-1)![1]!.signal!
    view.changeContext({ ...context, activeBranchId: unitId, authorizationEpoch: 2 })
    expect(readSignal.aborted).toBe(true); finishRead(json(saved))
    await waitFor(() => expect(screen.queryByRole('article', { name: 'Saved pricing preview' })).not.toBeInTheDocument())
    view.changeContext(context)
    expect(screen.queryByText('Reloading saved preview…')).not.toBeInTheDocument()
    expect(screen.queryByRole('article', { name: 'Saved pricing preview' })).not.toBeInTheDocument()
  })
})
