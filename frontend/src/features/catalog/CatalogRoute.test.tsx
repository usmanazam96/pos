import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { CatalogRoute } from './CatalogRoute'

const context = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: ['catalog.manage'], authorizationEpoch: 9, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const access = {
  userId: context.userId, displayName: context.displayName, authorizedBranches: [],
  permissions: [], fieldCapabilities: [], authorizationEpoch: context.authorizationEpoch,
}
function json(body: unknown) { return new Response(JSON.stringify(body), { status: 200 }) }
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('CatalogRoute', () => {
  it('waits for the live access response and never infers access from browser-context capabilities', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async input => {
      const path = new URL(String(input), window.location.origin).pathname
      if (path === '/api/v1/browser/context') return json(context)
      if (path === '/api/v1/access/me') return json(access)
      throw new Error(`Catalog data must not load without live grants: ${path}`)
    })
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<MemoryRouter initialEntries={['/app/catalog']}>
      <QueryClientProvider client={client}>
        <Routes><Route path="/app/catalog/*" element={<CatalogRoute />} /></Routes>
      </QueryClientProvider>
    </MemoryRouter>)

    expect(await screen.findByText('Your current access does not include a catalog capability.')).toBeInTheDocument()
    expect(fetch).toHaveBeenCalledTimes(2)
    expect(fetch.mock.calls.every(([input]) => !new URL(String(input), window.location.origin).pathname.startsWith('/api/v1/catalog'))).toBe(true)
    expect(screen.getByText('No permissions are granted in this workspace.')).toBeInTheDocument()
  })
})
