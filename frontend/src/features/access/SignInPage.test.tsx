import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SignInPage } from './SignInPage'

function renderPage() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const view = render(
    <QueryClientProvider client={queryClient}>
      <SignInPage />
    </QueryClientProvider>,
  )
  return { ...view, queryClient }
}

const selectedContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Store Operator',
  capabilities: [], authorizationEpoch: 0, csrfToken: 'authenticated-token',
  idleExpiresAt: '2026-10-14T13:00:00Z', absoluteExpiresAt: '2026-10-15T00:00:00Z',
}
const selectedAccess = {
  userId: 'operator', displayName: 'Store Operator', authorizationEpoch: 0,
  permissions: ['catalog.read'], authorizedBranches: [], fieldCapabilities: [],
}
const jsonResponse = (value: unknown) => new Response(JSON.stringify(value), { status: 200 })

describe('SignInPage', () => {
  afterEach(() => {
    cleanup()
    vi.restoreAllMocks()
  })

  it('shows the form only after secure-session bootstrap succeeds', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        csrfToken: 'opaque-token',
        expiresAt: '2026-10-12T13:09:00Z',
      }), { status: 200 }))

    renderPage()

    expect(screen.getByRole('status')).toHaveTextContent('Preparing a secure session')
    expect(await screen.findByLabelText('Email or phone')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Continue' })).toBeEnabled()
  })

  it('fails closed when bootstrap is unavailable', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(null, { status: 503 }))

    renderPage()

    expect(await screen.findByRole('alert')).toHaveTextContent('sign-in service is unavailable')
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
  })

  it('recovers an existing authenticated session before creating a pre-session', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
      displayName: 'Store Operator',
      csrfToken: 'authenticated-token',
      idleExpiresAt: '2026-10-12T13:19:00Z',
      absoluteExpiresAt: '2026-10-13T01:04:00Z',
    }), { status: 200 }))

    renderPage()

    expect(await screen.findByText('Signed in as Store Operator.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
    expect(fetch).toHaveBeenCalledTimes(1)
    expect(fetch).toHaveBeenCalledWith('/api/v1/browser/context', expect.objectContaining({ signal: expect.any(AbortSignal) }))
  })

  it('submits credentials with the bound csrf token and shows a uniform error', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        csrfToken: 'opaque-token',
        expiresAt: '2026-10-12T13:09:00Z',
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ code: 'INVALID_CREDENTIALS' }), { status: 401 }))

    renderPage()
    fireEvent.change(await screen.findByLabelText('Email or phone'), { target: { value: 'operator@example.com' } })
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'incorrect' } })
    fireEvent.click(screen.getByRole('button', { name: 'Continue' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('email, phone, or password is incorrect')
    expect(fetch).toHaveBeenLastCalledWith('/api/v1/browser/login', expect.objectContaining({
      method: 'POST',
      headers: expect.objectContaining({ 'X-CSRF-Token': 'opaque-token' }),
    }))
  })

  it('replaces the credential form with the authenticated context after login', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        csrfToken: 'pre-session-token',
        expiresAt: '2026-10-12T13:09:00Z',
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        status: 'AUTHENTICATED',
        context: {
          userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
          displayName: 'Store Operator',
          csrfToken: 'authenticated-token',
          idleExpiresAt: '2026-10-12T13:19:00Z',
          absoluteExpiresAt: '2026-10-13T01:04:00Z',
        },
      }), { status: 200 }))

    renderPage()
    fireEvent.change(await screen.findByLabelText('Email or phone'), { target: { value: 'operator@example.com' } })
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'correct-password' } })
    fireEvent.click(screen.getByRole('button', { name: 'Continue' }))

    expect(await screen.findByText('Signed in as Store Operator.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
  })

  it('rotates the active session from the authenticated workspace', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(JSON.stringify({
        userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
        displayName: 'Store Operator',
        csrfToken: 'authenticated-token',
        idleExpiresAt: '2026-10-12T13:19:00Z',
        absoluteExpiresAt: '2026-10-13T01:04:00Z',
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
        displayName: 'Store Operator',
        csrfToken: 'rotated-token',
        idleExpiresAt: '2026-10-12T13:24:00Z',
        absoluteExpiresAt: '2026-10-13T01:04:00Z',
      }), { status: 200 }))

    renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Refresh session' }))

    expect(await screen.findByText('Session refreshed.')).toBeInTheDocument()
    expect(fetch).toHaveBeenLastCalledWith('/api/v1/browser/rotate', expect.objectContaining({
      method: 'POST',
      headers: expect.objectContaining({ 'X-CSRF-Token': 'authenticated-token' }),
    }))
  })

  it('logs out and returns to a fresh sign-in form', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(JSON.stringify({
        userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
        displayName: 'Store Operator',
        csrfToken: 'authenticated-token',
        idleExpiresAt: '2026-10-12T13:19:00Z',
        absoluteExpiresAt: '2026-10-13T01:04:00Z',
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        csrfToken: 'new-pre-session-token',
        expiresAt: '2026-10-12T13:25:00Z',
      }), { status: 200 }))

    renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Sign out' }))

    expect(await screen.findByLabelText('Email or phone')).toBeInTheDocument()
    expect(fetch).toHaveBeenNthCalledWith(2, '/api/v1/browser/logout', expect.objectContaining({
      method: 'POST',
      headers: expect.objectContaining({ 'X-CSRF-Token': 'authenticated-token' }),
    }))
  })

  it('loads authorized contexts and switches into the selected branch', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(JSON.stringify({
        userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
        displayName: 'Store Operator',
        csrfToken: 'authenticated-token',
        idleExpiresAt: '2026-10-12T13:19:00Z',
        absoluteExpiresAt: '2026-10-13T01:04:00Z',
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{
          businessId: '6c517cdd-ceda-450c-a0f6-a4931d273f9a',
          name: 'Main Business',
          authorizedBranches: [{ id: '306b468d-27a5-4215-9a73-605018485556', name: 'Main Store' }],
        }],
        nextCursor: null,
        asOf: '2026-10-12T13:04:00Z',
        completeness: 'COMPLETE',
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
        businessId: '6c517cdd-ceda-450c-a0f6-a4931d273f9a',
        activeBranchId: '306b468d-27a5-4215-9a73-605018485556',
        displayName: 'Store Operator',
        authorizationEpoch: 0,
        authorizedBranches: [{ id: '306b468d-27a5-4215-9a73-605018485556', name: 'Main Store' }],
        csrfToken: 'rotated-context-token',
        idleExpiresAt: '2026-10-12T13:24:00Z',
        absoluteExpiresAt: '2026-10-13T01:04:00Z',
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        userId: '4a614dae-7ce9-47a1-bb06-75f4ee8fbb11',
        displayName: 'Store Operator',
        authorizationEpoch: 0,
        authorizedBranches: [{ id: '306b468d-27a5-4215-9a73-605018485556', name: 'Main Store' }],
        permissions: ['catalog.read'],
        fieldCapabilities: [],
      }), { status: 200 }))

    renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Choose workspace' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Use Main Store' }))

    expect(await screen.findByText('Main Business · Main Store')).toBeInTheDocument()
    expect(await screen.findByText('catalog.read')).toBeInTheDocument()
    expect(fetch).toHaveBeenNthCalledWith(3, '/api/v1/browser/context-switch', expect.objectContaining({
      method: 'POST',
      headers: expect.objectContaining({ 'X-CSRF-Token': 'authenticated-token' }),
      body: JSON.stringify({
        targetBusinessId: '6c517cdd-ceda-450c-a0f6-a4931d273f9a',
        branchId: '306b468d-27a5-4215-9a73-605018485556',
      }),
    }))
  })

  it('returns to a fresh sign-in boundary when current access reports session expiry', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(selectedContext))
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(jsonResponse({ csrfToken: 'fresh-token', expiresAt: '2026-10-14T13:00:00Z' }))
    const { queryClient } = renderPage()
    queryClient.setQueryData(['catalog', 'old'], { private: true })
    expect(await screen.findByLabelText('Password')).toBeInTheDocument()
    expect(screen.queryByText('Signed in as Store Operator.')).not.toBeInTheDocument()
    expect(queryClient.getQueryData(['catalog', 'old'])).toBeUndefined()
    expect(queryClient.getQueriesData({ queryKey: ['current-access'] })).toEqual([])
  })

  it('returns to workspace selection when the current-access context is missing', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(selectedContext))
      .mockResolvedValueOnce(new Response(null, { status: 409 }))
      .mockResolvedValueOnce(jsonResponse({ items: [], nextCursor: null, completeness: 'COMPLETE' }))
    renderPage()
    expect(await screen.findByText('Choose an authorized workspace to continue.')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Current workspace access' })).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
  })

  it('hides access and clears private caches if session recovery subsequently fails', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(selectedContext))
      .mockResolvedValueOnce(jsonResponse(selectedAccess))
      .mockResolvedValueOnce(new Response(null, { status: 503 }))
    const { queryClient } = renderPage()
    await screen.findByText('catalog.read')
    queryClient.setQueryData(['catalog', 'old'], { private: true })
    await act(async () => { await queryClient.refetchQueries({ queryKey: ['browser-session', 'context'] }) })
    expect(await screen.findByRole('alert')).toHaveTextContent('sign-in service is unavailable')
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
    expect(queryClient.getQueryData(['catalog', 'old'])).toBeUndefined()
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
  })

  it('reloads access and purges private queries when the session rotates', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(selectedContext))
      .mockResolvedValueOnce(jsonResponse(selectedAccess))
      .mockResolvedValueOnce(jsonResponse({ ...selectedContext, csrfToken: 'rotated-token' }))
      .mockResolvedValueOnce(jsonResponse({ ...selectedAccess, permissions: [] }))
    const { queryClient } = renderPage()
    await screen.findByText('catalog.read')
    queryClient.setQueryData(['catalog', 'old'], { private: true })
    fireEvent.click(screen.getByRole('button', { name: 'Refresh session' }))
    expect(await screen.findByText('No permissions are granted in this workspace.')).toBeInTheDocument()
    expect(queryClient.getQueryData(['catalog', 'old'])).toBeUndefined()
    expect(fetch).toHaveBeenNthCalledWith(3, '/api/v1/browser/rotate', expect.objectContaining({
      headers: expect.objectContaining({ 'X-CSRF-Token': 'authenticated-token' }),
    }))
  })

  it('aborts a pending access read on logout and ignores its late response', async () => {
    let finishAccess!: (value: Response) => void
    let accessSignal!: AbortSignal
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(selectedContext))
      .mockImplementationOnce((_url, options) => {
        accessSignal = options!.signal as AbortSignal
        return new Promise(resolve => { finishAccess = resolve })
      })
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(jsonResponse({ csrfToken: 'fresh-token', expiresAt: '2026-10-14T13:00:00Z' }))
    const { queryClient } = renderPage()
    queryClient.setQueryData(['catalog', 'old'], { private: true })
    fireEvent.click(await screen.findByRole('button', { name: 'Sign out' }))
    await screen.findByLabelText('Password')
    expect(accessSignal.aborted).toBe(true)
    await act(async () => finishAccess(jsonResponse(selectedAccess)))
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
    expect(queryClient.getQueryData(['catalog', 'old'])).toBeUndefined()
    expect(queryClient.getQueriesData({ queryKey: ['current-access'] })).toEqual([])
  })

  it('never restores the previous operator or workspace after logout and another login', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(selectedContext))
      .mockResolvedValueOnce(jsonResponse(selectedAccess))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(jsonResponse({ csrfToken: 'fresh-token', expiresAt: '2026-10-14T13:00:00Z' }))
      .mockResolvedValueOnce(jsonResponse({ status: 'AUTHENTICATED', context: {
        ...selectedContext, userId: 'second-operator', displayName: 'New Operator',
        businessId: undefined, activeBranchId: undefined, csrfToken: 'second-token',
      } }))
    renderPage()
    await screen.findByText('catalog.read')
    fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))
    fireEvent.change(await screen.findByLabelText('Email or phone'), { target: { value: 'new@example.com' } })
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'new-password' } })
    fireEvent.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByText('Signed in as New Operator.')).toBeInTheDocument()
    expect(screen.queryByText('catalog.read')).not.toBeInTheDocument()
    expect(screen.queryByText('Workspace selected')).not.toBeInTheDocument()
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(5))
    expect(fetch).toHaveBeenLastCalledWith('/api/v1/browser/login', expect.objectContaining({
      headers: expect.objectContaining({ 'X-CSRF-Token': 'fresh-token' }),
    }))
  })
})
