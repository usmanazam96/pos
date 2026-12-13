import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { FormEvent } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { Master, MasterKind } from '../../api/catalog'
import { MasterReferencePicker } from './MasterReferencePicker'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 2, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const categoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137f'
const secondCategoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const parentId = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const unitId = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const emptyPage = { items: [], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' as const }

function response(body: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...Object.fromEntries(new Headers(headers)) } })
}

function makeMaster(kind: MasterKind, id = categoryId, name = 'Pantry', overrides: Partial<Master> = {}): Master {
  const values: Record<string, string> = kind === 'manufacturers'
    ? { display: name, legal: `${name} Holdings` }
    : kind === 'units' ? {} : { en: name }
  return {
    id,
    kind: kind === 'manufacturers' ? 'MANUFACTURER' : kind === 'brands' ? 'BRAND' : kind === 'categories' ? 'CATEGORY' : 'UNIT',
    code: kind === 'units' ? 'KG' : kind === 'manufacturers' ? 'ACME' : null,
    names: values,
    active: true,
    version: 2,
    parentId: null,
    pathIds: kind === 'categories' ? [id] : [],
    manufacturerId: kind === 'brands' ? parentId : null,
    dimension: kind === 'units' ? 'MASS' : null,
    precision: kind === 'units' ? 3 : null,
    fractionalAllowed: kind === 'units' ? true : null,
    ...overrides,
  }
}

function page(items: Master[], nextCursor: string | null = null) {
  return { ...emptyPage, items, nextCursor }
}

function renderPicker(options: {
  kind?: MasterKind
  value?: string
  canRead?: boolean
  disabled?: boolean
  resetToken?: string
  idPrefix?: string
  onSelect?: (id: string) => void
  manufacturerId?: string
} = {}) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  const onSubmit = vi.fn((event: FormEvent<HTMLFormElement>) => event.preventDefault())
  const content = (manufacturerId = options.manufacturerId) => <QueryClientProvider client={client}>
    <form onSubmit={onSubmit}>
      <MasterReferencePicker context={context} canRead={options.canRead ?? true} kind={options.kind ?? 'categories'}
        value={options.value ?? ''} onSelect={options.onSelect ?? vi.fn()} disabled={options.disabled ?? false}
        idPrefix={options.idPrefix ?? 'test-reference'} label="Category" resetToken={options.resetToken ?? 'product-new'} manufacturerId={manufacturerId} />
    </form>
  </QueryClientProvider>
  const view = render(content())
  return { client, onSubmit, ...view, replaceManufacturer: (id: string) => view.rerender(content(id)) }
}

function pathOf(input: RequestInfo | URL) {
  return new URL(String(input)).pathname
}

afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('MasterReferencePicker', () => {
  it('requests only unlinked brands when the product manufacturer is empty', async () => {
    const onSelect = vi.fn()
    const unlinked = makeMaster('brands', categoryId, 'Independent brand', { manufacturerId: null })
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(page([unlinked])))
    renderPicker({ kind: 'brands', manufacturerId: '', onSelect })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    await screen.findByText('Independent brand')
    const url = new URL(String(fetch.mock.calls[0][0]))
    expect(url.pathname).toBe('/api/v1/catalog/brands/compatible')
    expect(url.searchParams.has('manufacturerId')).toBe(false)
    expect(url.searchParams.get('active')).toBe('true')
    fireEvent.click(screen.getByRole('button', { name: 'Select this reference' }))
    expect(onSelect).toHaveBeenCalledWith(categoryId)
  })

  it('includes the manufacturer in server queries and resets search and cursors when it changes', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      const id = url.searchParams.get('manufacturerId')!
      return response(page([makeMaster('brands', categoryId, id === parentId ? 'First manufacturer brand' : 'Second manufacturer brand', { manufacturerId: id })], 'next-page'))
    })
    const view = renderPicker({ kind: 'brands', manufacturerId: parentId })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    await screen.findByText('First manufacturer brand')
    fireEvent.change(screen.getByLabelText('Search this page type'), { target: { value: 'First' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search masters' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2))
    fireEvent.click(await screen.findByRole('button', { name: 'Next page' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(3))
    view.replaceManufacturer(secondCategoryId)
    await screen.findByText('Second manufacturer brand')
    const last = new URL(String(fetch.mock.calls.at(-1)![0]))
    expect(last.searchParams.get('manufacturerId')).toBe(secondCategoryId)
    expect(last.searchParams.has('cursor')).toBe(false)
    expect(last.searchParams.has('q')).toBe(false)
    expect(screen.getByLabelText('Search this page type')).toHaveValue('')
  })

  it('keeps and diagnoses an incompatible selected brand independently of the filtered result page', async () => {
    const selected = makeMaster('brands', categoryId, 'Current brand', { manufacturerId: parentId })
    const onSelect = vi.fn()
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => pathOf(input).endsWith('/compatible')
      ? response(emptyPage) : response(selected, 200, { ETag: '"2"' }))
    const view = renderPicker({ kind: 'brands', manufacturerId: parentId, value: categoryId, onSelect })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    await screen.findByText('en: Current brand')
    view.replaceManufacturer(secondCategoryId)
    await screen.findByText('The selected brand belongs to another manufacturer. Review the manufacturer or choose a compatible brand; existing IDs are retained.')
    expect(screen.getAllByText(categoryId).length).toBeGreaterThan(0)
    expect(onSelect).not.toHaveBeenCalled()
  })

  it('does not query compatible brands for a malformed manufacturer or select an incompatible server result', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(page([makeMaster('brands')])))
    const view = renderPicker({ kind: 'brands', manufacturerId: 'not-a-uuid' })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    expect(await screen.findByText('Enter a valid manufacturer ID or clear it before searching compatible brands. Existing IDs are retained.')).toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
    view.replaceManufacturer(secondCategoryId)
    await screen.findByText('Master results could not be verified. Your current ID is unchanged.')
    expect(screen.queryByRole('button', { name: 'Select this reference' })).not.toBeInTheDocument()
  })

  it('cancels old-manufacturer requests and ignores their late responses', async () => {
    let finish!: (value: Response) => void
    let signal: AbortSignal | undefined
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementationOnce((_input, init) => {
      signal = init?.signal as AbortSignal
      return new Promise(resolve => { finish = resolve })
    }).mockResolvedValueOnce(response(page([makeMaster('brands', categoryId, 'Current results', { manufacturerId: secondCategoryId })])))
    const view = renderPicker({ kind: 'brands', manufacturerId: parentId })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(1))
    view.replaceManufacturer(secondCategoryId)
    expect(signal?.aborted).toBe(true)
    await screen.findByText('Current results')
    finish(response(page([makeMaster('brands', categoryId, 'Obsolete results', { manufacturerId: parentId })])))
    await waitFor(() => expect(screen.queryByText('Obsolete results')).not.toBeInTheDocument())
  })

  it('does not read while collapsed and makes no request without live read permission', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response(emptyPage))
    renderPicker({ canRead: false })
    expect(fetch).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    expect(await screen.findByText(/requires catalog reading access/)).toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
  })

  it('loads bounded active category results and independent current-ID detail, then selects only the exact result', async () => {
    const current = makeMaster('categories', secondCategoryId, 'Stored category', { pathIds: [parentId, secondCategoryId], parentId })
    const first = makeMaster('categories', categoryId, 'Pantry')
    const duplicate = makeMaster('categories', parentId, 'Pantry')
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/categories') return response(page([first, duplicate]))
      if (url.pathname === `/api/v1/catalog/categories/${secondCategoryId}`) return response(current, 200, { ETag: '"2"' })
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    const onSelect = vi.fn()
    renderPicker({ value: secondCategoryId, onSelect })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))

    expect(await screen.findByText(/Stored category/)).toBeInTheDocument()
    expect(screen.getAllByText('Category path IDs:').length).toBeGreaterThan(0)
    expect(screen.getAllByRole('listitem')).toHaveLength(2)
    expect(screen.getAllByText(parentId).length).toBeGreaterThan(0)
    expect(screen.getAllByText(categoryId).length).toBeGreaterThan(0)
    const selects = screen.getAllByRole('button', { name: 'Select this reference' })
    expect(selects).toHaveLength(2)
    expect(fetch).toHaveBeenCalledTimes(2)
    const listUrl = new URL(String(fetch.mock.calls.find(([input]) => pathOf(input) === '/api/v1/catalog/categories')?.[0]))
    expect([...listUrl.searchParams.entries()]).toEqual([['active', 'true'], ['limit', '50']])
    expect(fetch.mock.calls.some(([input]) => pathOf(input) === `/api/v1/catalog/categories/${secondCategoryId}`)).toBe(true)

    fireEvent.click(selects[1])
    expect(onSelect).toHaveBeenCalledExactlyOnceWith(parentId)
    expect(screen.getByRole('button', { name: 'Choose Category by name' })).toHaveFocus()
    expect(screen.queryByRole('heading', { name: 'Choose Category' })).not.toBeInTheDocument()
  })

  it('applies explicit search on click or Enter without submitting the enclosing form', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => response(page([])))
    const { onSubmit } = renderPicker()
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    await screen.findByText('No active masters were returned for this page.')
    const input = screen.getByLabelText('Search this page type')
    expect(input).toHaveAttribute('maxLength', '128')
    fireEvent.change(input, { target: { value: 'rice & flour' } })
    expect(fetch).toHaveBeenCalledOnce()
    fireEvent.keyDown(input, { key: 'Enter', code: 'Enter' })
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2))
    expect(onSubmit).not.toHaveBeenCalled()
    const url = new URL(String(fetch.mock.calls[1][0]))
    expect(url.searchParams.get('q')).toBe('rice & flour')
    expect(url.searchParams.get('active')).toBe('true')
    expect(url.searchParams.get('limit')).toBe('50')
  })

  it('uses next and previous server cursors and resets the cursor on search', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.searchParams.get('cursor') === 'page-two') return response(page([makeMaster('categories', secondCategoryId, 'Second')]))
      return response(page([makeMaster('categories')], 'page-two'))
    })
    renderPicker()
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    expect(await screen.findByText('Pantry')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByText('Second')).toBeInTheDocument()
    expect(new URL(String(fetch.mock.calls[1][0])).searchParams.get('cursor')).toBe('page-two')
    fireEvent.click(screen.getByRole('button', { name: 'Previous page' }))
    expect(await screen.findByText('Pantry')).toBeInTheDocument()
    expect(new URL(String(fetch.mock.calls[2][0])).searchParams.has('cursor')).toBe(false)
    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByText('Second')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Search this page type'), { target: { value: 'new search' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search masters' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(5))
    const searchUrl = new URL(String(fetch.mock.calls[4][0]))
    expect(searchUrl.searchParams.get('q')).toBe('new search')
    expect(searchUrl.searchParams.has('cursor')).toBe(false)
  })

  it('browses category children and ancestors, clearing search at every hierarchy level', async () => {
    const root = makeMaster('categories', categoryId, 'Root')
    const child = makeMaster('categories', secondCategoryId, 'Child', { parentId: categoryId, pathIds: [categoryId, secondCategoryId] })
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.searchParams.get('parentId') === categoryId) return response(page([child]))
      return response(page([root]))
    })
    renderPicker()
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    expect(await screen.findByText('Root')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Search this page type'), { target: { value: 'root query' } })
    fireEvent.click(screen.getByRole('button', { name: 'Search masters' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2))
    expect(await screen.findAllByRole('button', { name: 'Browse child categories' })).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: 'Browse child categories' }))
    expect(await screen.findByText('Child')).toBeInTheDocument()
    expect(screen.getByLabelText('Search this page type')).toHaveValue('')
    expect(new URL(String(fetch.mock.calls[2][0])).searchParams.get('parentId')).toBe(categoryId)
    fireEvent.click(screen.getByRole('button', { name: 'Root categories' }))
    expect(await screen.findByText('Root')).toBeInTheDocument()
    expect(new URL(String(fetch.mock.calls[3][0])).searchParams.has('parentId')).toBe(false)
    expect(new URL(String(fetch.mock.calls[3][0])).searchParams.has('q')).toBe(false)
  })

  it('offers an explicit first-page restart after INVALID_CURSOR without changing the entered UUID', async () => {
    let attempts = 0
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories') {
        attempts += 1
        if (attempts === 1) return response(page([makeMaster('categories')], 'expired-page'))
        if (attempts === 2) return response({ code: 'INVALID_CURSOR', message: 'safe' }, 400)
        return response(page([makeMaster('categories')]))
      }
      if (path === `/api/v1/catalog/categories/${secondCategoryId}`) {
        return response(makeMaster('categories', secondCategoryId, 'Current ID'), 200, { ETag: '"2"' })
      }
      throw new Error(`Unexpected request: ${path}`)
    })
    renderPicker({ value: secondCategoryId })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    expect(await screen.findByText('Pantry')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByText('Master results could not be verified. Your current ID is unchanged.')).toBeInTheDocument()
    expect(screen.getAllByText(secondCategoryId).length).toBeGreaterThan(0)
    fireEvent.click(screen.getByRole('button', { name: 'Restart at the first page' }))
    expect(await screen.findByText('Pantry')).toBeInTheDocument()
    expect(screen.getAllByText(secondCategoryId).length).toBeGreaterThan(0)
    expect(attempts).toBeGreaterThanOrEqual(2)
  })

  it('shows kind-specific manufacturer, brand, and unit context with isolated IDs', async () => {
    const cases: { kind: MasterKind; value: Master; expected: string[] }[] = [
      { kind: 'manufacturers', value: makeMaster('manufacturers', categoryId, 'Acme'), expected: ['ACME'] },
      { kind: 'brands', value: makeMaster('brands', categoryId, 'Acme Rice'), expected: ['Acme Rice', parentId] },
      { kind: 'units', value: makeMaster('units', unitId), expected: ['KG', 'MASS', 'Precision: 3', 'Fractional quantities: Allowed'] },
    ]
    for (const item of cases) {
      cleanup()
      vi.restoreAllMocks()
      const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
        const path = pathOf(input)
        if (path === `/api/v1/catalog/${item.kind}`) return response(page([item.value]))
        if (path === `/api/v1/catalog/${item.kind}/${item.value.id}`) return response(item.value, 200, { ETag: '"2"' })
        throw new Error(`Unexpected request: ${path}`)
      })
      renderPicker({ kind: item.kind, value: item.value.id, idPrefix: `reference-${item.kind}` })
      fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
      for (const text of item.expected) expect(await screen.findAllByText(text)).not.toHaveLength(0)
      if (item.kind === 'manufacturers') {
        expect(await screen.findAllByText(/Acme/)).not.toHaveLength(0)
        expect(await screen.findAllByText(/Acme Holdings/)).not.toHaveLength(0)
      }
      expect(fetch).toHaveBeenCalledTimes(2)
      expect(document.querySelectorAll('bdi[dir="ltr"] code').length).toBeGreaterThan(0)
    }
  })

  it('keeps selection disabled in a busy editor, retries failures, and retains the entered ID', async () => {
    let attempts = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories') {
        attempts += 1
        if (attempts === 1) return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe' }, 503)
        return response(page([makeMaster('categories')]))
      }
      if (path === `/api/v1/catalog/categories/${secondCategoryId}`) {
        return response(makeMaster('categories', secondCategoryId, 'Current ID', { active: false }), 200, { ETag: '"2"' })
      }
      throw new Error(`Unexpected request: ${path}`)
    })
    const onSelect = vi.fn()
    renderPicker({ value: secondCategoryId, onSelect, disabled: true })
    fireEvent.click(screen.getByRole('button', { name: 'Choose Category by name' }))
    expect(await screen.findByText('Master results could not be verified. Your current ID is unchanged.')).toBeInTheDocument()
    expect(screen.getAllByText(secondCategoryId).length).toBeGreaterThan(0)
    fireEvent.click(screen.getByRole('button', { name: 'Retry lookup' }))
    expect(await screen.findByText('Pantry')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Select this reference' })).toBeDisabled()
    expect(await screen.findByText('Inactive')).toBeInTheDocument()
    expect(onSelect).not.toHaveBeenCalled()
    expect(fetch).toHaveBeenCalledTimes(3)
  })

  it('aborts unobserved reads when the inline panel closes', async () => {
    let listSignal: AbortSignal | undefined
    const pending = new Promise<Response>(() => {})
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      if (pathOf(input) === '/api/v1/catalog/categories') {
        listSignal = init?.signal as AbortSignal
        return pending
      }
      throw new Error(`Unexpected request: ${pathOf(input)}`)
    })
    renderPicker()
    const trigger = screen.getByRole('button', { name: 'Choose Category by name' })
    fireEvent.click(trigger)
    await waitFor(() => expect(listSignal).toBeDefined())
    fireEvent.click(screen.getByRole('button', { name: 'Close reference picker' }))
    await waitFor(() => expect(listSignal?.aborted).toBe(true))
    expect(trigger).toHaveFocus()
  })
})
