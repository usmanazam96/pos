import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { useCatalogCommands } from './useCatalogCommands'
import { VariantWorkspace } from './VariantWorkspace'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 2, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const productId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const variantId = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const otherVariantId = '137ba3d4-a9e2-4dab-8814-fbdd575e1378'
const unitId = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const mappingUnitId = '137ba3d4-a9e2-4dab-8814-fbdd575e137b'
const emptyPage = { items: [], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
const variant = { id: variantId, productId, sku: 'RICE-01-1KG', attributes: { size: '1kg' }, baseUnitId: unitId, status: 'DRAFT', version: 0 }
const otherVariant = { ...variant, id: otherVariantId, sku: 'RICE-02-1KG' }
const unit = {
  id: mappingUnitId, kind: 'UNIT', code: 'KG', names: {}, active: true, version: 1, parentId: null, pathIds: [],
  manufacturerId: null, dimension: 'MASS', precision: 3, fractionalAllowed: true,
}

function productDetail(version = 3, currentVariant = variant) {
  return {
    id: productId, sku: 'RICE-01', names: { en: 'Rice' }, description: 'Long grain rice', categoryId: unitId,
    manufacturerId: null, brandId: null, status: 'DRAFT', type: 'STOCKED_GOOD', version,
    inventoryPolicy: { trackInventory: true }, variants: [currentVariant],
  }
}

function response(body: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...Object.fromEntries(new Headers(headers)) } })
}

function VariantWorkspaceHarness({
  canRead = true, canManage = true, canManageUnits = true, initialVariantId = variantId, reloadToken = 0,
}: { canRead?: boolean; canManage?: boolean; canManageUnits?: boolean; initialVariantId?: string; reloadToken?: number } = {}) {
  const commands = useCatalogCommands(context)
  return <VariantWorkspace context={context} canRead={canRead} canManage={canManage} canManageUnits={canManageUnits}
    commands={commands} initialVariantId={initialVariantId} reloadToken={reloadToken} />
}

function renderWorkspace(options: Parameters<typeof VariantWorkspaceHarness>[0] = {}) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 }, mutations: { retry: false } } })
  const view = render(<QueryClientProvider client={client}><VariantWorkspaceHarness {...options} /></QueryClientProvider>)
  return { client, ...view }
}

function pathOf(input: RequestInfo | URL) {
  return new URL(String(input)).pathname
}

function page(item = unit) {
  return { ...emptyPage, items: [item] }
}

function commonRead(input: RequestInfo | URL) {
  const path = pathOf(input)
  if (path === `/api/v1/catalog/variants/${variantId}`) return response(variant, 200, { ETag: '"0"' })
  if (path === `/api/v1/catalog/variants/${otherVariantId}`) return response(otherVariant, 200, { ETag: '"0"' })
  if (path === `/api/v1/catalog/products/${productId}`) return response(productDetail(), 200, { ETag: '"3"' })
  if (path === `/api/v1/catalog/variants/${variantId}/units` || path === `/api/v1/catalog/variants/${otherVariantId}/units`) {
    const requestedId = path.includes(otherVariantId) ? otherVariantId : variantId
    return response({ variantId: requestedId, productId, version: 3, items: [] }, 200, { ETag: '"3"' })
  }
  if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy` || path === `/api/v1/catalog/variants/${otherVariantId}/tracking-policy`) {
    const requestedId = path.includes(otherVariantId) ? otherVariantId : variantId
    return response({ variantId: requestedId, productId, version: 2, policy: null }, 200, { ETag: '"2"' })
  }
  return null
}

function readOrThrow(input: RequestInfo | URL, init?: RequestInit) {
  const result = commonRead(input)
  if (!result) throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${pathOf(input)}`)
  return result
}

afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('VariantWorkspace unit mapping selector', () => {
  it('sets only the mapping unit ID and preserves mapping, tracking, preview, and parent-revision values', async () => {
    let savedMappings: Record<string, unknown>[] = []
    const writes: { path: string; body: Record<string, unknown>; headers: Headers }[] = []
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      if (pathOf(input) === '/api/v1/catalog/units') return response(page())
      if (pathOf(input) === `/api/v1/catalog/variants/${variantId}/units`) {
        const version = savedMappings.length > 0 ? 4 : 3
        return response({ variantId, productId, version, items: savedMappings }, 200, { ETag: `"${version}"` })
      }
      if (pathOf(input) === `/api/v1/catalog/variants/${variantId}/units/${mappingUnitId}` && init?.method === 'PUT') {
        writes.push({ path: pathOf(input), body: JSON.parse(String(init.body)) as Record<string, unknown>, headers: new Headers(init.headers) })
        savedMappings = [{ id: mappingUnitId, variantId, unitId: mappingUnitId, baseFactor: '12.500000',
          saleAllowed: true, purchaseAllowed: false, wholePackOnly: true, historicalUsed: false, version: 0 }]
        return response({ id: productId, version: 4, status: 'DRAFT' }, 200, { ETag: '"4"' })
      }
      return readOrThrow(input, init)
    })
    const { client } = renderWorkspace()
    await screen.findByText('No unit mappings are configured.')
    fireEvent.change(screen.getByLabelText('Base factor (decimal string)'), { target: { value: '12.500000' } })
    fireEvent.change(screen.getByLabelText('Sale allowed'), { target: { value: 'true' } })
    fireEvent.change(screen.getByLabelText('Purchase allowed'), { target: { value: 'false' } })
    fireEvent.change(screen.getByLabelText('Whole pack only'), { target: { value: 'true' } })
    fireEvent.change(document.getElementById('mapping-reason')!, { target: { value: 'Reviewed mapping' } })
    fireEvent.change(screen.getByLabelText('Tracking mode'), { target: { value: 'LOT' } })
    fireEvent.change(document.getElementById('tracking-reason')!, { target: { value: 'Keep tracking policy' } })
    fireEvent.change(screen.getByLabelText('Mapped unit ID'), { target: { value: unitId } })
    fireEvent.change(screen.getByLabelText('Quantity (decimal text)'), { target: { value: '0.75' } })
    fireEvent.click(screen.getByRole('button', { name: 'Choose unit by name' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Select this reference' }))

    expect(screen.getByLabelText('Unit ID')).toHaveValue(mappingUnitId)
    expect(screen.getByLabelText('Base factor (decimal string)')).toHaveValue('12.500000')
    expect(screen.getByLabelText('Sale allowed')).toHaveValue('true')
    expect(screen.getByLabelText('Purchase allowed')).toHaveValue('false')
    expect(screen.getByLabelText('Whole pack only')).toHaveValue('true')
    expect(document.getElementById('mapping-reason')).toHaveValue('Reviewed mapping')
    expect(screen.getByLabelText('Tracking mode')).toHaveValue('LOT')
    expect(document.getElementById('tracking-reason')).toHaveValue('Keep tracking policy')
    expect(screen.getByLabelText('Mapped unit ID')).toHaveValue(unitId)
    expect(screen.getByLabelText('Quantity (decimal text)')).toHaveValue('0.75')
    expect(fetch.mock.calls.some(([input, init]) => pathOf(input).includes(`/variants/${variantId}/units/`) && init?.method === 'PUT')).toBe(false)

    fireEvent.click(screen.getByRole('button', { name: 'Save mapping' }))
    await waitFor(() => expect(writes).toHaveLength(1))
    expect(writes[0].body).toEqual({ baseFactor: '12.500000', saleAllowed: true, purchaseAllowed: false,
      wholePackOnly: true, reason: 'Reviewed mapping' })
    expect(writes[0].path).toBe(`/api/v1/catalog/variants/${variantId}/units/${mappingUnitId}`)
    expect(writes[0].headers.get('If-Match')).toBe('"3"')
    expect(fetch.mock.calls.some(([input, init]) => pathOf(input) === `/api/v1/catalog/variants/${variantId}/units`
      && (init?.method ?? 'GET') === 'GET')).toBe(true)
    expect(client.getQueryCache().getAll().some(query => query.queryKey.includes('variant-tracking'))).toBe(true)
  })

  it('hides mapping selectors unless both manage and unit-manage hints are present', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => readOrThrow(input))
    renderWorkspace({ canManage: true, canManageUnits: false })
    expect(await screen.findByText(/Unit mapping controls are hidden unless both/)).toBeInTheDocument()
    expect(screen.queryByLabelText('Unit ID')).not.toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => pathOf(input) === '/api/v1/catalog/units')).toBe(false)
  })

  it('preserves a manual mapping ID and unrelated inputs when unit lookup fails', async () => {
    let attempts = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/units') {
        attempts += 1
        return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', retryable: true }, 503)
      }
      if (path === `/api/v1/catalog/units/${mappingUnitId}`) return response(unit, 200, { ETag: '"1"' })
      return readOrThrow(input, init)
    })
    renderWorkspace()
    await screen.findByText('No unit mappings are configured.')
    fireEvent.change(screen.getByLabelText('Unit ID'), { target: { value: mappingUnitId } })
    fireEvent.change(screen.getByLabelText('Base factor (decimal string)'), { target: { value: '2.500000' } })
    fireEvent.change(document.getElementById('mapping-reason')!, { target: { value: 'Keep the manual mapping' } })
    fireEvent.click(screen.getByRole('button', { name: 'Choose unit by name' }))
    expect(await screen.findByText('Master results could not be verified. Your current ID is unchanged.')).toBeInTheDocument()
    expect(screen.getByLabelText('Unit ID')).toHaveValue(mappingUnitId)
    expect(screen.getByLabelText('Base factor (decimal string)')).toHaveValue('2.500000')
    expect(document.getElementById('mapping-reason')).toHaveValue('Keep the manual mapping')
    expect(attempts).toBe(1)
    expect(fetch.mock.calls.filter(([input, init]) => pathOf(input).includes(`/variants/${variantId}/units/`) && init?.method === 'PUT')).toHaveLength(0)
  })

  it('retains mapping values when the server rejects a unit that became inactive', async () => {
    let write: { body: Record<string, unknown>; headers: Headers } | undefined
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      if (pathOf(input) === '/api/v1/catalog/units') return response(page())
      if (pathOf(input) === `/api/v1/catalog/variants/${variantId}/units/${mappingUnitId}` && init?.method === 'PUT') {
        write = { body: JSON.parse(String(init.body)) as Record<string, unknown>, headers: new Headers(init.headers) }
        return response({ code: 'INACTIVE_UNIT', message: 'safe' }, 422)
      }
      return readOrThrow(input, init)
    })
    renderWorkspace()
    await screen.findByText('No unit mappings are configured.')
    fireEvent.change(screen.getByLabelText('Base factor (decimal string)'), { target: { value: '5.250000' } })
    fireEvent.change(screen.getByLabelText('Sale allowed'), { target: { value: 'true' } })
    fireEvent.change(screen.getByLabelText('Purchase allowed'), { target: { value: 'false' } })
    fireEvent.change(screen.getByLabelText('Whole pack only'), { target: { value: 'false' } })
    fireEvent.change(document.getElementById('mapping-reason')!, { target: { value: 'Retain rejected mapping' } })
    fireEvent.click(screen.getByRole('button', { name: 'Choose unit by name' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Select this reference' }))
    fireEvent.click(screen.getByRole('button', { name: 'Save mapping' }))

    await waitFor(() => expect(write).toBeDefined())
    expect(write?.body).toEqual({ baseFactor: '5.250000', saleAllowed: true, purchaseAllowed: false,
      wholePackOnly: false, reason: 'Retain rejected mapping' })
    expect(write?.headers.get('If-Match')).toBe('"3"')
    expect(screen.getByLabelText('Unit ID')).toHaveValue(mappingUnitId)
    expect(screen.getByLabelText('Base factor (decimal string)')).toHaveValue('5.250000')
    expect(document.getElementById('mapping-reason')).toHaveValue('Retain rejected mapping')
    expect(fetch.mock.calls.filter(([input, init]) => pathOf(input) === `/api/v1/catalog/variants/${variantId}/units/${mappingUnitId}`
      && init?.method === 'PUT')).toHaveLength(1)
  })

  it('resets mapping and picker state when the variant owner changes', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      if (pathOf(input) === '/api/v1/catalog/units') return response(page())
      return readOrThrow(input)
    })
    renderWorkspace()
    await screen.findByText('No unit mappings are configured.')
    fireEvent.change(screen.getByLabelText('Unit ID'), { target: { value: mappingUnitId } })
    fireEvent.change(document.getElementById('mapping-reason')!, { target: { value: 'Old variant input' } })
    fireEvent.click(screen.getByRole('button', { name: 'Choose unit by name' }))
    expect(await screen.findByText('KG')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value: otherVariantId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open variant' }))
    await screen.findByText(otherVariantId)
    await screen.findByText('No unit mappings are configured.')
    expect(screen.getByLabelText('Unit ID')).toHaveValue('')
    expect(document.getElementById('mapping-reason')).toHaveValue('')
    expect(screen.getByRole('button', { name: 'Choose unit by name' })).toHaveAttribute('aria-expanded', 'false')
  })
})
