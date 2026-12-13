import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { CatalogWorkspace } from './CatalogWorkspace'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 2, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const access: CurrentAccess = {
  userId: context.userId, displayName: context.displayName, authorizedBranches: [],
  permissions: ['catalog.read', 'catalog.manage', 'catalog.units.manage', 'catalog.history.read'],
  fieldCapabilities: [], authorizationEpoch: context.authorizationEpoch,
}
const productId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const variantId = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const otherVariantId = '137ba3d4-a9e2-4dab-8814-fbdd575e1378'
const categoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137f'
const createdCategoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137a'
const childCategoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e1379'
const unitId = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const mappingUnitId = '137ba3d4-a9e2-4dab-8814-fbdd575e137b'
const emptyPage = { items: [], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
const master = { id: categoryId, kind: 'CATEGORY', code: null, names: { en: 'Pantry' }, active: true, version: 0,
  parentId: null, pathIds: [categoryId], manufacturerId: null, dimension: null, precision: null, fractionalAllowed: null }
const variant = { id: variantId, productId, sku: 'RICE-01-1KG', attributes: { size: '1kg' }, baseUnitId: unitId, status: 'DRAFT', version: 0 }
const otherVariant = { ...variant, id: otherVariantId, sku: 'RICE-02-1KG' }
function productDetail(version = 0, name = 'Rice', variants: typeof variant[] = [], nameUr?: string) {
  return { id: productId, sku: 'RICE-01', names: { en: name, ...(nameUr ? { ur: nameUr } : {}) }, description: 'Long grain rice', categoryId,
    manufacturerId: null, brandId: null, status: 'DRAFT', type: 'STOCKED_GOOD', version,
    inventoryPolicy: { trackInventory: true }, variants }
}
function response(body: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...Object.fromEntries(new Headers(headers)) } })
}
const nativeFetch = globalThis.fetch
function installDiscoveryFixture(discoveryRead?: (url: URL) => Response) {
  if (!vi.isMockFunction(globalThis.fetch)) vi.spyOn(globalThis, 'fetch')
  const fetch = vi.mocked(globalThis.fetch)
  const delegate = fetch.getMockImplementation()
  fetch.mockImplementation(async (input, init) => {
    const url = new URL(String(input))
    if (url.pathname === '/api/v1/catalog/products' && (init?.method ?? 'GET') === 'GET') {
      return discoveryRead?.(url) ?? response(emptyPage)
    }
    return delegate ? delegate(input, init) : nativeFetch(input, init)
  })
}
function renderWorkspace(initialAccess: CurrentAccess = access, discoveryRead?: (url: URL) => Response) {
  installDiscoveryFixture(discoveryRead)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  const view = render(<MemoryRouter><QueryClientProvider client={client}>
    <CatalogWorkspace context={context} access={initialAccess} onSignOut={vi.fn()} signOutPending={false} signOutFailed={false} />
  </QueryClientProvider></MemoryRouter>)
  return { client, ...view }
}
function routeOf(input: RequestInfo | URL) {
  return new URL(String(input)).pathname
}
function methodOf(init?: RequestInit) {
  return init?.method ?? 'GET'
}

function barcodeNavigationFixture(status: 'DRAFT' | 'RETIRED' = 'DRAFT', loseAssignmentResponse = false) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const path = routeOf(input)
    if (path === '/api/v1/catalog/categories') return response(emptyPage)
    if (path === '/api/v1/catalog/barcodes/lookup') return response({
      assignment: { id: categoryId, variantId, unitId, symbology: 'UPC_A', rawValue: '036000291452',
        canonicalGtin14: '00036000291452', baseFactor: '1', status },
      productId, productSku: 'RICE-01', productNames: { en: 'Lookup name' }, productStatus: 'DRAFT', productVersion: 99,
      variantSku: 'RICE-01-1KG', variantStatus: 'DRAFT',
    })
    if (path === `/api/v1/catalog/variants/${variantId}/barcodes`) {
      if (methodOf(init) === 'POST' && loseAssignmentResponse) throw new TypeError('Response lost')
      return response({ variantId, productId, version: 3, items: [{ id: categoryId, variantId, unitId, symbology: 'UPC_A',
        rawValue: '036000291452', canonicalGtin14: '00036000291452', baseFactor: '1', status }] }, 200, { ETag: '"3"' })
    }
    if (path === `/api/v1/catalog/variants/${variantId}`) return response(variant, 200, { ETag: '"0"' })
    if (path === `/api/v1/catalog/products/${productId}`) return response(productDetail(3, 'Fresh product', [variant]), 200, { ETag: '"3"' })
    if (path === `/api/v1/catalog/variants/${variantId}/units`) return response({ variantId, productId, version: 3, items: [] }, 200, { ETag: '"3"' })
    if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy`) return response({ variantId, productId, version: 3, policy: null }, 200, { ETag: '"3"' })
    throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
  })
}

async function findBarcode() {
  fireEvent.click(screen.getByRole('button', { name: 'Barcode checker' }))
  fireEvent.change(screen.getByLabelText('Lookup barcode digits'), { target: { value: '0036000291452' } })
  fireEvent.click(screen.getByRole('button', { name: 'Find assignment' }))
  return screen.findByRole('button', { name: 'Open variant setup from barcode' })
}

class TestBroadcastChannel {
  static current: TestBroadcastChannel | null = null
  listener: ((event: MessageEvent<unknown>) => void) | null = null
  closed = false

  constructor(readonly name: string) { TestBroadcastChannel.current = this }
  addEventListener(_type: string, listener: EventListenerOrEventListenerObject) {
    if (typeof listener === 'function') this.listener = listener as (event: MessageEvent<unknown>) => void
  }
  removeEventListener() { this.listener = null }
  postMessage() {}
  close() { this.closed = true }
  receive(data: unknown) { this.listener?.({ data } as MessageEvent<unknown>) }
}

afterEach(() => {
  cleanup()
  TestBroadcastChannel.current = null
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('CatalogWorkspace', () => {
  it.each(['DRAFT', 'RETIRED'] as const)('opens current variant reads from a %s barcode without requiring manage access', async status => {
    const fetch = barcodeNavigationFixture(status)
    renderWorkspace({ ...access, permissions: ['catalog.read', 'barcode.read'] })
    fireEvent.click(await findBarcode())
    await screen.findByText('No unit mappings are configured.')
    expect(screen.getByLabelText('Variant ID')).toHaveValue(variantId)
    expect(screen.getByRole('button', { name: 'Variant setup' })).toHaveFocus()
    expect(screen.queryByText('Lookup name')).not.toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => routeOf(input) === `/api/v1/catalog/products/${productId}`)).toBe(true)
    expect(fetch.mock.calls.filter(([, init]) => !['GET', 'POST'].includes(methodOf(init)))).toHaveLength(0)
    expect(fetch.mock.calls.filter(([, init]) => methodOf(init) === 'POST')).toHaveLength(1)
    expect(screen.queryByRole('button', { name: 'Save mapping' })).not.toBeInTheDocument()
  })

  it.each(['assignment', 'retirement'])('keeps dirty %s inputs when navigation is cancelled and opens only after explicit discard', async kind => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    const fetch = barcodeNavigationFixture()
    renderWorkspace({ ...access, permissions: [...access.permissions, 'barcode.read', 'barcode.manage'] })
    const open = await findBarcode()
    fireEvent.change(screen.getByLabelText('Assignment variant ID'), { target: { value: variantId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open barcode assignments' }))
    await screen.findByLabelText('Assignment reason')
    if (kind === 'retirement') fireEvent.click(await screen.findByRole('button', { name: 'Retire draft assignment' }))
    const reasonLabel = kind === 'retirement' ? 'Retirement reason' : 'Assignment reason'
    fireEvent.change(screen.getByLabelText(reasonLabel), { target: { value: 'Unsaved barcode note' } })
    fireEvent.click(open)
    expect(confirm).toHaveBeenCalledWith('Discard unsaved barcode assignment or retirement edits to open variant setup?')
    expect(screen.getByLabelText(reasonLabel)).toHaveValue('Unsaved barcode note')
    expect(fetch.mock.calls.some(([input]) => routeOf(input) === `/api/v1/catalog/variants/${variantId}`)).toBe(false)
    fireEvent.click(open)
    await screen.findByText('No unit mappings are configured.')
    expect((await screen.findAllByText('Reviewed parent ETag: "3"')).length).toBeGreaterThan(0)
  })

  it('blocks barcode navigation while an assignment outcome is unknown and preserves its original request', async () => {
    const fetch = barcodeNavigationFixture('DRAFT', true)
    const confirm = vi.spyOn(window, 'confirm')
    renderWorkspace({ ...access, permissions: [...access.permissions, 'barcode.read', 'barcode.manage'] })
    const open = await findBarcode()
    fireEvent.change(screen.getByLabelText('Assignment variant ID'), { target: { value: variantId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open barcode assignments' }))
    await screen.findByLabelText('Assignment reason')
    fireEvent.change(screen.getByLabelText('Assignment unit ID'), { target: { value: unitId } })
    fireEvent.change(within(screen.getByRole('region', { name: 'Draft barcode assignments' })).getByLabelText('Barcode digits'),
      { target: { value: '0036000291452' } })
    fireEvent.change(screen.getByLabelText('Assignment reason'), { target: { value: 'Keep uncertain request' } })
    await waitFor(() => expect(screen.getByRole('button', { name: 'Save draft barcode assignment' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Save draft barcode assignment' }))
    await screen.findByRole('heading', { name: 'Command outcome unknown' })
    expect(open).toBeDisabled(); fireEvent.click(open)
    expect(confirm).not.toHaveBeenCalled()
    expect(screen.getByLabelText('Assignment reason')).toHaveValue('Keep uncertain request')
    const writes = fetch.mock.calls.filter(([input, init]) => routeOf(input).endsWith('/barcodes') && methodOf(init) === 'POST')
    expect(writes).toHaveLength(1)
    expect(new Headers(writes[0][1]?.headers).get('If-Match')).toBe('"3"')
    expect(fetch.mock.calls.some(([input]) => routeOf(input) === `/api/v1/catalog/variants/${variantId}`)).toBe(false)
  })

  it('opens barcode checks for readers without validating on navigation', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(emptyPage))
    renderWorkspace({ ...access, permissions: ['catalog.read'] })
    expect(screen.getByRole('link', { name: 'Pricing and promotions' })).toHaveAttribute('href', '/app/pricing')
    fireEvent.click(screen.getByRole('button', { name: 'Barcode checker' }))
    expect(screen.getByRole('heading', { name: 'Check a retail barcode' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Find an assigned barcode' })).not.toBeInTheDocument()
    expect(fetch.mock.calls.every(([input]) => !String(input).includes('/barcodes/validate'))).toBe(true)
  })

  it('shows administrative barcode lookup only with the barcode read grant', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(emptyPage))
    renderWorkspace({ ...access, permissions: ['catalog.read', 'barcode.read'] })
    fireEvent.click(screen.getByRole('button', { name: 'Barcode checker' }))
    expect(screen.getByRole('heading', { name: 'Find an assigned barcode' })).toBeInTheDocument()
    expect(fetch.mock.calls.every(([input]) => !String(input).includes('/barcodes/lookup'))).toBe(true)
  })

  it('hides barcode checks when only management is granted', () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(emptyPage))
    renderWorkspace({ ...access, permissions: ['catalog.manage'] })
    expect(screen.queryByRole('button', { name: 'Barcode checker' })).not.toBeInTheDocument()
  })

  it('invalidates active discovery only after a confirmed write and never offers replay for its failed read', async () => {
    let discoveryReads = 0
    let productWrites = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path === '/api/v1/catalog/categories' && methodOf(init) === 'GET') return response(emptyPage)
      if (path === '/api/v1/catalog/products' && methodOf(init) === 'POST') {
        productWrites += 1
        return response({ id: productId, version: 0, status: 'DRAFT' }, 201, { ETag: '"0"' })
      }
      if (path === `/api/v1/catalog/products/${productId}`) return response(productDetail(), 200, { ETag: '"0"' })
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace(access, () => {
      discoveryReads += 1
      if (discoveryReads === 2) {
        return response({ code: 'CATALOG_SEARCH_UNAVAILABLE', message: 'safe', retryable: true }, 503)
      }
      return response(emptyPage)
    })
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    expect(await screen.findByText('No draft products matched the submitted search.')).toBeInTheDocument()
    expect(discoveryReads).toBe(1)
    fireEvent.change(screen.getByLabelText('Merchant SKU'), { target: { value: 'NEW-RICE' } })
    fireEvent.change(screen.getByLabelText('English name'), { target: { value: 'Rice' } })
    fireEvent.change(screen.getByLabelText('Category ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))

    expect(await screen.findByDisplayValue('Rice')).toBeInTheDocument()
    expect(await screen.findByText('Product discovery could not be verified. Your filters and current editor values are unchanged.'))
      .toBeInTheDocument()
    expect(productWrites).toBe(1)
    expect(discoveryReads).toBe(2)
    expect(screen.queryByRole('heading', { name: 'Command outcome unknown' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Replay identical command' })).not.toBeInTheDocument()
    expect(fetch.mock.calls.filter(([input, init]) => routeOf(input) === '/api/v1/catalog/products' && methodOf(init) === 'POST'))
      .toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: 'Refresh catalog' }))
    expect(await screen.findByText('No draft products matched the submitted search.')).toBeInTheDocument()
    expect(discoveryReads).toBe(3)
  })

  it('opens a matched variant through its independent variant and parent detail reads', async () => {
    const matchedVariant = { ...variant, productId, id: variantId }
    const row = {
      id: productId, sku: 'RICE-01', names: { en: 'Rice' }, status: 'DRAFT', type: 'STOCKED_GOOD', categoryId,
      manufacturerId: null, brandId: null, variants: [matchedVariant], matchType: 'EXACT_VARIANT_SKU',
    }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path === `/api/v1/catalog/variants/${variantId}`) return response(matchedVariant, 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/products/${productId}`) return response(productDetail(3, 'Rice', [matchedVariant]), 200,
        { ETag: '"3"' })
      if (path === `/api/v1/catalog/variants/${variantId}/units`) {
        return response({ variantId, productId, version: 3, items: [] }, 200, { ETag: '"3"' })
      }
      if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy`) {
        return response({ variantId, productId, version: 3, policy: null }, 200, { ETag: '"3"' })
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace(access, () => response({ ...emptyPage, items: [row] }))
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    expect(await screen.findByText('Rice')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Open matched variant' }))

    expect(await screen.findByText('No unit mappings are configured.')).toBeInTheDocument()
    expect(screen.getByLabelText('Variant ID')).toHaveValue(variantId)
    expect(screen.getByRole('button', { name: 'Variant setup' })).toHaveFocus()
    expect((await screen.findAllByText('Reviewed parent ETag: "3"')).length).toBeGreaterThan(0)
    expect(fetch.mock.calls.some(([input]) => routeOf(input) === `/api/v1/catalog/variants/${variantId}`)).toBe(true)
    expect(fetch.mock.calls.some(([input]) => routeOf(input) === `/api/v1/catalog/products/${productId}`)).toBe(true)
  })

  it('creates a category with an idempotency key and refreshes only the bounded page/detail', async () => {
    let created = false
    const createdMaster = { ...master, id: createdCategoryId, names: { en: 'Dry goods' } }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response({ ...emptyPage, items: created ? [master, createdMaster] : [master] })
      if (path.endsWith('/categories') && methodOf(init) === 'POST') {
        created = true
        return response({ id: createdCategoryId, version: 0, status: 'ACTIVE' }, 201, { ETag: '"0"' })
      }
      if (path.endsWith(`/categories/${createdCategoryId}`)) return response(createdMaster, 200, { ETag: '"0"' })
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    await screen.findByText('Pantry')
    fireEvent.change(screen.getByLabelText('Category name'), { target: { value: 'Dry goods' } })
    fireEvent.click(screen.getByRole('button', { name: 'Create master' }))

    expect(await screen.findByText('Dry goods')).toBeInTheDocument()
    const createCall = fetch.mock.calls.find(([input, init]) => routeOf(input).endsWith('/categories') && methodOf(init) === 'POST')!
    const headers = new Headers(createCall[1]?.headers)
    expect(headers.get('X-CSRF-Token')).toBe('csrf-secret')
    expect(headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/i)
    expect(JSON.parse(String(createCall[1]?.body))).toEqual({ name: 'Dry goods', parentId: null })
    expect(fetch.mock.calls.every(([input]) => !routeOf(input).includes('/products?'))).toBe(true)
  })

  it('navigates category parents explicitly and resets the hierarchy to roots', async () => {
    const child = { ...master, id: childCategoryId, names: { en: 'Subcategory' }, parentId: categoryId, pathIds: [categoryId, childCategoryId] }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname.endsWith('/categories') && methodOf(init) === 'GET') {
        return response({ ...emptyPage, items: url.searchParams.get('parentId') === categoryId ? [child] : [master] })
      }
      if (url.pathname.endsWith(`/categories/${categoryId}`)) return response(master, 200, { ETag: '"0"' })
      throw new Error(`Unexpected request: ${methodOf(init)} ${url.pathname}`)
    })
    renderWorkspace()
    await screen.findByText('Pantry')
    fireEvent.click(screen.getByRole('button', { name: 'Browse child categories' }))
    expect(await screen.findByText('Subcategory')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => new URL(String(input)).searchParams.get('parentId') === categoryId)).toBe(true)
    fireEvent.click(screen.getByRole('button', { name: 'Root categories' }))
    expect(await screen.findByText('Pantry')).toBeInTheDocument()
  })

  it('creates a draft product and variant using the parent product ETag, then opens the returned variant ID', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path.endsWith('/products') && methodOf(init) === 'POST') return response({ id: productId, version: 0, status: 'DRAFT' }, 201, { ETag: '"0"' })
      if (path === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'GET') return response(productDetail(0), 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/products/${productId}/variants` && methodOf(init) === 'POST') return response({ id: variantId, version: 0, status: 'DRAFT' }, 201, { ETag: '"0"' })
      if (path === `/api/v1/catalog/variants/${variantId}`) return response(variant, 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/variants/${variantId}/units`) return response({ variantId, productId, version: 1, items: [] }, 200, { ETag: '"1"' })
      if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy`) return response({ variantId, productId, version: 1, policy: null }, 200, { ETag: '"1"' })
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Merchant SKU'), { target: { value: 'RICE-01' } })
    fireEvent.change(screen.getByLabelText('English name'), { target: { value: 'Rice' } })
    fireEvent.change(screen.getByLabelText('Category ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))
    await screen.findByText('Long grain rice')
    fireEvent.click(screen.getByRole('button', { name: 'Add draft variant' }))
    fireEvent.change(screen.getByLabelText('Variant SKU'), { target: { value: 'RICE-01-1KG' } })
    fireEvent.change(screen.getByLabelText('Base unit ID'), { target: { value: unitId } })
    fireEvent.change(screen.getByLabelText('Size (optional)'), { target: { value: '1kg' } })
    fireEvent.click(screen.getByRole('button', { name: 'Create variant' }))

    expect(await screen.findByText('Variant setup')).toBeInTheDocument()
    expect(await screen.findByText('RICE-01-1KG')).toBeInTheDocument()
    const createVariantCall = fetch.mock.calls.find(([input, init]) => routeOf(input).endsWith('/variants') && methodOf(init) === 'POST')!
    expect(new Headers(createVariantCall[1]?.headers).get('If-Match')).toBe('"0"')
    expect(JSON.parse(String(createVariantCall[1]?.body))).toMatchObject({
      sku: 'RICE-01-1KG', baseUnitId: unitId, attributes: { size: '1kg' },
    })
  })

  it('replays an unknown command with the identical body and key, and blocks no write behind a fresh key', async () => {
    let attempts = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path.endsWith('/products') && methodOf(init) === 'POST') {
        attempts += 1
        if (attempts === 1) return response({ code: 'CATALOG_UNAVAILABLE', message: 'not rendered', fieldErrors: [], correlationId: categoryId, retryable: true }, 503)
        return response({ id: productId, version: 0, status: 'DRAFT' }, 201, { ETag: '"0"' })
      }
      if (path === `/api/v1/catalog/products/${productId}`) return response(productDetail(), 200, { ETag: '"0"' })
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Merchant SKU'), { target: { value: 'RICE-01' } })
    fireEvent.change(screen.getByLabelText('English name'), { target: { value: 'Rice' } })
    fireEvent.change(screen.getByLabelText('Category ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))
    expect(await screen.findByRole('heading', { name: 'Command outcome unknown' })).toBeInTheDocument()
    const first = fetch.mock.calls.find(([input, init]) => routeOf(input).endsWith('/products') && methodOf(init) === 'POST')!
    fireEvent.click(screen.getByRole('button', { name: 'Replay identical command' }))
    await screen.findByText('Long grain rice')
    const productCalls = fetch.mock.calls.filter(([input, init]) => routeOf(input).endsWith('/products') && methodOf(init) === 'POST')
    expect(productCalls).toHaveLength(2)
    expect(JSON.parse(String(productCalls[0][1]?.body))).toEqual(JSON.parse(String(productCalls[1][1]?.body)))
    expect(new Headers(productCalls[0][1]?.headers).get('Idempotency-Key'))
      .toBe(new Headers(productCalls[1][1]?.headers).get('Idempotency-Key'))
    expect(attempts).toBe(2)
    expect(first).toBeDefined()
  })

  it('preserves edited values after a stale-version response until an explicit reload', async () => {
    let productReads = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'GET') {
        productReads += 1
        return response(productDetail(productReads > 1 ? 4 : 3, productReads > 1 ? 'Server changed name' : 'Rice', [],
          productReads > 1 ? 'سرور نے نام بدلا' : 'چاول'), 200,
          { ETag: productReads > 1 ? '"4"' : '"3"' })
      }
      if (path === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'PATCH') {
        return response({ code: 'VERSION_CONFLICT', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: false }, 412)
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Product ID'), { target: { value: productId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open product' }))
    await screen.findByText('Long grain rice')
    fireEvent.change(document.getElementById('edit-product-name')!, { target: { value: 'My reviewed edit' } })
    fireEvent.change(document.getElementById('edit-product-name-ur')!, { target: { value: 'میرا جائزہ' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed label' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))
    expect(await screen.findByText(/The version changed/)).toBeInTheDocument()
    expect(document.getElementById('edit-product-name')).toHaveValue('My reviewed edit')
    expect(document.getElementById('edit-product-name-ur')).toHaveValue('میرا جائزہ')
    fireEvent.click(screen.getByRole('button', { name: 'Reload latest revision' }))
    await waitFor(() => expect(document.getElementById('edit-product-name')).toHaveValue('Server changed name'))
    await waitFor(() => expect(document.getElementById('edit-product-name-ur')).toHaveValue('سرور نے نام بدلا'))
    expect(productReads).toBeGreaterThanOrEqual(2)
    const patchCall = fetch.mock.calls.find(([input, init]) => routeOf(input).endsWith(`/products/${productId}`) && methodOf(init) === 'PATCH')!
    expect(new Headers(patchCall[1]?.headers).get('If-Match')).toBe('"3"')
    expect(JSON.parse(String(patchCall[1]?.body))).toMatchObject({ names: { en: 'My reviewed edit', ur: 'میرا جائزہ' } })
  })

  it('prompts for cross-tab changes, keeps product edits through refresh, and adopts a new baseline only on reviewed reload', async () => {
    vi.stubGlobal('BroadcastChannel', TestBroadcastChannel)
    let revision = 3
    let serverName = 'Rice'
    let serverNameUr = 'چاول'
    let productReads = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'GET') {
        productReads += 1
        return response(productDetail(revision, serverName, [], serverNameUr), 200, { ETag: `"${revision}"` })
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Product ID'), { target: { value: productId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open product' }))
    await screen.findByDisplayValue('Rice')
    fireEvent.change(document.getElementById('edit-product-name')!, { target: { value: 'My reviewed edit' } })
    fireEvent.change(document.getElementById('edit-product-name-ur')!, { target: { value: 'میرا جائزہ' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed name' } })

    revision = 4
    serverName = 'Server changed name'
    serverNameUr = 'سرور نے نام بدلا'
    const readsBeforeNotification = productReads
    act(() => TestBroadcastChannel.current?.receive({ type: 'catalog-invalidated', version: 1 }))
    expect(await screen.findByText(/Catalog changes were reported from another tab/)).toBeInTheDocument()
    expect(productReads).toBe(readsBeforeNotification)
    const refreshButtons = screen.getAllByRole('button', { name: 'Refresh catalog' })
    fireEvent.click(refreshButtons[0])
    await waitFor(() => expect(productReads).toBe(readsBeforeNotification + 1))
    expect(document.getElementById('edit-product-name')).toHaveValue('My reviewed edit')
    expect(document.getElementById('edit-product-name-ur')).toHaveValue('میرا جائزہ')
    expect(screen.getByText('Reviewed product ETag: "3"')).toBeInTheDocument()
    expect(screen.queryByText(/Catalog changes were reported from another tab/)).not.toBeInTheDocument()

    act(() => TestBroadcastChannel.current?.receive({ type: 'catalog-invalidated', version: 1 }))
    fireEvent.click(await screen.findByRole('button', { name: 'Reload reviewed forms' }))
    await waitFor(() => expect(document.getElementById('edit-product-name')).toHaveValue('Server changed name'))
    await waitFor(() => expect(document.getElementById('edit-product-name-ur')).toHaveValue('سرور نے نام بدلا'))
    expect(screen.getByText('Reviewed product ETag: "4"')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => routeOf(input) === `/api/v1/catalog/products/${productId}`)).toBe(true)
  })

  it('keeps reviewed values and ETags when a requested reviewed reload fails', async () => {
    vi.stubGlobal('BroadcastChannel', TestBroadcastChannel)
    let productReads = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'GET') {
        productReads += 1
        if (productReads === 2) return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', fieldErrors: [],
          correlationId: categoryId, retryable: true }, 503)
        const revision = productReads === 1 ? 3 : 4
        return response(productDetail(revision, revision === 3 ? 'Rice' : 'Server latest', [],
          revision === 3 ? 'چاول' : 'نیا سرور نام'), 200, { ETag: `"${revision}"` })
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Product ID'), { target: { value: productId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open product' }))
    await screen.findByDisplayValue('Rice')
    fireEvent.change(document.getElementById('edit-product-name')!, { target: { value: 'Keep this edit' } })
    fireEvent.change(document.getElementById('edit-product-name-ur')!, { target: { value: 'یہ تبدیلی رکھیں' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed carefully' } })
    act(() => TestBroadcastChannel.current?.receive({ type: 'catalog-invalidated', version: 1 }))
    fireEvent.click(await screen.findByRole('button', { name: 'Reload reviewed forms' }))

    expect(await screen.findByText(/Catalog refresh failed/)).toBeInTheDocument()
    expect(document.getElementById('edit-product-name')).toHaveValue('Keep this edit')
    expect(document.getElementById('edit-product-name-ur')).toHaveValue('یہ تبدیلی رکھیں')
    expect(screen.getByText('Reviewed product ETag: "3"')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save descriptive changes' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Reload reviewed forms' })).toBeEnabled()

    fireEvent.click(screen.getByRole('button', { name: 'Reload reviewed forms' }))
    await waitFor(() => expect(document.getElementById('edit-product-name')).toHaveValue('Server latest'))
    await waitFor(() => expect(document.getElementById('edit-product-name-ur')).toHaveValue('نیا سرور نام'))
    expect(screen.getByText('Reviewed product ETag: "4"')).toBeInTheDocument()
    expect(fetch.mock.calls.filter(([input]) => routeOf(input) === `/api/v1/catalog/products/${productId}`)).toHaveLength(3)
  })

  it('keeps an unknown command intact when another tab reports catalog changes', async () => {
    vi.stubGlobal('BroadcastChannel', TestBroadcastChannel)
    let createAttempts = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path.endsWith('/products') && methodOf(init) === 'POST') {
        createAttempts += 1
        return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: true }, 503)
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Merchant SKU'), { target: { value: 'RICE-01' } })
    fireEvent.change(screen.getByLabelText('English name'), { target: { value: 'Rice' } })
    fireEvent.change(screen.getByLabelText('Category ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))
    expect(await screen.findByRole('heading', { name: 'Command outcome unknown' })).toBeInTheDocument()

    act(() => TestBroadcastChannel.current?.receive({ type: 'catalog-invalidated', version: 1 }))
    expect(await screen.findByText(/Catalog changes were reported from another tab/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Command outcome unknown' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Replay identical command' })).toBeEnabled()
    expect(screen.getAllByRole('button', { name: 'Refresh catalog' }).every(button => (button as HTMLButtonElement).disabled)).toBe(true)
    expect(createAttempts).toBe(1)
    expect(fetch.mock.calls.filter(([input, init]) => routeOf(input).endsWith('/products') && methodOf(init) === 'POST')).toHaveLength(1)
  })

  it('replays an unknown bilingual product edit with the identical body, key, and reviewed ETag', async () => {
    let currentProduct = productDetail(3, 'Rice', [], 'چاول')
    let attempts = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'GET') {
        return response(currentProduct, 200, { ETag: `"${currentProduct.version}"` })
      }
      if (path === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'PATCH') {
        attempts += 1
        if (attempts === 1) return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', fieldErrors: [],
          correlationId: categoryId, retryable: true }, 503)
        const body = JSON.parse(String(init?.body)) as { names: { en: string; ur: string } }
        currentProduct = productDetail(4, body.names.en, [], body.names.ur)
        return response({ id: productId, version: 4, status: 'UPDATED' }, 200, { ETag: '"4"' })
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Product ID'), { target: { value: productId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open product' }))
    await screen.findByText('Long grain rice')
    fireEvent.change(document.getElementById('edit-product-name')!, { target: { value: 'Reviewed English' } })
    fireEvent.change(document.getElementById('edit-product-name-ur')!, { target: { value: 'جائزہ شدہ اردو' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed bilingual names' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))
    expect(await screen.findByRole('heading', { name: 'Command outcome unknown' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Replay identical command' }))
    await waitFor(() => expect(attempts).toBe(2))

    const writes = fetch.mock.calls.filter(([input, init]) => routeOf(input) === `/api/v1/catalog/products/${productId}`
      && methodOf(init) === 'PATCH')
    expect(writes).toHaveLength(2)
    expect(JSON.parse(String(writes[0][1]?.body))).toEqual(JSON.parse(String(writes[1][1]?.body)))
    expect(JSON.parse(String(writes[0][1]?.body))).toMatchObject({ names: { en: 'Reviewed English', ur: 'جائزہ شدہ اردو' } })
    expect(new Headers(writes[0][1]?.headers).get('Idempotency-Key'))
      .toBe(new Headers(writes[1][1]?.headers).get('Idempotency-Key'))
    expect(new Headers(writes[0][1]?.headers).get('If-Match')).toBe('"3"')
    expect(new Headers(writes[1][1]?.headers).get('If-Match')).toBe('"3"')
  })

  it('paginates product history with the server cursor instead of implying the first page is complete', async () => {
    const historyEntry = (id: string, action: string, version: number) => ({
      id, at: '2026-10-29T12:00:00Z', actorRef: { sourceType: 'USER', sourceId: categoryId, readable: false },
      action, safeReason: null, fromVersion: version === 0 ? null : version - 1, toVersion: version, changes: [],
    })
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (url.pathname === `/api/v1/catalog/products/${productId}` && methodOf(init) === 'GET') {
        return response(productDetail(), 200, { ETag: '"0"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}/history`) {
        return response({ ...emptyPage, items: url.searchParams.has('cursor')
          ? [historyEntry(childCategoryId, 'UPDATED', 1)] : [historyEntry(categoryId, 'CREATED', 0)],
        nextCursor: url.searchParams.has('cursor') ? null : 'next-history-cursor' })
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${url.pathname}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Draft products' }))
    fireEvent.change(screen.getByLabelText('Product ID'), { target: { value: productId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open product' }))
    await screen.findByText('Long grain rice')
    fireEvent.click(screen.getByRole('button', { name: 'Show product history' }))
    expect(await screen.findByText('CREATED')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next history page' }))
    expect(await screen.findByText('UPDATED')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => new URL(String(input)).searchParams.get('cursor') === 'next-history-cursor')).toBe(true)
    expect(screen.getByRole('button', { name: 'Previous history page' })).toBeEnabled()
  })

  it('replaces mapping and tracking policy with successive parent ETags and keeps decimal factors as strings', async () => {
    let revision = 3
    let mappings: Record<string, unknown>[] = []
    let savedPolicy: Record<string, unknown> | null = null
    const mappingId = '137ba3d4-a9e2-4dab-8814-fbdd575e137b'
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path === `/api/v1/catalog/variants/${variantId}`) return response(variant, 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/products/${productId}`) return response(productDetail(revision, 'Rice', [variant]), 200, { ETag: `"${revision}"` })
      if (path === `/api/v1/catalog/variants/${variantId}/units` && methodOf(init) === 'GET') {
        return response({ variantId, productId, version: revision, items: mappings }, 200, { ETag: `"${revision}"` })
      }
      if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy` && methodOf(init) === 'GET') {
        return response({ variantId, productId, version: revision, policy: savedPolicy }, 200, { ETag: `"${revision}"` })
      }
      if (path === `/api/v1/catalog/variants/${variantId}/units/${mappingUnitId}` && methodOf(init) === 'PUT') {
        revision = 4
        mappings = [{ id: mappingId, variantId, unitId: mappingUnitId, baseFactor: '12.500000', saleAllowed: true,
          purchaseAllowed: true, wholePackOnly: false, historicalUsed: false, version: 0 }]
        return response({ id: productId, version: revision, status: 'DRAFT' }, 200, { ETag: '"4"' })
      }
      if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy` && methodOf(init) === 'PUT') {
        revision = 5
        const body = JSON.parse(String(init?.body)) as Record<string, unknown>
        savedPolicy = { id: mappingId, variantId, ...body, historicalUsed: false, version: 0 }
        return response({ id: productId, version: revision, status: 'DRAFT' }, 200, { ETag: '"5"' })
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Variant setup' }))
    fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value: variantId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open variant' }))
    await screen.findByText('No unit mappings are configured.')
    await screen.findByLabelText('Unit ID')
    await screen.findByText('3 · ETag "3"')
    fireEvent.change(screen.getByLabelText('Unit ID'), { target: { value: mappingUnitId } })
    fireEvent.change(screen.getByLabelText('Base factor (decimal string)'), { target: { value: '12.500000' } })
    fireEvent.change(screen.getByLabelText('Sale allowed'), { target: { value: 'true' } })
    fireEvent.change(screen.getByLabelText('Purchase allowed'), { target: { value: 'true' } })
    fireEvent.change(screen.getByLabelText('Whole pack only'), { target: { value: 'false' } })
    fireEvent.change(document.getElementById('mapping-reason')!, { target: { value: 'Reviewed unit factor' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save mapping' }))
    expect(await screen.findByText(/1 unit = 12\.500000 base units/)).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Base kind'), { target: { value: 'MASS' } })
    fireEvent.change(screen.getByLabelText('Tracking mode'), { target: { value: 'LOT' } })
    fireEvent.change(screen.getByLabelText('Expiry required'), { target: { value: 'true' } })
    fireEvent.change(screen.getByLabelText('Minimum remaining days on receipt'), { target: { value: '5' } })
    fireEvent.change(screen.getByLabelText('Near-expiry warning days'), { target: { value: '30' } })
    fireEvent.change(screen.getByLabelText('Variable weight'), { target: { value: 'false' } })
    fireEvent.change(document.getElementById('tracking-reason')!, { target: { value: 'Reviewed batch tracking' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save tracking policy' }))
    await screen.findByText('Saved policy v0.')

    const mappingCall = fetch.mock.calls.find(([input, init]) => routeOf(input).includes('/units/') && methodOf(init) === 'PUT')!
    const trackingCall = fetch.mock.calls.find(([input, init]) => routeOf(input).endsWith('/tracking-policy') && methodOf(init) === 'PUT')!
    expect(new Headers(mappingCall[1]?.headers).get('If-Match')).toBe('"3"')
    expect(JSON.parse(String(mappingCall[1]?.body))).toMatchObject({ baseFactor: '12.500000', saleAllowed: true })
    expect(new Headers(trackingCall[1]?.headers).get('If-Match')).toBe('"4"')
    expect(JSON.parse(String(trackingCall[1]?.body))).toMatchObject({
      baseKind: 'MASS', trackingMode: 'LOT', expiryRequired: true, minimumRemainingDays: 5,
      nearExpiryDays: 30, variableWeight: false, reason: 'Reviewed batch tracking', shelfLifeDays: null,
    })
  })

  it('retains independent mapping and tracking ETags and dirty values through background reads', async () => {
    let serverRevision = 3
    let mappingReads = 0
    let trackingReads = 0
    const writes: { path: string; headers: Headers }[] = []
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path === `/api/v1/catalog/variants/${variantId}`) return response(variant, 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/products/${productId}`) {
        return response(productDetail(serverRevision, 'Rice', [variant]), 200, { ETag: `"${serverRevision}"` })
      }
      if (path === `/api/v1/catalog/variants/${variantId}/units` && methodOf(init) === 'GET') {
        mappingReads += 1
        const version = mappingReads === 1 ? 3 : serverRevision
        return response({ variantId, productId, version, items: [] }, 200, { ETag: `"${version}"` })
      }
      if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy` && methodOf(init) === 'GET') {
        trackingReads += 1
        const version = trackingReads === 1 ? 2 : serverRevision
        return response({ variantId, productId, version, policy: null }, 200, { ETag: `"${version}"` })
      }
      if (path.includes(`/api/v1/catalog/variants/${variantId}/units/`) && init?.method === 'PUT') {
        writes.push({ path, headers: new Headers(init.headers) })
        return response({ code: 'VERSION_CONFLICT', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: false }, 412)
      }
      if (path.endsWith('/tracking-policy') && init?.method === 'PUT') {
        writes.push({ path, headers: new Headers(init.headers) })
        return response({ code: 'VERSION_CONFLICT', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: false }, 412)
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    const { client } = renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Variant setup' }))
    fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value: variantId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open variant' }))
    await screen.findByText('No unit mappings are configured.')
    await screen.findByLabelText('Unit ID')
    fireEvent.change(screen.getByLabelText('Unit ID'), { target: { value: mappingUnitId } })
    fireEvent.change(screen.getByLabelText('Base factor (decimal string)'), { target: { value: '12.500000' } })
    fireEvent.change(screen.getByLabelText('Sale allowed'), { target: { value: 'true' } })
    fireEvent.change(screen.getByLabelText('Purchase allowed'), { target: { value: 'false' } })
    fireEvent.change(screen.getByLabelText('Whole pack only'), { target: { value: 'false' } })
    fireEvent.change(document.getElementById('mapping-reason')!, { target: { value: 'Keep mapping edit' } })
    fireEvent.change(screen.getByLabelText('Base kind'), { target: { value: 'MASS' } })
    fireEvent.change(screen.getByLabelText('Tracking mode'), { target: { value: 'LOT' } })
    fireEvent.change(screen.getByLabelText('Expiry required'), { target: { value: 'true' } })
    fireEvent.change(screen.getByLabelText('Minimum remaining days on receipt'), { target: { value: '5' } })
    fireEvent.change(screen.getByLabelText('Near-expiry warning days'), { target: { value: '30' } })
    fireEvent.change(screen.getByLabelText('Variable weight'), { target: { value: 'false' } })
    fireEvent.change(document.getElementById('tracking-reason')!, { target: { value: 'Keep tracking edit' } })

    serverRevision = 4
    await act(async () => {
      await client.refetchQueries({ queryKey: ['catalog', context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch],
        type: 'active' }, { throwOnError: true })
    })
    expect(screen.getByLabelText('Unit ID')).toHaveValue(mappingUnitId)
    expect(document.getElementById('mapping-reason')).toHaveValue('Keep mapping edit')
    expect(document.getElementById('tracking-reason')).toHaveValue('Keep tracking edit')
    expect(screen.getByText('Reviewed parent ETag: "3"')).toBeInTheDocument()
    expect(screen.getByText('Reviewed parent ETag: "2"')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Save mapping' }))
    await waitFor(() => expect(writes).toHaveLength(1))
    fireEvent.click(screen.getByRole('button', { name: 'Save tracking policy' }))
    await waitFor(() => expect(writes).toHaveLength(2))
    expect(writes[0].headers.get('If-Match')).toBe('"3"')
    expect(writes[1].headers.get('If-Match')).toBe('"2"')
    expect(document.getElementById('mapping-reason')).toHaveValue('Keep mapping edit')
    expect(document.getElementById('tracking-reason')).toHaveValue('Keep tracking edit')
    expect(fetch.mock.calls.some(([input]) => routeOf(input).endsWith('/tracking-policy'))).toBe(true)
  })

  it('clears variant-specific inputs and aborts a late conversion preview when the variant changes', async () => {
    let previewSignal: AbortSignal | undefined
    let resolvePreview: ((value: Response) => void) | undefined
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = routeOf(input)
      if (path.endsWith('/categories') && methodOf(init) === 'GET') return response(emptyPage)
      if (path === `/api/v1/catalog/variants/${variantId}`) return response(variant, 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/variants/${otherVariantId}`) return response(otherVariant, 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/products/${productId}`) return response(productDetail(0, 'Rice', [variant, otherVariant]), 200, { ETag: '"0"' })
      if (path === `/api/v1/catalog/variants/${variantId}/units` || path === `/api/v1/catalog/variants/${otherVariantId}/units`) {
        const requestedVariant = path.includes(otherVariantId) ? otherVariantId : variantId
        return response({ variantId: requestedVariant, productId, version: 0, items: [] }, 200, { ETag: '"0"' })
      }
      if (path === `/api/v1/catalog/variants/${variantId}/tracking-policy` || path === `/api/v1/catalog/variants/${otherVariantId}/tracking-policy`) {
        const requestedVariant = path.includes(otherVariantId) ? otherVariantId : variantId
        return response({ variantId: requestedVariant, productId, version: 0, policy: null }, 200, { ETag: '"0"' })
      }
      if (path.endsWith('/conversion')) {
        previewSignal = init?.signal as AbortSignal
        return new Promise(resolve => { resolvePreview = resolve })
      }
      throw new Error(`Unexpected request: ${methodOf(init)} ${path}`)
    })
    renderWorkspace()
    fireEvent.click(screen.getByRole('button', { name: 'Variant setup' }))
    fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value: variantId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open variant' }))
    await screen.findByText('No unit mappings are configured.')
    await screen.findByLabelText('Unit ID')
    fireEvent.change(screen.getByLabelText('Unit ID'), { target: { value: mappingUnitId } })
    fireEvent.change(document.getElementById('mapping-reason')!, { target: { value: 'Old variant draft' } })
    fireEvent.change(screen.getByLabelText('Mapped unit ID'), { target: { value: mappingUnitId } })
    fireEvent.change(screen.getByLabelText('Quantity (decimal text)'), { target: { value: '1' } })
    fireEvent.click(screen.getByRole('button', { name: 'Preview conversion' }))
    await waitFor(() => expect(previewSignal).toBeDefined())

    fireEvent.change(screen.getByLabelText('Variant ID'), { target: { value: otherVariantId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open variant' }))
    await screen.findByText(otherVariantId)
    await screen.findByText('No unit mappings are configured.')
    await screen.findByLabelText('Unit ID')
    expect(previewSignal?.aborted).toBe(true)
    expect(screen.getByLabelText('Unit ID')).toHaveValue('')
    expect(document.getElementById('mapping-reason')).toHaveValue('')

    await act(async () => {
      resolvePreview?.(response({ variantId, productId, version: 0, mappingId: mappingUnitId, mappingVersion: 0,
        unitId: mappingUnitId, baseUnitId: unitId, quantity: '1', baseFactor: '12', baseQuantity: '12' }))
      await new Promise(resolve => setTimeout(resolve, 0))
    })
    expect(screen.queryByText(/base units \(exact server preview\)/)).not.toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => routeOf(input).endsWith('/conversion'))).toBe(true)
  })

  it('fails closed without catalog grants', () => {
    renderWorkspace({ ...access, permissions: [] })
    expect(screen.getByText('Your current access does not include a catalog capability.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Create master' })).not.toBeInTheDocument()
  })
})
