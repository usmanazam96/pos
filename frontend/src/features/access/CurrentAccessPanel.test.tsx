import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccessPanel } from './CurrentAccessPanel'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: ['obsolete.permission'], authorizationEpoch: 2, csrfToken: 'csrf',
  idleExpiresAt: '2026-10-14T13:00:00Z', absoluteExpiresAt: '2026-10-15T00:00:00Z',
}
const access = {
  userId: context.userId, displayName: context.displayName, authorizationEpoch: 2,
  authorizedBranches: [{ id: 'branch', name: 'Store' }], permissions: ['catalog.read'], fieldCapabilities: [],
}
function response(value = access) {
  return new Response(JSON.stringify(value), { status: 200 })
}
function renderPanel(initial = context) {
  const client = new QueryClient()
  const onSessionExpired = vi.fn()
  const onContextRequired = vi.fn()
  const panel = (scope: BrowserContext) => (
    <QueryClientProvider client={client}>
      <CurrentAccessPanel context={scope} onSessionExpired={onSessionExpired} onContextRequired={onContextRequired} />
    </QueryClientProvider>
  )
  const view = render(panel(initial))
  return { client, onSessionExpired, onContextRequired, rerender: (scope: BrowserContext) => view.rerender(panel(scope)) }
}

describe('CurrentAccessPanel', () => {
  afterEach(() => {
    cleanup()
    vi.restoreAllMocks()
    window.dispatchEvent(new Event('online'))
  })

  it('loads scoped server permissions, never the browser-context capability snapshot', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response())
    const { client } = renderPanel()
    expect(screen.getByRole('status')).toHaveTextContent('Checking current access')
    expect(await screen.findByText('catalog.read')).toBeInTheDocument()
    expect(screen.queryByText('obsolete.permission')).not.toBeInTheDocument()
    expect(fetch).toHaveBeenCalledWith('/api/v1/access/me', expect.objectContaining({
      credentials: 'same-origin', cache: 'no-store', signal: expect.any(AbortSignal),
    }))
    expect(client.getQueryData(['current-access', 'operator', 'business', 'branch', 2])).toEqual(access)
  })

  it('supports an empty permission set without implying unrestricted access', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...access, permissions: [] }))
    renderPanel()
    expect(await screen.findByText('No permissions are granted in this workspace.')).toBeInTheDocument()
    expect(screen.queryByRole('list')).not.toBeInTheDocument()
  })

  it.each([401, 403, 409, 503])('fails closed for HTTP %s without retrying', async status => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(null, { status }))
    const { client, onSessionExpired, onContextRequired } = renderPanel()
    client.setQueryData(['catalog', 'old-scope'], { confidential: true })
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    await waitFor(() => expect(client.getQueryData(['catalog', 'old-scope'])).toBeUndefined())
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
    expect(onSessionExpired).toHaveBeenCalledTimes(status === 401 ? 1 : 0)
    expect(onContextRequired).toHaveBeenCalledTimes(status === 409 ? 1 : 0)
    expect(fetch).toHaveBeenCalledTimes(1)
  })

  it.each([{ userId: 'another-user' }, { authorizationEpoch: 3 }])('invalidates mismatched identity or epoch: %s', async change => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...access, ...change }))
    const { onSessionExpired } = renderPanel()
    await waitFor(() => expect(onSessionExpired).toHaveBeenCalledOnce())
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
  })

  it('rejects malformed responses rather than rendering capabilities', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ permissions: ['catalog.read'] })))
    renderPanel()
    expect(await screen.findByRole('alert')).toHaveTextContent('could not be verified')
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
  })

  it('hides previous access during refresh and after a network failure', async () => {
    let rejectRefresh!: (error: Error) => void
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response())
      .mockImplementationOnce(() => new Promise((_resolve, reject) => { rejectRefresh = reject }))
    renderPanel()
    await screen.findByText('catalog.read')
    fireEvent.click(screen.getByRole('button', { name: 'Refresh access' }))
    await waitFor(() => expect(screen.queryByText('catalog.read')).not.toBeInTheDocument())
    await act(async () => rejectRefresh(new TypeError('Network unavailable')))
    expect(await screen.findByRole('alert')).toHaveTextContent('could not be verified')
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
  })

  it('hides access offline and reloads live grants on reconnect', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response())
      .mockResolvedValue(response({ ...access, permissions: [] }))
    renderPanel()
    await screen.findByText('catalog.read')
    act(() => window.dispatchEvent(new Event('offline')))
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Refresh access' })).toBeDisabled()
    act(() => window.dispatchEvent(new Event('online')))
    expect(await screen.findByText('No permissions are granted in this workspace.')).toBeInTheDocument()
    expect(fetch).toHaveBeenCalledTimes(2)
  })

  it('aborts old-scope requests and ignores late responses after a scope change', async () => {
    let finishOld!: (value: Response) => void
    let oldSignal!: AbortSignal
    vi.spyOn(globalThis, 'fetch').mockImplementationOnce((_url, options) => {
      oldSignal = options!.signal as AbortSignal
      return new Promise(resolve => { finishOld = resolve })
    }).mockResolvedValueOnce(response({ ...access, permissions: ['settings.read'] }))
    const { client, rerender } = renderPanel()
    rerender({ ...context, businessId: 'second-business', activeBranchId: 'second-branch' })
    expect(await screen.findByText('settings.read')).toBeInTheDocument()
    expect(oldSignal.aborted).toBe(true)
    await act(async () => finishOld(response()))
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
    expect(client.getQueryData(['current-access', 'operator', 'business', 'branch', 2])).toBeUndefined()
  })
})