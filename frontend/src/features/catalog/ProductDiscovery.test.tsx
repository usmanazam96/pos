import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { ProductDiscoveryItem } from '../../api/catalog'
import { ProductDiscovery } from './ProductDiscovery'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 2, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const productId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const variantId = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const categoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137f'
const emptyPage = { items: [], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
const variantItem: ProductDiscoveryItem = {
  id: productId, sku: '00042', names: { en: 'Coffee beans', ur: 'کافی\u200cبین' }, status: 'DRAFT', type: 'STOCKED_GOOD',
  categoryId, manufacturerId: null, brandId: null,
  variants: [{ id: variantId, productId, sku: '00042-A', attributes: { size: 'A' }, baseUnitId: categoryId, status: 'DRAFT', version: 0 }],
  matchType: 'EXACT_PRODUCT_SKU',
}
const rootItem: ProductDiscoveryItem = {
  id: '137ba3d4-a9e2-4dab-8814-fbdd575e137c', sku: 'ROOT-1', names: { en: 'Loose item' }, status: 'DRAFT',
  type: 'NON_STOCK_SERVICE', categoryId, manufacturerId: null, brandId: null, variants: [], matchType: 'BROWSE',
}
function response(body: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...Object.fromEntries(new Headers(headers)) } })
}
function page(items: ProductDiscoveryItem[], nextCursor: string | null = null) {
  return { items, nextCursor, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
}
function pathOf(input: RequestInfo | URL) { return new URL(String(input)).pathname }
function renderDiscovery(options: {
  context?: BrowserContext
  canRead?: boolean
  canManage?: boolean
  onOpenProduct?: (id: string) => void
  onOpenVariant?: (id: string) => void
} = {}) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  const view = render(<QueryClientProvider client={client}>
    <ProductDiscovery context={options.context ?? context} canRead={options.canRead ?? true} canManage={options.canManage ?? true}
      onOpenProduct={options.onOpenProduct} onOpenVariant={options.onOpenVariant} />
  </QueryClientProvider>)
  return { client, ...view }
}

afterEach(() => {
  cleanup()
  Object.defineProperty(window.navigator, 'onLine', { configurable: true, value: true })
  window.dispatchEvent(new Event('online'))
  onlineManager.setOnline(true)
  vi.restoreAllMocks()
})

describe('product discovery', () => {
  it('submits a literal part number, labels exact/prefix variants, and waits for an explicit selection', async () => {
    const secondVariantId='137ba3d4-a9e2-4dab-8814-fbdd575e137b'
    const exact: ProductDiscoveryItem={...variantItem,matchType:'EXACT_PART_NUMBER'}
    const prefix: ProductDiscoveryItem={...variantItem,matchType:'PART_NUMBER_PREFIX',variants:[{...variantItem.variants[0],id:secondVariantId,sku:'00042-B'}]}
    const openVariant=vi.fn(),openProduct=vi.fn()
    const fetch=vi.spyOn(globalThis,'fetch').mockImplementation(async input=>{
      const url=new URL(String(input));return response(url.searchParams.has('q')?page([exact,prefix]):emptyPage)
    })
    renderDiscovery({onOpenVariant:openVariant,onOpenProduct:openProduct})
    await screen.findByText('No draft products matched the submitted search.')
    fireEvent.change(screen.getByLabelText('Name, exact SKU or manufacturer part number'),{target:{value:'00012-aB%_!'}})
    expect(fetch).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByRole('button',{name:'Search products'}))
    await screen.findByText('Exact manufacturer part number');await screen.findByText('Manufacturer part number starts with query')
    expect(new URL(String(fetch.mock.calls.at(-1)![0])).searchParams.get('q')).toBe('00012-aB%_!')
    expect(openVariant).not.toHaveBeenCalled();expect(openProduct).not.toHaveBeenCalled()
    fireEvent.click(screen.getAllByRole('button',{name:'Open matched variant'})[1])
    expect(openVariant).toHaveBeenCalledWith(secondVariantId,expect.any(HTMLButtonElement))
  })

  it('browses initially, applies draft filters only on submit, renders bilingual text, and resets explicitly', async () => {
    const openProduct = vi.fn()
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname !== '/api/v1/catalog/products') throw new Error(`Unexpected request: ${url.pathname}`)
      return url.searchParams.get('q') === 'spare'
        ? response(page([variantItem])) : response(emptyPage)
    })
    renderDiscovery({ onOpenProduct: openProduct })
    expect(await screen.findByText('No draft products matched the submitted search.')).toBeInTheDocument()
    expect(screen.getByText('Searching CATALOG · DRAFT only.')).toBeInTheDocument()
    expect(String(fetch.mock.calls[0][0])).toContain('/api/v1/catalog/products?context=CATALOG&status=DRAFT&limit=20')

    fireEvent.change(screen.getByLabelText('Name, exact SKU or manufacturer part number'), { target: { value: 'spare' } })
    fireEvent.change(screen.getByLabelText('Category ID (exact)'), { target: { value: categoryId } })
    expect(fetch).toHaveBeenCalledOnce()
    fireEvent.keyDown(screen.getByLabelText('Name, exact SKU or manufacturer part number'), { key: 'Enter', code: 'Enter', charCode: 13 })
    expect(await screen.findByText('Coffee beans')).toBeInTheDocument()
    const urdu = screen.getByText('کافی\u200cبین')
    expect(urdu).toHaveAttribute('lang', 'ur')
    expect(urdu).toHaveAttribute('dir', 'rtl')
    expect(screen.getByText('00042').closest('bdi')).toHaveAttribute('dir', 'ltr')
    expect(screen.getByText('Exact product SKU')).toBeInTheDocument()
    expect(screen.getByText('Draft results are administrative identities only. They include no prices, stock levels, or trading eligibility.')).toBeInTheDocument()
    const columns = [...document.querySelectorAll('.catalog-discovery-identifiers dt')].map(node => node.textContent).join(' ')
    expect(columns).not.toMatch(/price|stock/i)
    expect(openProduct).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Open product detail' }))
    expect(openProduct).toHaveBeenCalledWith(productId, expect.any(HTMLElement))
    expect(fetch.mock.calls[1]?.[0] && String(fetch.mock.calls[1][0])).toContain(`categoryId=${categoryId}`)

    fireEvent.change(screen.getByLabelText('Name, exact SKU or manufacturer part number'), { target: { value: '😀'.repeat(129) } })
    expect(screen.getByLabelText('Name, exact SKU or manufacturer part number')).toHaveValue('😀'.repeat(128))
    fireEvent.click(screen.getByRole('button', { name: 'Reset search' }))
    expect(await screen.findByText('No draft products matched the submitted search.')).toBeInTheDocument()
    expect(screen.getByLabelText('Name, exact SKU or manufacturer part number')).toHaveValue('')
    expect(screen.getByLabelText('Category ID (exact)')).toHaveValue('')
  })

  it('pages through one bounded result page at a time and supports previous navigation', async () => {
    const requests: URL[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      requests.push(url)
      if (url.pathname !== '/api/v1/catalog/products') throw new Error(`Unexpected request: ${url.pathname}`)
      return url.searchParams.has('cursor') ? response(page([rootItem])) : response(page([variantItem], 'next-cursor'))
    })
    renderDiscovery({ onOpenVariant: vi.fn() })
    expect(await screen.findByText('Coffee beans')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByText('Loose item')).toBeInTheDocument()
    expect(screen.queryByText('Coffee beans')).not.toBeInTheDocument()
    expect(screen.getByText('No variant; product root is searchable.')).toBeInTheDocument()
    expect(requests[1].searchParams.get('cursor')).toBe('next-cursor')
    fireEvent.click(screen.getByRole('button', { name: 'Previous page' }))
    expect(await screen.findByText('Coffee beans')).toBeInTheDocument()
    expect(requests[2].searchParams.has('cursor')).toBe(false)
  })

  it('aborts superseded reads and never displays their late responses', async () => {
    let firstSignal: AbortSignal | undefined
    let resolveFirst: ((value: Response) => void) | undefined
    const pendingFirst = new Promise<Response>(resolve => { resolveFirst = resolve })
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname !== '/api/v1/catalog/products') throw new Error(`Unexpected request: ${url.pathname}`)
      if (!url.searchParams.has('q')) return response(page([variantItem]))
      if (url.searchParams.get('q') === 'first') {
        firstSignal = init?.signal as AbortSignal
        return pendingFirst
      }
      return response(page([rootItem]))
    })
    renderDiscovery()
    expect(await screen.findByText('Coffee beans')).toBeInTheDocument()
    const query = screen.getByLabelText('Name, exact SKU or manufacturer part number')
    fireEvent.change(query, { target: { value: 'first' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search products' }))
    await waitFor(() => expect(firstSignal).toBeDefined())
    expect(await screen.findByText('Loading one bounded product page…')).toBeInTheDocument()
    expect(screen.queryByText('Coffee beans')).not.toBeInTheDocument()
    fireEvent.change(query, { target: { value: 'second' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search products' }))
    expect(await screen.findByText('Loose item')).toBeInTheDocument()
    await waitFor(() => expect(firstSignal?.aborted).toBe(true))

    await act(async () => {
      resolveFirst?.(response(page([variantItem])))
      await new Promise(resolve => setTimeout(resolve, 0))
    })
    expect(screen.queryByText('Coffee beans')).not.toBeInTheDocument()
    expect(screen.getByText('Loose item')).toBeInTheDocument()
  })

  it('aborts the active read when the discovery panel unmounts', async () => {
    let activeSignal: AbortSignal | undefined
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      activeSignal = init?.signal as AbortSignal
      return new Promise<Response>(() => {})
    })
    const view = renderDiscovery()
    await waitFor(() => expect(activeSignal).toBeDefined())
    view.unmount()
    expect(activeSignal?.aborted).toBe(true)
  })

  it('hides verified rows when the device goes offline', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(page([rootItem])))
    renderDiscovery()
    expect(await screen.findByText('Loose item')).toBeInTheDocument()
    window.dispatchEvent(new Event('offline'))
    expect(await screen.findByText('Product discovery is paused while this device is offline. Submitted filters are retained.'))
      .toBeInTheDocument()
    expect(screen.queryByText('Loose item')).not.toBeInTheDocument()
  })

  it('does not search without both permission hints', () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    renderDiscovery({ canRead: true, canManage: false })
    expect(screen.getByText('Product discovery requires both organization catalog reading and management access.')).toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
  })

  it('renders names as plain text and keeps identifiers isolated from the Urdu label', async () => {
    const hostileText = '<img src=x onerror=alert(1)>Rice'
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(page([{ ...rootItem, names: { en: hostileText, ur: 'صرف نام' } }])))
    const view = renderDiscovery()
    expect(await screen.findByText(hostileText)).toBeInTheDocument()
    expect(view.container.querySelector('img')).toBeNull()
    expect(screen.getByText('صرف نام')).toHaveAttribute('dir', 'rtl')
    expect(screen.getByText('ROOT-1').closest('bdi')).toHaveAttribute('dir', 'ltr')
    expect(fetch).toHaveBeenCalledOnce()
  })

  it('uses verified scope in its query key and restarts draft and cursor state when scope changes', async () => {
    const requests: URL[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      requests.push(url)
      if (url.pathname !== '/api/v1/catalog/products') throw new Error(`Unexpected request: ${url.pathname}`)
      return url.searchParams.get('q') === 'coffee' ? response(page([variantItem])) : response(page([rootItem]))
    })
    const { client, rerender } = renderDiscovery()
    expect(await screen.findByText('Loose item')).toBeInTheDocument()
    const query = screen.getByLabelText('Name, exact SKU or manufacturer part number')
    fireEvent.change(query, { target: { value: 'coffee' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search products' }))
    expect(await screen.findByText('Coffee beans')).toBeInTheDocument()
    const newContext = { ...context, authorizationEpoch: context.authorizationEpoch + 1 }
    rerender(<QueryClientProvider client={client}><ProductDiscovery context={newContext} canRead canManage /></QueryClientProvider>)
    expect(await screen.findByText('Loose item')).toBeInTheDocument()
    expect(screen.getByLabelText('Name, exact SKU or manufacturer part number')).toHaveValue('')
    expect(requests).toHaveLength(3)
    expect(requests[2].searchParams.has('q')).toBe(false)
  })

  it('shows denied, unavailable, throttled and offline states with explicit recovery', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ code: 'FORBIDDEN', message: 'safe' }, 403))
    renderDiscovery()
    expect(await screen.findByText('Product discovery requires both organization catalog reading and management access.')).toBeInTheDocument()
    expect(globalThis.fetch).toHaveBeenCalledOnce()

    cleanup()
    vi.restoreAllMocks()
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({
      code: 'CATALOG_SEARCH_UNAVAILABLE', message: 'safe', retryable: true,
    }, 503)).mockResolvedValueOnce(response(page([rootItem])))
    renderDiscovery()
    expect(await screen.findByText('Product discovery could not be verified. Your filters and current editor values are unchanged.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Retry search' }))
    expect(await screen.findByText('Loose item')).toBeInTheDocument()
    expect(fetch).toHaveBeenCalledTimes(2)

    cleanup()
    vi.restoreAllMocks()
    const throttledFetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({
      code: 'CATALOG_SEARCH_THROTTLED', message: 'safe', retryable: false,
    }, 429, { 'Retry-After': '30' }))
    renderDiscovery()
    expect(await screen.findByText('Product search is temporarily throttled. Try again in 30 seconds.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Wait 30 seconds' })).toBeDisabled()
    expect(throttledFetch).toHaveBeenCalledOnce()
  })

  it('restarts the first page explicitly when the server rejects a cursor', async () => {
    let firstPageCalls = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname !== '/api/v1/catalog/products') throw new Error(`Unexpected request: ${url.pathname}`)
      if (!url.searchParams.has('cursor')) {
        firstPageCalls += 1
        return response(page([variantItem], 'stale-cursor'))
      }
      return response({ code: 'INVALID_CURSOR', message: 'safe' }, 400)
    })
    renderDiscovery()
    expect(await screen.findByText('Coffee beans')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByText('This search page is invalid or expired. Restart from the first page; your filters are retained.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Restart search' }))
    expect(await screen.findByText('Coffee beans')).toBeInTheDocument()
    await waitFor(() => expect(firstPageCalls).toBe(2))
    expect(fetch).toHaveBeenCalledTimes(3)
  })
})
