import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { ProductSearchAliases } from './ProductSearchAliases'
import { useCatalogCommands } from './useCatalogCommands'

const id = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1, csrfToken: 'csrf' } as BrowserContext
const response = (body: unknown, etag = '"0"') => new Response(JSON.stringify(body), {
  status: 200, headers: { 'Content-Type': 'application/json', ETag: etag } })
const aliases = { productId: id, version: 0, items: [{ locale: 'ur-Latn', text: 'Doodh' }] }
function Harness({ canManage = true }: { canManage?: boolean }) {
  const commands = useCatalogCommands(context)
  return <><ProductSearchAliases productId={id} context={context} canManage={canManage} verified
    commands={commands} reloadToken={0} onDirtyChange={vi.fn()} />
    {commands.pending && <button onClick={commands.replay}>Retry original aliases</button>}
  </>
}
function mount(canManage = true) {
  const client = new QueryClient()
  return { ...render(<QueryClientProvider client={client}><Harness canManage={canManage} /></QueryClientProvider>), client }
}
afterEach(() => { cleanup(); vi.restoreAllMocks() })

it('loads on demand and saves explicit aliases with the reviewed parent version', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(aliases))
    .mockResolvedValueOnce(response({ id, version: 1, status: 'READY' }, '"1"'))
    .mockResolvedValueOnce(response({ ...aliases, version: 1 }, '"1"'))
  mount()
  expect(fetch).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Open search aliases' }))
  expect(await screen.findByLabelText('Search alias 1')).toHaveValue('Doodh')
  fireEvent.change(screen.getByLabelText('Alias change reason'), { target: { value: 'Local search name' } })
  fireEvent.submit(screen.getByRole('button', { name: 'Save search aliases' }).closest('form')!)
  await screen.findByText('Search alias change accepted.')
  await waitFor(() => expect(fetch).toHaveBeenCalledTimes(3))
  const [, init] = fetch.mock.calls[1]
  expect(init?.method).toBe('PUT')
  expect(JSON.parse(String(init?.body))).toEqual({ items: aliases.items, reason: 'Local search name' })
  expect(new Headers(init?.headers).get('If-Match')).toBe('"0"')
  expect(new Headers(init?.headers).get('X-CSRF-Token')).toBe('csrf')
})

it('retries an unknown result with the original body and command key', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(aliases))
    .mockRejectedValueOnce(new TypeError('Response lost'))
    .mockResolvedValueOnce(response({ id, version: 1, status: 'READY' }, '"1"'))
    .mockResolvedValueOnce(response({ ...aliases, version: 1 }, '"1"'))
  mount(); fireEvent.click(screen.getByRole('button', { name: 'Open search aliases' }))
  await screen.findByLabelText('Search alias 1')
  fireEvent.change(screen.getByLabelText('Alias change reason'), { target: { value: 'Original reason' } })
  fireEvent.submit(screen.getByRole('button', { name: 'Save search aliases' }).closest('form')!)
  fireEvent.click(await screen.findByRole('button', { name: 'Retry original aliases' }))
  await screen.findByText('Search alias change accepted.')
  const first = fetch.mock.calls[1][1]!, retry = fetch.mock.calls[2][1]!
  expect(retry.body).toBe(first.body)
  expect(new Headers(retry.headers).get('Idempotency-Key')).toBe(new Headers(first.headers).get('Idempotency-Key'))
  expect(new Headers(retry.headers).get('If-Match')).toBe('"0"')
})

it('shows read-only Urdu aliases with direction and no mutation controls', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...aliases, items: [{ locale: 'ur', text: 'دودھ' }] }))
  mount(false); fireEvent.click(screen.getByRole('button', { name: 'Open search aliases' }))
  expect(await screen.findByText('دودھ')).toHaveAttribute('dir', 'rtl')
  expect(screen.queryByRole('button', { name: 'Save search aliases' })).not.toBeInTheDocument()
})

it('preserves dirty aliases and the reviewed ETag through a background read', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(aliases))
    .mockResolvedValueOnce(response({ ...aliases, version: 7, items: [] }, '"7"'))
    .mockRejectedValueOnce(new TypeError('Response lost'))
  const { client } = mount(); fireEvent.click(screen.getByRole('button', { name: 'Open search aliases' }))
  await screen.findByLabelText('Search alias 1')
  fireEvent.change(screen.getByLabelText('Search alias 1'), { target: { value: 'My local name' } })
  fireEvent.change(screen.getByLabelText('Alias change reason'), { target: { value: 'Keep this edit' } })
  await client.invalidateQueries({ queryKey: ['catalog'] })
  expect(screen.getByLabelText('Search alias 1')).toHaveValue('My local name')
  fireEvent.submit(screen.getByRole('button', { name: 'Save search aliases' }).closest('form')!)
  await screen.findByRole('button', { name: 'Retry original aliases' })
  expect(new Headers(fetch.mock.calls[2][1]?.headers).get('If-Match')).toBe('"0"')
})

it('clears all aliases with a required reason and adopts a reviewed reload', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(aliases))
    .mockResolvedValueOnce(response({ id, version: 1, status: 'READY' }, '"1"'))
    .mockResolvedValueOnce(response({ ...aliases, version: 1, items: [] }, '"1"'))
  mount(); fireEvent.click(screen.getByRole('button', { name: 'Open search aliases' }))
  await screen.findByLabelText('Search alias 1')
  fireEvent.click(screen.getByRole('button', { name: 'Remove alias 1' }))
  fireEvent.submit(screen.getByRole('button', { name: 'Save search aliases' }).closest('form')!)
  await screen.findByText('Enter a reason of 1 to 500 characters.')
  expect(fetch).toHaveBeenCalledTimes(1)
  fireEvent.change(screen.getByLabelText('Alias change reason'), { target: { value: 'Remove obsolete name' } })
  fireEvent.submit(screen.getByRole('button', { name: 'Save search aliases' }).closest('form')!)
  await screen.findByText('Search alias change accepted.')
  expect(JSON.parse(String(fetch.mock.calls[1][1]?.body)).items).toEqual([])
})
