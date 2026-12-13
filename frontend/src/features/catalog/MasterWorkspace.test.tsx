import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import { BrowserContext } from '../../api/browserSession'
import { Master } from '../../api/catalog'
import { CurrentAccess } from '../../api/currentAccess'
import { CatalogWorkspace } from './CatalogWorkspace'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 2, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const access: CurrentAccess = {
  userId: context.userId, displayName: context.displayName, authorizedBranches: [],
  permissions: ['catalog.read', 'catalog.manage', 'catalog.history.read'], fieldCapabilities: [],
  authorizationEpoch: context.authorizationEpoch,
}
const categoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137f'
const parentId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const alternateParentId = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const secondCategoryId = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const emptyPage = { items: [], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }
const category: Master = {
  id: categoryId, kind: 'CATEGORY', code: null, names: { en: 'Pantry' }, active: true, version: 3,
  parentId: null, pathIds: [categoryId], manufacturerId: null, dimension: null, precision: null, fractionalAllowed: null,
}
const secondCategory = { ...category, id: secondCategoryId, names: { en: 'Spices' }, pathIds: [secondCategoryId] }
function response(body: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...Object.fromEntries(new Headers(headers)) } })
}
function renderWorkspace(initialAccess: CurrentAccess = access) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 }, mutations: { retry: false } } })
  const view = render(<MemoryRouter><QueryClientProvider client={client}>
    <CatalogWorkspace context={context} access={initialAccess} onSignOut={vi.fn()} signOutPending={false} signOutFailed={false} />
  </QueryClientProvider></MemoryRouter>)
  return { client, ...view }
}
function pathOf(input: RequestInfo | URL) { return new URL(String(input)).pathname }
function historyEntry(id: string, action: string, version: number) {
  return {
    id, at: '2026-10-29T12:00:00Z', actorRef: { sourceType: 'USER', sourceId: categoryId, readable: false },
    action, safeReason: null, fromVersion: version ? version - 1 : null, toVersion: version, changes: [],
  }
}

afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('master catalog workflows', () => {
  it.each([false, true])('requires both manage permissions for unit display names (units manage: %s)', async canManageUnits => {
    const unit: Master = { ...category, kind: 'UNIT', code: 'EA', names: { en: 'EA' }, pathIds: [],
      dimension: 'COUNT', precision: 0, fractionalAllowed: false }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories' || path === '/api/v1/catalog/units') return response(emptyPage)
      if (path === `/api/v1/catalog/units/${categoryId}`) return response(unit, 200, { ETag: '"3"' })
      throw new Error(`Unexpected request: ${path}`)
    })
    renderWorkspace({ ...access, permissions: [...access.permissions, ...(canManageUnits ? ['catalog.units.manage'] : [])] })
    fireEvent.change(screen.getByLabelText('Master type'), { target: { value: 'units' } })
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByText('COUNT')
    if (canManageUnits) expect(screen.getByLabelText('Updated unit display name')).toHaveValue('EA')
    else expect(screen.queryByLabelText('Updated unit display name')).not.toBeInTheDocument()
  })

  it('preserves dirty manufacturer names across background reads and confirms leaving the editor', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    let revision = 3
    const manufacturer: Master = { ...category, kind: 'MANUFACTURER', code: 'MFG', pathIds: [], names: { legal: 'Legal Ltd', display: 'Display' } }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories' || path === '/api/v1/catalog/manufacturers' || path === '/api/v1/catalog/brands') return response(emptyPage)
      if (path === `/api/v1/catalog/manufacturers/${categoryId}`) return response({ ...manufacturer, version: revision }, 200, { ETag: `"${revision}"` })
      throw new Error(`Unexpected request: ${path}`)
    })
    const { client } = renderWorkspace()
    fireEvent.change(screen.getByLabelText('Master type'), { target: { value: 'manufacturers' } })
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByLabelText('Manufacturer display name')
    fireEvent.change(screen.getByLabelText('Manufacturer display name'), { target: { value: 'Unsaved correction' } })
    revision = 4
    await act(async () => { await client.invalidateQueries({ queryKey: ['catalog'] }) })
    expect(screen.getByLabelText('Manufacturer display name')).toHaveValue('Unsaved correction')
    fireEvent.change(screen.getByLabelText('Master type'), { target: { value: 'brands' } })
    expect(confirm).toHaveBeenCalledWith('Discard unsaved master changes?')
    expect(screen.getByLabelText('Master type')).toHaveValue('manufacturers')
    expect(fetch.mock.calls.some(([input]) => pathOf(input) === '/api/v1/catalog/brands')).toBe(false)
  })

  it('does not start follow-up reads after leaving the catalog while a status response is pending', async () => {
    let finish!: (value: Response) => void
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = pathOf(input)
      if (path.endsWith('/status') && init?.method === 'PATCH') return new Promise(resolve => { finish = resolve })
      if (path === '/api/v1/catalog/categories') return response(emptyPage)
      if (path === `/api/v1/catalog/categories/${categoryId}`) return response(category, 200, { ETag: '"3"' })
      throw new Error(`Unexpected request: ${path}`)
    })
    const view = renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByRole('heading', { name: 'Master status' })
    fireEvent.change(screen.getByLabelText('Status change reason'), { target: { value: 'Pause' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save master status' }))
    await waitFor(() => expect(finish).toBeTypeOf('function'))
    const calls = fetch.mock.calls.length
    view.unmount()
    await act(async () => { finish(response({ id: categoryId, version: 4, status: 'READY' }, 200, { ETag: '"4"' })) })
    expect(fetch).toHaveBeenCalledTimes(calls)
  })

  it('changes a category status and refreshes its current detail without changing the unit or identity form', async () => {
    let active = true
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = pathOf(input)
      if (path === `/api/v1/catalog/categories/${categoryId}/status` && init?.method === 'PATCH') {
        active = false
        return response({ id: categoryId, version: 4, status: 'READY' }, 200, { ETag: '"4"' })
      }
      if (path === '/api/v1/catalog/categories') return response(emptyPage)
      if (path === `/api/v1/catalog/categories/${categoryId}`) return response({ ...category, active, version: active ? 3 : 4 }, 200, { ETag: active ? '"3"' : '"4"' })
      throw new Error(`Unexpected request: ${path}`)
    })
    renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByRole('heading', { name: 'Master status' })
    fireEvent.change(screen.getByLabelText('Status change reason'), { target: { value: 'Season closed' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save master status' }))
    await screen.findByText('Status change accepted.')
    await screen.findByText('4 (ETag "4")')
    await waitFor(() => expect(screen.getByLabelText('Status change reason')).toHaveValue(''))
    expect(screen.getByLabelText('New master status')).toHaveValue('true')
    const write = fetch.mock.calls.find(([input]) => pathOf(input).endsWith('/status'))!
    expect(new Headers(write[1]?.headers).get('If-Match')).toBe('"3"')
    expect(JSON.parse(String(write[1]?.body))).toEqual({ active: false, reason: 'Season closed' })
  })

  it('does not discard a dirty status form when another master is opened without confirmation', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories') return response(emptyPage)
      if (path === `/api/v1/catalog/categories/${categoryId}`) return response(category, 200, { ETag: '"3"' })
      if (path === `/api/v1/catalog/categories/${secondCategoryId}`) return response(secondCategory, 200, { ETag: '"3"' })
      throw new Error(`Unexpected request: ${path}`)
    })
    renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByRole('heading', { name: 'Master status' })
    fireEvent.change(screen.getByLabelText('Status change reason'), { target: { value: 'Unsaved reason' } })
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: secondCategoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    expect(confirm).toHaveBeenCalledWith('Discard unsaved master status changes?')
    expect(screen.getByLabelText('Status change reason')).toHaveValue('Unsaved reason')
    expect(fetch.mock.calls.some(([input]) => pathOf(input).endsWith(secondCategoryId))).toBe(false)
  })

  it('withholds unit status controls without the separate unit-management grant', async () => {
    const unit = { ...category, id: parentId, kind: 'UNIT', code: 'EA', names: { en: 'EA' }, pathIds: [],
      dimension: 'COUNT', precision: 0, fractionalAllowed: false }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories' || path === '/api/v1/catalog/units') return response(emptyPage)
      if (path === `/api/v1/catalog/units/${parentId}`) return response(unit, 200, { ETag: '"3"' })
      throw new Error(`Unexpected request: ${path}`)
    })
    renderWorkspace()
    fireEvent.change(screen.getByLabelText('Master type'), { target: { value: 'units' } })
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: parentId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByText('Fractional quantities')
    expect(screen.queryByRole('heading', { name: 'Master status' })).not.toBeInTheDocument()
  })

  it('opens a master by ID when the bounded list is empty and does not request history without its grant', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories') return response(emptyPage)
      if (path === `/api/v1/catalog/categories/${categoryId}`) return response(category, 200, { ETag: '"3"' })
      throw new Error(`Unexpected request: ${path}`)
    })
    renderWorkspace({ ...access, permissions: ['catalog.read', 'catalog.manage'] })
    expect(await screen.findByText('No matching masters were returned.')).toBeInTheDocument()
    const idInput = screen.getByLabelText('Open master by ID')
    fireEvent.change(idInput, { target: { value: 'not-an-id' } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    expect(await screen.findByText('Enter a valid master ID.')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => pathOf(input) === `/api/v1/catalog/categories/${categoryId}`)).toBe(false)
    fireEvent.change(idInput, { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))

    expect(await screen.findByDisplayValue('Pantry')).toBeInTheDocument()
    expect(screen.getAllByText(categoryId).length).toBeGreaterThan(0)
    expect(screen.queryByRole('button', { name: 'Show master history' })).not.toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => pathOf(input).endsWith('/history'))).toBe(false)
  })

  it('validates self-parenting and submits a reparent then an explicit root move with advancing ETags', async () => {
    let current = category
    let revision = 3
    const patches: { body: Record<string, unknown>; headers: Headers }[] = []
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      const path = url.pathname
      if (path === '/api/v1/catalog/categories' && (init?.method ?? 'GET') === 'GET') {
        return response({ ...emptyPage, items: url.searchParams.has('parentId') || current.parentId ? [] : [current] })
      }
      if (path === `/api/v1/catalog/categories/${categoryId}` && (init?.method ?? 'GET') === 'GET') {
        return response(current, 200, { ETag: `"${revision}"` })
      }
      if (path === `/api/v1/catalog/categories/${categoryId}` && init?.method === 'PATCH') {
        const body = JSON.parse(String(init.body)) as Record<string, unknown>
        patches.push({ body, headers: new Headers(init.headers) })
        if (body.parentId === parentId) {
          return response({ code: 'CATEGORY_CYCLE', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: false }, 422)
        }
        revision += 1
        const nextParent = body.parentId as string | null
        current = { ...current, names: { en: String(body.name) }, parentId: nextParent,
          pathIds: nextParent ? [nextParent, categoryId] : [categoryId], version: revision }
        return response({ id: categoryId, version: revision, status: 'UPDATED' }, 200, { ETag: `"${revision}"` })
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${path}`)
    })
    renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByDisplayValue('Pantry')
    const name = document.getElementById('category-edit-name')!
    fireEvent.change(name, { target: { value: 'Pantry renamed' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    expect(await screen.findByText('This field is required.')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed hierarchy' } })
    fireEvent.change(screen.getByLabelText('New parent category ID (optional)'), { target: { value: 'not-an-id' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    expect(await screen.findByText('Enter a valid ID.')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('New parent category ID (optional)'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    expect(await screen.findByText('A category cannot be its own parent.')).toBeInTheDocument()
    expect(patches).toHaveLength(0)

    fireEvent.change(screen.getByLabelText('New parent category ID (optional)'), { target: { value: parentId } })
    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    await waitFor(() => expect(patches).toHaveLength(1))
    expect(await screen.findByText(/CATEGORY_CYCLE/)).toBeInTheDocument()
    expect(document.getElementById('category-edit-name')).toHaveValue('Pantry renamed')
    expect(screen.getByLabelText('New parent category ID (optional)')).toHaveValue(parentId)

    fireEvent.change(screen.getByLabelText('New parent category ID (optional)'), { target: { value: alternateParentId } })
    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    await waitFor(() => expect(patches).toHaveLength(2))
    expect(patches[0].body).toEqual({ name: 'Pantry renamed', parentId, reason: 'Reviewed hierarchy' })
    expect(patches[0].headers.get('If-Match')).toBe('"3"')
    expect(patches[1].body).toEqual({ name: 'Pantry renamed', parentId: alternateParentId, reason: 'Reviewed hierarchy' })
    expect(patches[1].headers.get('If-Match')).toBe('"3"')
    expect(await screen.findByText('No matching masters were returned.')).toBeInTheDocument()
    expect(screen.getByText('en: Pantry renamed')).toBeInTheDocument()

    await waitFor(() => expect(screen.getByText('Reviewed ETag: "4"')).toBeInTheDocument())
    fireEvent.change(screen.getByLabelText('New parent category ID (optional)'), { target: { value: '' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Move back to root' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    await waitFor(() => expect(patches).toHaveLength(3))
    expect(patches[2].body).toEqual({ name: 'Pantry renamed', parentId: null, reason: 'Move back to root' })
    expect(patches[2].headers.get('If-Match')).toBe('"4"')
    expect(fetch.mock.calls.every(([input]) => !pathOf(input).includes('/products?'))).toBe(true)
  })

  it('keeps the original category ETag through background refresh and reloads values only after stale review', async () => {
    let serverRevision = 3
    let serverName = 'Pantry'
    let patchHeaders: Headers | undefined
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories') return response(emptyPage)
      if (path === `/api/v1/catalog/categories/${categoryId}` && (init?.method ?? 'GET') === 'GET') {
        const value = { ...category, names: { en: serverName }, version: serverRevision }
        return response(value, 200, { ETag: `"${serverRevision}"` })
      }
      if (path === `/api/v1/catalog/categories/${categoryId}` && init?.method === 'PATCH') {
        patchHeaders = new Headers(init.headers)
        return response({ code: 'VERSION_CONFLICT', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: false }, 412)
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${path}`)
    })
    const { client } = renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByDisplayValue('Pantry')
    const name = document.getElementById('category-edit-name')!
    fireEvent.change(name, { target: { value: 'My reviewed edit' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed name' } })

    serverRevision = 4
    serverName = 'Server changed name'
    await client.refetchQueries({ queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId, context.authorizationEpoch,
      'master', 'categories', categoryId] })
    expect(document.getElementById('category-edit-name')).toHaveValue('My reviewed edit')
    expect(screen.getByText('Reviewed ETag: "3"')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    expect(await screen.findByText(/The version changed/)).toBeInTheDocument()
    expect(patchHeaders?.get('If-Match')).toBe('"3"')
    expect(document.getElementById('category-edit-name')).toHaveValue('My reviewed edit')
    fireEvent.click(screen.getByRole('button', { name: 'Reload latest revision' }))
    await waitFor(() => expect(document.getElementById('category-edit-name')).toHaveValue('Server changed name'))
    expect(screen.getByText('Reviewed ETag: "4"')).toBeInTheDocument()
    expect(fetch).toHaveBeenCalled()
  })

  it('replays the identical category command after navigating away from its detail', async () => {
    let attempts = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories' || path === '/api/v1/catalog/manufacturers') return response(emptyPage)
      if (path === `/api/v1/catalog/categories/${categoryId}` && (init?.method ?? 'GET') === 'GET') {
        return response(category, 200, { ETag: '"3"' })
      }
      if (path === `/api/v1/catalog/categories/${categoryId}` && init?.method === 'PATCH') {
        attempts += 1
        if (attempts === 1) return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: true }, 503)
        return response({ id: categoryId, version: 4, status: 'UPDATED' }, 200, { ETag: '"4"' })
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${path}`)
    })
    renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByDisplayValue('Pantry')
    fireEvent.change(document.getElementById('category-edit-name')!, { target: { value: 'Renamed' } })
    fireEvent.change(screen.getByLabelText('Reason for change'), { target: { value: 'Reviewed rename' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save category changes' }))
    expect(await screen.findByRole('heading', { name: 'Command outcome unknown' })).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Master type'), { target: { value: 'manufacturers' } })
    fireEvent.click(screen.getByRole('button', { name: 'Replay identical command' }))
    await waitFor(() => expect(attempts).toBe(2))

    const requests = fetch.mock.calls.filter(([input, init]) => pathOf(input) === `/api/v1/catalog/categories/${categoryId}` && init?.method === 'PATCH')
    expect(requests).toHaveLength(2)
    expect(JSON.parse(String(requests[0][1]?.body))).toEqual(JSON.parse(String(requests[1][1]?.body)))
    expect(new Headers(requests[0][1]?.headers).get('Idempotency-Key'))
      .toBe(new Headers(requests[1][1]?.headers).get('Idempotency-Key'))
    expect(new Headers(requests[0][1]?.headers).get('If-Match')).toBe('"3"')
    expect(new Headers(requests[1][1]?.headers).get('If-Match')).toBe('"3"')
  })

  it('paginates master history through its server cursor and offers safe retry after a read error', async () => {
    let historyAttempts = 0
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/categories') return response(emptyPage)
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}`) return response(category, 200, { ETag: '"3"' })
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}/history`) {
        historyAttempts += 1
        if (historyAttempts === 1) return response({ code: 'CATALOG_UNAVAILABLE', message: 'safe', fieldErrors: [], correlationId: categoryId, retryable: true }, 503)
        return response({ ...emptyPage, items: url.searchParams.has('cursor')
          ? [historyEntry(secondCategoryId, 'UPDATED', 4)] : [historyEntry(categoryId, 'CREATED', 0)],
        nextCursor: url.searchParams.has('cursor') ? null : 'next-master-history' })
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${url.pathname}`)
    })
    renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByDisplayValue('Pantry')
    fireEvent.click(screen.getByRole('button', { name: 'Show master history' }))
    expect(await screen.findByText('Master history could not be loaded.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Retry history' }))
    expect(await screen.findByText('CREATED')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next history page' }))
    expect(await screen.findByText('UPDATED')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([input]) => new URL(String(input)).searchParams.get('cursor') === 'next-master-history')).toBe(true)
    expect(screen.getByRole('button', { name: 'Previous history page' })).toBeEnabled()
  })

  it('shows an empty master-history state after the explicit history request', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const url = new URL(String(input))
      if (url.pathname === '/api/v1/catalog/categories') return response(emptyPage)
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}`) return response(category, 200, { ETag: '"3"' })
      if (url.pathname === `/api/v1/catalog/categories/${categoryId}/history`) return response(emptyPage)
      throw new Error(`Unexpected request: ${url.pathname}`)
    })
    renderWorkspace()
    fireEvent.change(screen.getByLabelText('Open master by ID'), { target: { value: categoryId } })
    fireEvent.click(screen.getByRole('button', { name: 'Open master' }))
    await screen.findByDisplayValue('Pantry')
    expect(fetch.mock.calls.some(([input]) => pathOf(input).endsWith('/history'))).toBe(false)
    fireEvent.click(screen.getByRole('button', { name: 'Show master history' }))
    expect(await screen.findByText('No history entries were returned.')).toBeInTheDocument()
  })

  it('aborts history reads and resets history state when switching master details', async () => {
    let firstHistorySignal: AbortSignal | undefined
    const pendingHistory = new Promise<Response>(() => {})
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const path = pathOf(input)
      if (path === '/api/v1/catalog/categories') return response({ ...emptyPage, items: [category, secondCategory] })
      if (path === `/api/v1/catalog/categories/${categoryId}`) return response(category, 200, { ETag: '"3"' })
      if (path === `/api/v1/catalog/categories/${secondCategoryId}`) return response(secondCategory, 200, { ETag: '"3"' })
      if (path === `/api/v1/catalog/categories/${categoryId}/history`) {
        firstHistorySignal = init?.signal as AbortSignal
        return pendingHistory
      }
      throw new Error(`Unexpected request: ${init?.method ?? 'GET'} ${path}`)
    })
    renderWorkspace()
    await screen.findByText('Pantry')
    fireEvent.click(screen.getByRole('button', { name: /Pantry/ }))
    await screen.findByDisplayValue('Pantry')
    fireEvent.click(screen.getByRole('button', { name: 'Show master history' }))
    await waitFor(() => expect(firstHistorySignal).toBeDefined())
    fireEvent.click(screen.getByRole('button', { name: /Spices/ }))
    await waitFor(() => expect(firstHistorySignal?.aborted).toBe(true))
    expect(await screen.findByDisplayValue('Spices')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Show master history' })).toBeInTheDocument()
  })
})
