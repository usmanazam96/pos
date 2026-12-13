import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { Master } from '../../api/catalog'
import { CurrentAccess } from '../../api/currentAccess'
import { ProductWorkspace } from './ProductWorkspace'
import { useCatalogCommands } from './useCatalogCommands'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 2, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const access: CurrentAccess = {
  userId: context.userId, displayName: context.displayName, authorizedBranches: [],
  permissions: ['catalog.read', 'catalog.manage'], fieldCapabilities: [], authorizationEpoch: context.authorizationEpoch,
}
const productId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const categoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137f'
const selectedCategoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const manufacturerId = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const brandId = '137ba3d4-a9e2-4dab-8814-fbdd575e137b'
const unitId = '137ba3d4-a9e2-4dab-8814-fbdd575e137a'
const variantId = '137ba3d4-a9e2-4dab-8814-fbdd575e1379'
const product = {
  id: productId, sku: 'RICE-01', names: { ur: 'چاول' }, description: '', categoryId, manufacturerId: null, brandId: null,
  status: 'DRAFT', type: 'STOCKED_GOOD', version: 1, inventoryPolicy: {}, variants: [],
}
const emptyDiscoveryPage = { items: [], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
function discoveryItem(id: string, sku: string, name: string, variants: unknown[] = []) {
  return { id, sku, names: { en: name }, status: 'DRAFT', type: 'STOCKED_GOOD', categoryId,
    manufacturerId: null, brandId: null, variants, matchType: 'BROWSE' }
}
function response(body: unknown, headers: HeadersInit = {}, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...Object.fromEntries(new Headers(headers)) } })
}
const nativeFetch = globalThis.fetch
function installDiscoveryFixture(discoveryPage: unknown = emptyDiscoveryPage) {
  if (!vi.isMockFunction(globalThis.fetch)) vi.spyOn(globalThis, 'fetch')
  const fetch = vi.mocked(globalThis.fetch)
  const delegate = fetch.getMockImplementation()
  fetch.mockImplementation(async (input, init) => {
    const url = new URL(String(input))
    if (url.pathname === '/api/v1/catalog/products' && (init?.method ?? 'GET') === 'GET') return response(discoveryPage)
    return delegate ? delegate(input, init) : nativeFetch(input, init)
  })
}
function discoveryPage(items: unknown[]) {
  return { items, nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
}
function discoveryResult(id: string, sku: string, name: string, variants: unknown[] = []) {
  return { id, sku, names: { en: name }, status: 'DRAFT', type: 'STOCKED_GOOD', categoryId,
    manufacturerId: null, brandId: null, variants, matchType: 'BROWSE' }
}
function ProductWorkspaceHarness({ reloadToken = 0, onOpenVariant = vi.fn() }: {
  reloadToken?: number
  onOpenVariant?: (id: string) => void
} = {}) {
  const commands = useCatalogCommands(context)
  return <ProductWorkspace context={context} access={access} canRead canManage commands={commands}
    onOpenVariant={onOpenVariant} reloadToken={reloadToken} />
}
function renderWorkspace(options: { discoveryPage?: unknown; onOpenVariant?: (id: string) => void } = {}) {
  installDiscoveryFixture(options.discoveryPage ?? emptyDiscoveryPage)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 }, mutations: { retry: false } } })
  const view = render(<QueryClientProvider client={client}><ProductWorkspaceHarness onOpenVariant={options.onOpenVariant} /></QueryClientProvider>)
  return { client, ...view }
}
function fillRequiredFields() {
  fireEvent.change(screen.getByLabelText('Merchant SKU'), { target: { value: 'RICE-01' } })
  fireEvent.change(screen.getByLabelText('Category ID'), { target: { value: categoryId } })
}
function productDetail(names: Record<string, string>, version = 3) {
  return { ...product, names, description: 'Long grain rice', version }
}
function master(kind: Master['kind'], id: string, name: string, overrides: Partial<Master> = {}): Master {
  return {
    id, kind, code: kind === 'MANUFACTURER' ? 'ACME' : null,
    names: kind === 'MANUFACTURER' ? { display: name, legal: `${name} Ltd` } : { en: name },
    active: true, version: 1, parentId: null, pathIds: kind === 'CATEGORY' ? [id] : [],
    manufacturerId: kind === 'BRAND' ? manufacturerId : null,
    dimension: null, precision: null, fractionalAllowed: null, ...overrides,
  }
}
function masterPage(item: Master) {
  return { items: [item], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
}
async function openProduct() {
  fireEvent.change(screen.getByLabelText('Product ID'), { target: { value: productId } })
  fireEvent.click(screen.getByRole('button', { name: 'Open product' }))
  await screen.findByText('Reviewed product ETag: "3"')
}
async function selectReference(form: HTMLElement, kind: 'category' | 'manufacturer' | 'brand' | 'unit') {
  fireEvent.click(within(form).getByRole('button', { name: `Choose ${kind} by name` }))
  fireEvent.click(await within(form).findByRole('button', { name: 'Select this reference' }))
}

afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('draft product names', () => {
  it('browses the first product page and keeps discovery controls outside the product forms', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    renderWorkspace()
    expect(await screen.findByText('No draft products matched the submitted search.')).toBeInTheDocument()
    const discoveryForm = document.getElementById('product-discovery-q')!.closest('form')!
    const createForm = document.getElementById('new-product-sku')!.closest('form')!
    expect(discoveryForm).not.toBe(createForm)
    expect(discoveryForm.contains(createForm)).toBe(false)
    expect(createForm.contains(discoveryForm)).toBe(false)
    expect(fetch).toHaveBeenCalledOnce()
    expect(new URL(String(fetch.mock.calls[0][0])).pathname).toBe('/api/v1/catalog/products')
  })

  it('requires at least one name and focuses the English name field when both are blank', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    renderWorkspace()
    fillRequiredFields()
    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))

    expect(await screen.findByText('Enter an English name, an Urdu name, or both.')).toBeInTheDocument()
    expect(document.activeElement).toBe(screen.getByLabelText('English name'))
    await waitFor(() => expect(fetch).toHaveBeenCalledOnce())
    expect(new URL(String(fetch.mock.calls[0][0])).pathname).toBe('/api/v1/catalog/products')
    expect(fetch.mock.calls.some(([input, init]) => new URL(String(input)).pathname === '/api/v1/catalog/products'
      && init?.method === 'POST')).toBe(false)
  })

  it('treats opening the selected product from discovery as a non-destructive no-op', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}`) {
        return response(productDetail({ en: 'Rice', ur: 'چاول' }), { ETag: '"3"' })
      }
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    renderWorkspace({ discoveryPage: discoveryPage([discoveryResult(productId, 'RICE-01', 'Rice result')]) })
    await screen.findByText('Rice result')
    await openProduct()
    const editName = screen.getByLabelText('English name', { selector: '#edit-product-name' })
    fireEvent.change(editName, { target: { value: 'My reviewed name' } })

    fireEvent.click(screen.getByRole('button', { name: 'Open product detail' }))

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(editName).toHaveValue('My reviewed name')
    expect(screen.getByText('Reviewed product ETag: "3"')).toBeInTheDocument()
    expect(fetch.mock.calls.filter(([input]) => new URL(String(input)).pathname === `/api/v1/catalog/products/${productId}`))
      .toHaveLength(1)
  })

  it('asks before switching products when descriptive edits are dirty and focuses both confirmation actions', async () => {
    const otherProductId = manufacturerId
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}`) {
        return response(productDetail({ en: 'Rice', ur: 'چاول' }), { ETag: '"3"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${otherProductId}`) {
        return response({ ...productDetail({ en: 'Tea' }, 4), id: otherProductId, sku: 'TEA-1' }, { ETag: '"4"' })
      }
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    renderWorkspace({ discoveryPage: discoveryPage([discoveryResult(otherProductId, 'TEA-1', 'Tea')]) })
    await screen.findByText('Tea')
    await openProduct()
    const editName = screen.getByLabelText('English name', { selector: '#edit-product-name' })
    fireEvent.change(editName, { target: { value: 'My unsaved rice edit' } })
    const resultButton = screen.getByRole('button', { name: 'Open product detail' })
    fireEvent.click(resultButton)

    expect(await screen.findByRole('alertdialog', { name: 'Leave current product edits?' })).toBeInTheDocument()
    expect(editName).toHaveValue('My unsaved rice edit')
    expect(screen.getByText('Reviewed product ETag: "3"')).toBeInTheDocument()
    const keepEditing = screen.getByRole('button', { name: 'Keep editing' })
    expect(keepEditing).toHaveFocus()
    fireEvent.keyDown(screen.getByRole('alertdialog'), { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument())
    await waitFor(() => expect(resultButton).toHaveFocus())
    expect(editName).toHaveValue('My unsaved rice edit')

    fireEvent.click(resultButton)
    expect(await screen.findByRole('alertdialog')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Keep editing' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument())
    fireEvent.click(resultButton)
    fireEvent.click(await screen.findByRole('button', { name: 'Discard and open result' }))
    expect(await screen.findByDisplayValue('Tea')).toBeInTheDocument()
    expect(screen.getByText('Reviewed product ETag: "4"')).toBeInTheDocument()
    expect(screen.getByLabelText('Product ID')).toHaveValue(otherProductId)
    expect(fetch.mock.calls.some(([input]) => new URL(String(input)).pathname === `/api/v1/catalog/products/${otherProductId}`))
      .toBe(true)
  })

  it('confirms dirty create values before a result opens the matched variant workspace', async () => {
    const onOpenVariant = vi.fn()
    const otherProductId = manufacturerId
    const matchedVariant = {
      id: variantId, productId: otherProductId, sku: 'TEA-1-PACK', attributes: { size: 'Pack' },
      baseUnitId: unitId, status: 'DRAFT', version: 0,
    }
    renderWorkspace({
      discoveryPage: discoveryPage([discoveryItem(otherProductId, 'TEA-1', 'Tea', [matchedVariant])]),
      onOpenVariant,
    })
    expect(await screen.findByText('TEA-1-PACK')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Merchant SKU'), { target: { value: 'NEW-RICE' } })
    fireEvent.change(screen.getByLabelText('English name'), { target: { value: 'New rice' } })
    const openVariant = screen.getByRole('button', { name: 'Open matched variant' })
    fireEvent.click(openVariant)
    expect(await screen.findByRole('alertdialog')).toBeInTheDocument()
    expect(onOpenVariant).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Keep editing' }))
    expect(screen.getByLabelText('Merchant SKU')).toHaveValue('NEW-RICE')
    fireEvent.click(openVariant)
    fireEvent.click(await screen.findByRole('button', { name: 'Discard and open result' }))
    expect(onOpenVariant).toHaveBeenCalledWith(variantId)
  })

  it('disables result navigation while a command outcome is unknown', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/products' && init?.method === 'POST') {
        return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', retryable: true }, {}, 503)
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace({ discoveryPage: discoveryPage([discoveryResult(productId, 'RICE-01', 'Rice')]) })
    expect(await screen.findByText('Rice')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Merchant SKU'), { target: { value: 'NEW-RICE' } })
    fireEvent.change(screen.getByLabelText('English name'), { target: { value: 'New rice' } })
    fireEvent.change(screen.getByLabelText('Category ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Open product detail' })).toBeDisabled())
  })

  it.each([
    { english: 'Rice', urdu: '', names: { en: 'Rice' } },
    { english: '', urdu: 'چاول', names: { ur: 'چاول' } },
    { english: 'Rice', urdu: 'چاول', names: { en: 'Rice', ur: 'چاول' } },
  ])('creates a draft with exactly the supplied locale names %#', async ({ english, urdu, names }) => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/products' && init?.method === 'POST') {
        return response({ id: productId, version: 1, status: 'DRAFT' }, { ETag: '"1"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(product, { ETag: '"1"' })
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    fillRequiredFields()
    if (english) fireEvent.change(screen.getByLabelText('English name'), { target: { value: english } })
    if (urdu) fireEvent.change(screen.getByLabelText('Urdu name'), { target: { value: urdu } })
    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))

    await waitFor(() => expect(fetch.mock.calls.some(([input, init]) => new URL(String(input)).pathname === '/api/v1/catalog/products'
      && init?.method === 'POST')).toBe(true))
    const request = fetch.mock.calls.find(([input, init]) => new URL(String(input)).pathname === '/api/v1/catalog/products'
      && init?.method === 'POST')!
    const body = JSON.parse(String(request[1]?.body)) as { names: Record<string, string> }
    expect(body.names).toEqual(names)
    expect(Object.keys(body.names).length).toBe(Object.keys(names).length)
    expect(new Headers(request[1]?.headers).get('X-CSRF-Token')).toBe(context.csrfToken)
    expect(new Headers(request[1]?.headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/i)
      if (!english) expect(body.names).not.toHaveProperty('en')
  })

  it('selects exact category, manufacturer, and brand references in draft creation without changing bilingual fields', async () => {
    const masters = {
      categories: master('CATEGORY', selectedCategoryId, 'Pantry'),
      manufacturers: master('MANUFACTURER', manufacturerId, 'Acme'),
      brands: master('BRAND', brandId, 'Acme Rice'),
    }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/categories' && init?.method !== 'GET') throw new Error('Unexpected category write')
      if (url.pathname === '/api/v1/catalog/categories') return response(masterPage(masters.categories))
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}`) {
        return response(master('CATEGORY', categoryId, 'Previous category'), { ETag: '"1"' })
      }
      if (url.pathname === '/api/v1/catalog/manufacturers') return response(masterPage(masters.manufacturers))
      if (url.pathname === '/api/v1/catalog/brands/compatible') return response(masterPage(masters.brands))
      if (url.pathname === '/api/v1/catalog/products' && init?.method === 'POST') {
        return response({ id: productId, version: 1, status: 'DRAFT' }, { ETag: '"1"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(product, { ETag: '"1"' })
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    fillRequiredFields()
    fireEvent.change(screen.getByLabelText('English name'), { target: { value: 'Rice' } })
    fireEvent.change(screen.getByLabelText('Urdu name'), { target: { value: 'چاول' } })
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Bilingual draft description' } })
    const createForm = document.getElementById('new-product-sku')!.closest('form')!

    await selectReference(createForm, 'category')
    await selectReference(createForm, 'manufacturer')
    await selectReference(createForm, 'brand')
    const brandQuery = new URL(String(fetch.mock.calls.find(([input]) => new URL(String(input)).pathname === '/api/v1/catalog/brands/compatible')![0]))
    expect(brandQuery.searchParams.get('manufacturerId')).toBe(manufacturerId)
    expect(screen.getByLabelText('Category ID')).toHaveValue(selectedCategoryId)
    expect(screen.getByLabelText('Manufacturer ID (optional)')).toHaveValue(manufacturerId)
    expect(screen.getByLabelText('Brand ID (optional)')).toHaveValue(brandId)
    expect(screen.getByLabelText('English name')).toHaveValue('Rice')
    expect(screen.getByLabelText('Urdu name')).toHaveValue('چاول')
    expect(screen.getByLabelText('Description')).toHaveValue('Bilingual draft description')

    fireEvent.click(screen.getByRole('button', { name: 'Create draft product' }))
    await waitFor(() => expect(fetch.mock.calls.some(([input, init]) => new URL(String(input)).pathname === '/api/v1/catalog/products'
      && init?.method === 'POST')).toBe(true))
    const request = fetch.mock.calls.find(([input, init]) => new URL(String(input)).pathname === '/api/v1/catalog/products'
      && init?.method === 'POST')!
    expect(JSON.parse(String(request[1]?.body))).toEqual({
      sku: 'RICE-01', names: { en: 'Rice', ur: 'چاول' }, description: 'Bilingual draft description',
      categoryId: selectedCategoryId, manufacturerId, brandId, type: 'STOCKED_GOOD',
    })
  })

  it('initializes locale fields independently and submits the full reviewed names map', async () => {
    const patches: { body: Record<string, unknown>; headers: Headers }[] = []
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}` && init?.method === 'PATCH') {
        patches.push({ body: JSON.parse(String(init.body)) as Record<string, unknown>, headers: new Headers(init.headers) })
        return response({ id: productId, version: 4, status: 'DRAFT' }, { ETag: '"4"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(productDetail({ en: 'Rice', ur: 'چاول' }), { ETag: '"3"' })
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    expect(screen.getByLabelText('English name', { selector: '#edit-product-name' })).toHaveValue('Rice')
    expect(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' })).toHaveValue('چاول')
    fireEvent.change(screen.getByLabelText('English name', { selector: '#edit-product-name' }), { target: { value: 'Rice reviewed' } })
    fireEvent.change(screen.getByLabelText('Description', { selector: '#edit-product-description' }), { target: { value: 'Reviewed description' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed bilingual names' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))

    await waitFor(() => expect(patches).toHaveLength(1))
    expect(patches[0].body).toEqual({
      names: { en: 'Rice reviewed', ur: 'چاول' }, description: 'Reviewed description', categoryId,
      manufacturerId: null, brandId: null, reason: 'Reviewed bilingual names',
    })
    expect(patches[0].headers.get('If-Match')).toBe('"3"')
    expect(patches[0].headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/i)
    expect(fetch.mock.calls.some(([input, init]) => new URL(String(input)).pathname.endsWith('/products') && init?.method === 'POST')).toBe(false)
  })

  it('uses classification pickers in descriptive edits and keeps the reviewed ETag and unrelated values', async () => {
    const selected = {
      categories: master('CATEGORY', selectedCategoryId, 'Pantry'),
      manufacturers: master('MANUFACTURER', manufacturerId, 'Acme'),
      brands: master('BRAND', brandId, 'Acme Rice'),
    }
    let detail = { ...productDetail({ en: 'Rice', ur: 'چاول' }), categoryId, manufacturerId: null, brandId: null }
    let revision = 3
    const patches: { body: Record<string, unknown>; headers: Headers }[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/categories') return response(masterPage(selected.categories))
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}`) {
        return response(master('CATEGORY', categoryId, 'Existing category'), { ETag: '"1"' })
      }
      if (url.pathname === '/api/v1/catalog/manufacturers') return response(masterPage(selected.manufacturers))
      if (url.pathname === '/api/v1/catalog/brands/compatible') return response(masterPage(selected.brands))
      if (url.pathname === `/api/v1/catalog/products/${productId}` && init?.method === 'PATCH') {
        const body = JSON.parse(String(init.body)) as Record<string, unknown>
        patches.push({ body, headers: new Headers(init.headers) })
        detail = { ...detail, ...body, categoryId: body.categoryId as string, version: revision + 1 }
        revision += 1
        return response({ id: productId, version: revision, status: 'DRAFT' }, { ETag: `"${revision}"` })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) {
        return response({ ...detail, version: revision }, { ETag: `"${revision}"` })
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    const editForm = document.getElementById('edit-product-name')!.closest('form')!
    fireEvent.change(screen.getByLabelText('English name', { selector: '#edit-product-name' }), { target: { value: 'Reviewed rice' } })
    fireEvent.change(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' }), { target: { value: 'جائزہ چاول' } })
    fireEvent.change(screen.getByLabelText('Description', { selector: '#edit-product-description' }), { target: { value: 'Reviewed descriptive text' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed classification' } })

    await selectReference(editForm, 'category')
    await selectReference(editForm, 'manufacturer')
    await selectReference(editForm, 'brand')
    expect(screen.getByLabelText('Category ID', { selector: '#edit-product-category' })).toHaveValue(selectedCategoryId)
    expect(screen.getByLabelText('Manufacturer ID (optional)', { selector: '#edit-product-manufacturer' })).toHaveValue(manufacturerId)
    expect(screen.getByLabelText('Brand ID (optional)', { selector: '#edit-product-brand' })).toHaveValue(brandId)
    expect(screen.getByLabelText('English name', { selector: '#edit-product-name' })).toHaveValue('Reviewed rice')
    expect(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' })).toHaveValue('جائزہ چاول')
    expect(screen.getByLabelText('Description', { selector: '#edit-product-description' })).toHaveValue('Reviewed descriptive text')
    expect(screen.getAllByText('Reviewed product ETag: "3"').length).toBeGreaterThan(0)

    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))
    await waitFor(() => expect(patches).toHaveLength(1))
    expect(patches[0].body).toEqual({
      names: { en: 'Reviewed rice', ur: 'جائزہ چاول' }, description: 'Reviewed descriptive text',
      categoryId: selectedCategoryId, manufacturerId, brandId, reason: 'Reviewed classification',
    })
    expect(patches[0].headers.get('If-Match')).toBe('"3"')
  })

  it('does not copy an Urdu-only product name into English when editing', async () => {
    let submittedNames: unknown
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}` && init?.method === 'PATCH') {
        submittedNames = (JSON.parse(String(init.body)) as { names: unknown }).names
        return response({ id: productId, version: 4, status: 'DRAFT' }, { ETag: '"4"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(productDetail({ ur: 'صرف اردو' }), { ETag: '"3"' })
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    expect(screen.getByLabelText('English name', { selector: '#edit-product-name' })).toHaveValue('')
    expect(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' })).toHaveValue('صرف اردو')
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed Urdu label' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))

    await waitFor(() => expect(submittedNames).toEqual({ ur: 'صرف اردو' }))
    expect(fetch.mock.calls.filter(([input, init]) => new URL(String(input)).pathname === `/api/v1/catalog/products/${productId}`
      && init?.method === 'PATCH')).toHaveLength(1)
  })

  it.each([
    { clear: 'English name', selector: '#edit-product-name', names: { ur: 'چاول' } },
    { clear: 'Urdu name', selector: '#edit-product-name-ur', names: { en: 'Rice' } },
  ])('omits a cleared $clear translation while retaining the other locale', async ({ clear, selector, names }) => {
    let submittedNames: unknown
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}` && init?.method === 'PATCH') {
        submittedNames = (JSON.parse(String(init.body)) as { names: unknown }).names
        return response({ id: productId, version: 4, status: 'DRAFT' }, { ETag: '"4"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(productDetail({ en: 'Rice', ur: 'چاول' }), { ETag: '"3"' })
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    fireEvent.change(screen.getByLabelText(clear, { selector }), { target: { value: '' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: `Remove ${clear}` } })
    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))

    await waitFor(() => expect(submittedNames).toEqual(names))
    expect(fetch.mock.calls.filter(([input, init]) => new URL(String(input)).pathname === `/api/v1/catalog/products/${productId}`
      && init?.method === 'PATCH')).toHaveLength(1)
  })

  it('rejects removal of both translations without making a command', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(productDetail({ en: 'Rice', ur: 'چاول' }), { ETag: '"3"' })
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    fireEvent.change(screen.getByLabelText('English name', { selector: '#edit-product-name' }), { target: { value: '' } })
    fireEvent.change(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' }), { target: { value: '' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Remove all names' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))

    expect(await screen.findByText('Enter an English name, an Urdu name, or both.')).toBeInTheDocument()
    expect(document.activeElement).toBe(screen.getByLabelText('English name', { selector: '#edit-product-name' }))
    expect(fetch.mock.calls.some(([, init]) => init?.method === 'PATCH')).toBe(false)
  })

  it('retains both edited names and the reviewed ETag through a refresh and stale rejection', async () => {
    let revision = 3
    let names = { en: 'Rice', ur: 'چاول' }
    let patch: { body: Record<string, unknown>; headers: Headers } | undefined
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/categories') return response(masterPage(master('CATEGORY', selectedCategoryId, 'Pantry')))
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}`) {
        return response(master('CATEGORY', categoryId, 'Existing category'), { ETag: '"1"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}` && init?.method === 'PATCH') {
        patch = { body: JSON.parse(String(init.body)) as Record<string, unknown>, headers: new Headers(init.headers) }
        return response({ code: 'VERSION_CONFLICT', message: 'safe', retryable: false }, {}, 412)
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(productDetail(names, revision), { ETag: `"${revision}"` })
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    const { client } = renderWorkspace()
    await openProduct()
    const editForm = document.getElementById('edit-product-name')!.closest('form')!
    await selectReference(editForm, 'category')
    fireEvent.change(screen.getByLabelText('English name', { selector: '#edit-product-name' }), { target: { value: 'My English review' } })
    fireEvent.change(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' }), { target: { value: 'میرا اردو جائزہ' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed both labels' } })

    revision = 4
    names = { en: 'Server English', ur: 'سرور اردو' }
    await act(async () => {
      await client.refetchQueries({ queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId,
        context.authorizationEpoch, 'product', productId] })
    })
    expect(screen.getByLabelText('English name', { selector: '#edit-product-name' })).toHaveValue('My English review')
    expect(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' })).toHaveValue('میرا اردو جائزہ')
    expect(screen.getByLabelText('Category ID', { selector: '#edit-product-category' })).toHaveValue(selectedCategoryId)
    expect(screen.getAllByText('Reviewed product ETag: "3"').length).toBeGreaterThan(0)

    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))
    await waitFor(() => expect(patch).toBeDefined())
    expect(patch?.body).toMatchObject({ names: { en: 'My English review', ur: 'میرا اردو جائزہ' }, categoryId: selectedCategoryId })
    expect(patch?.headers.get('If-Match')).toBe('"3"')
    expect(screen.getByLabelText('English name', { selector: '#edit-product-name' })).toHaveValue('My English review')
    expect(screen.getByLabelText('Urdu name', { selector: '#edit-product-name-ur' })).toHaveValue('میرا اردو جائزہ')
    expect(fetch.mock.calls.filter(([input, init]) => new URL(String(input)).pathname === `/api/v1/catalog/products/${productId}`
      && init?.method === 'PATCH')).toHaveLength(1)
  })

  it('retains the UUID and unrelated edits when reference lookup fails and the reviewed write is stale', async () => {
    let patch: { body: Record<string, unknown>; headers: Headers } | undefined
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/categories') {
        return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', retryable: true }, {}, 503)
      }
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}`) {
        return response(master('CATEGORY', categoryId, 'Existing category'), { ETag: '"1"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}` && init?.method === 'PATCH') {
        patch = { body: JSON.parse(String(init.body)) as Record<string, unknown>, headers: new Headers(init.headers) }
        return response({ code: 'VERSION_CONFLICT', message: 'safe', retryable: false }, {}, 412)
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) {
        return response(productDetail({ en: 'Rice', ur: 'چاول' }), { ETag: '"3"' })
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    const editForm = document.getElementById('edit-product-name')!.closest('form')!
    fireEvent.change(screen.getByLabelText('English name', { selector: '#edit-product-name' }), { target: { value: 'My reviewed name' } })
    fireEvent.change(screen.getByLabelText('Description', { selector: '#edit-product-description' }), { target: { value: 'Keep this description' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed despite lookup failure' } })
    fireEvent.click(within(editForm).getByRole('button', { name: 'Choose category by name' }))
    expect(await screen.findByText('Master results could not be verified. Your current ID is unchanged.')).toBeInTheDocument()
    expect(screen.getByLabelText('Category ID', { selector: '#edit-product-category' })).toHaveValue(categoryId)

    fireEvent.click(screen.getByRole('button', { name: 'Save descriptive changes' }))
    await waitFor(() => expect(patch).toBeDefined())
    expect(patch?.body).toEqual({
      names: { en: 'My reviewed name', ur: 'چاول' }, description: 'Keep this description', categoryId,
      manufacturerId: null, brandId: null, reason: 'Reviewed despite lookup failure',
    })
    expect(patch?.headers.get('If-Match')).toBe('"3"')
    expect(screen.getByLabelText('Category ID', { selector: '#edit-product-category' })).toHaveValue(categoryId)
    expect(screen.getByLabelText('English name', { selector: '#edit-product-name' })).toHaveValue('My reviewed name')
    expect(screen.getByLabelText('Description', { selector: '#edit-product-description' })).toHaveValue('Keep this description')
    expect(fetch.mock.calls.filter(([input, init]) => new URL(String(input)).pathname === `/api/v1/catalog/products/${productId}`
      && init?.method === 'PATCH')).toHaveLength(1)
  })

  it('retains a selected base-unit UUID and variant values when the server rejects an inactive unit', async () => {
    const unit = master('UNIT', unitId, 'Kilogram', { code: 'KG', names: {}, dimension: 'MASS', precision: 3, fractionalAllowed: true })
    let variantPost: { body: Record<string, unknown>; headers: Headers } | undefined
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/units') return response(masterPage(unit))
      if (url.pathname === `/api/v1/catalog/products/${productId}/variants` && init?.method === 'POST') {
        variantPost = { body: JSON.parse(String(init.body)) as Record<string, unknown>, headers: new Headers(init.headers) }
        return response({ code: 'INACTIVE_BASE_UNIT', message: 'safe' }, {}, 422)
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(productDetail({ en: 'Rice' }), { ETag: '"3"' })
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    fireEvent.click(screen.getByRole('button', { name: 'Add draft variant' }))
    const variantForm = document.getElementById('variant-sku')!.closest('form')!
    fireEvent.change(screen.getByLabelText('Variant SKU'), { target: { value: 'RICE-01-KG' } })
    fireEvent.change(screen.getByLabelText('Size (optional)'), { target: { value: 'Medium' } })
    await selectReference(variantForm, 'unit')
    fireEvent.click(screen.getByRole('button', { name: 'Create variant' }))

    await waitFor(() => expect(variantPost).toBeDefined())
    expect(variantPost?.body).toEqual({ sku: 'RICE-01-KG', baseUnitId: unitId, attributes: { size: 'Medium' } })
    expect(variantPost?.headers.get('If-Match')).toBe('"3"')
    expect(screen.getByLabelText('Base unit ID')).toHaveValue(unitId)
    expect(screen.getByLabelText('Variant SKU')).toHaveValue('RICE-01-KG')
    expect(screen.getByLabelText('Size (optional)')).toHaveValue('Medium')
    expect(fetch.mock.calls.filter(([input, init]) => new URL(String(input)).pathname === `/api/v1/catalog/products/${productId}/variants`
      && init?.method === 'POST')).toHaveLength(1)
  })

  it('selects a base unit without changing variant attributes or the reviewed parent ETag', async () => {
    const unit = master('UNIT', unitId, 'Kilogram', { code: 'KG', names: {}, dimension: 'MASS', precision: 3, fractionalAllowed: true })
    let revision = 3
    const variantPosts: { body: Record<string, unknown>; headers: Headers }[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/units') return response(masterPage(unit))
      if (url.pathname === `/api/v1/catalog/products/${productId}/variants` && init?.method === 'POST') {
        variantPosts.push({ body: JSON.parse(String(init.body)) as Record<string, unknown>, headers: new Headers(init.headers) })
        revision += 1
        return response({ id: variantId, version: 0, status: 'DRAFT' }, { ETag: '"0"' })
      }
      if (url.pathname === `/api/v1/catalog/products/${productId}`) {
        return response(productDetail({ en: 'Rice', ur: 'چاول' }, revision), { ETag: `"${revision}"` })
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    await openProduct()
    fireEvent.click(screen.getByRole('button', { name: 'Add draft variant' }))
    const variantForm = document.getElementById('variant-sku')!.closest('form')!
    fireEvent.change(screen.getByLabelText('Variant SKU'), { target: { value: 'RICE-01-LARGE' } })
    fireEvent.change(screen.getByLabelText('Size (optional)'), { target: { value: 'Large' } })
    fireEvent.change(screen.getByLabelText('Color (optional)'), { target: { value: 'Red' } })
    await selectReference(variantForm, 'unit')
    expect(screen.getByLabelText('Base unit ID')).toHaveValue(unitId)
    expect(screen.getByLabelText('Variant SKU')).toHaveValue('RICE-01-LARGE')
    expect(screen.getByLabelText('Size (optional)')).toHaveValue('Large')
    expect(screen.getByLabelText('Color (optional)')).toHaveValue('Red')
    expect(screen.getAllByText('Reviewed product ETag: "3"').length).toBeGreaterThan(0)

    fireEvent.click(screen.getByRole('button', { name: 'Create variant' }))
    await waitFor(() => expect(variantPosts).toHaveLength(1))
    expect(variantPosts[0].body).toEqual({
      sku: 'RICE-01-LARGE', baseUnitId: unitId, attributes: { size: 'Large', color: 'Red' },
    })
    expect(variantPosts[0].headers.get('If-Match')).toBe('"3"')
  })

  it('clears base-unit picker browsing state after a successful reviewed-form reload', async () => {
    const unit = master('UNIT', unitId, 'Kilogram', { code: 'KG', names: {}, dimension: 'MASS', precision: 3, fractionalAllowed: true })
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/units') return response(masterPage(unit))
      if (url.pathname === `/api/v1/catalog/products/${productId}`) return response(productDetail({ en: 'Rice' }), { ETag: '"3"' })
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    const { client, rerender } = renderWorkspace()
    await openProduct()
    fireEvent.click(screen.getByRole('button', { name: 'Add draft variant' }))
    const variantForm = document.getElementById('variant-sku')!.closest('form')!
    fireEvent.click(within(variantForm).getByRole('button', { name: 'Choose unit by name' }))
    expect(await screen.findByText('KG')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Search this page type'), { target: { value: 'stale query' } })

    rerender(<QueryClientProvider client={client}><ProductWorkspaceHarness reloadToken={1} /></QueryClientProvider>)
    await waitFor(() => expect(screen.getByLabelText('Search this page type')).toHaveValue(''))
    expect(screen.getByLabelText('Variant SKU')).toHaveValue('')
    expect(screen.getByLabelText('Base unit ID')).toHaveValue('')
    expect(screen.getAllByText('Reviewed product ETag: "3"').length).toBeGreaterThan(0)
    expect(fetch.mock.calls.some(([input]) => new URL(String(input)).pathname === '/api/v1/catalog/units')).toBe(true)
  })

  it('renders each available name with its language and direction and treats markup as plain text', async () => {
    const lessThan = String.fromCharCode(60)
    const greaterThan = String.fromCharCode(62)
    const english = `${lessThan}img src=x onerror=alert(1)${greaterThan}Rice`
    const urdu = `چاول ${lessThan}script${greaterThan}alert(1)${lessThan}/script${greaterThan}`
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}`) {
        return response(productDetail({ en: english, ur: urdu }), { ETag: '"3"' })
      }
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    const { container } = renderWorkspace()
    await openProduct()

    const englishName = screen.getByText(english)
    const urduName = screen.getByText(urdu)
    expect(englishName).toHaveAttribute('lang', 'en')
    expect(englishName).toHaveAttribute('dir', 'ltr')
    expect(urduName).toHaveAttribute('lang', 'ur')
    expect(urduName).toHaveAttribute('dir', 'rtl')
    expect(container.querySelector('img, script')).toBeNull()
    expect(container.querySelector('.catalog-detail-card bdi[dir="ltr"] code')).toHaveTextContent(productId)
    expect(screen.getByText('RICE-01').closest('bdi')).toHaveAttribute('dir', 'ltr')
  })

  it('shows an Urdu-only detail without an invented English name row', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === `/api/v1/catalog/products/${productId}`) {
        return response(productDetail({ ur: 'صرف اردو' }), { ETag: '"3"' })
      }
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    const { container } = renderWorkspace()
    await openProduct()

    const detail = container.querySelector('.catalog-detail-card')!
    expect(detail.querySelector('bdi[lang="en"]')).toBeNull()
    expect(detail.querySelector('bdi[lang="ur"]')).toHaveTextContent('صرف اردو')
    expect(detail.querySelector('bdi[lang="ur"]')).toHaveAttribute('dir', 'rtl')
  })
})
