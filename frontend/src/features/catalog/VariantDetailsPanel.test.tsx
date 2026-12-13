import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { VariantDetailsPanel } from './VariantDetailsPanel'
import { useCatalogCommands } from './useCatalogCommands'

const id = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const productId = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1, csrfToken: 'csrf' } as BrowserContext
const details = { manufacturerPartNumber: '001-aB', countryOfOrigin: 'Pakistan', storageNotes: 'Keep dry\nAvoid sunlight' }
const snapshot = { variantId: id, productId, version: 0, details }
const response = (body: unknown, etag = '"0"', status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json', ETag: etag } })
function Harness({ canManage = true }: { canManage?: boolean }) {
  const commands = useCatalogCommands(context)
  return <><VariantDetailsPanel variantId={id} productId={productId} context={context} verified canManage={canManage}
    commands={commands} onDirtyChange={vi.fn()} />
    {commands.pending && <button onClick={commands.replay}>Retry original details</button>}
    {commands.stale && <p>Stale details</p>}
    {commands.followUpFailed && <p>Follow-up read failed</p>}
  </>
}
function mount(canManage = true) {
  const client = new QueryClient()
  return { ...render(<QueryClientProvider client={client}><Harness canManage={canManage} /></QueryClientProvider>), client }
}
async function open() {
  fireEvent.click(screen.getByRole('button', { name: 'Open descriptive details' }))
  await screen.findByLabelText('Manufacturer part number')
}
function submit(reason = 'Supplier information') {
  fireEvent.change(screen.getByLabelText('Detail change reason'), { target: { value: reason } })
  fireEvent.submit(screen.getByRole('button', { name: 'Save descriptive details' }).closest('form')!)
}
afterEach(() => { cleanup(); vi.restoreAllMocks() })

it('loads on demand and saves supplied strings, reason and the independent reviewed parent ETag', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(snapshot))
    .mockResolvedValueOnce(response({ id: productId, version: 1, status: 'DRAFT' }, '"1"'))
    .mockResolvedValueOnce(response({ ...snapshot, version: 1 }, '"1"'))
  mount(); expect(fetch).not.toHaveBeenCalled(); await open()
  expect(screen.getByLabelText('Manufacturer part number')).toHaveValue('001-aB')
  expect(screen.getByLabelText('Storage notes')).toHaveValue('Keep dry\nAvoid sunlight')
  submit(); await screen.findByText('Descriptive detail change accepted.')
  await waitFor(() => expect(fetch).toHaveBeenCalledTimes(3))
  const [url, init] = fetch.mock.calls[1]
  expect(String(url)).toContain(`/variants/${id}/descriptive-details`)
  expect(init?.method).toBe('PUT'); expect(JSON.parse(String(init?.body))).toEqual({ ...details, reason: 'Supplier information' })
  expect(new Headers(init?.headers).get('If-Match')).toBe('"0"')
  expect(new Headers(init?.headers).get('X-CSRF-Token')).toBe('csrf')
})

it('keeps the exact uncertain command and dirty values through background reads', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(snapshot))
    .mockRejectedValueOnce(new TypeError('Response lost'))
    .mockResolvedValueOnce(response({ ...snapshot, version: 7, details: null }, '"7"'))
    .mockResolvedValueOnce(response({ id: productId, version: 1, status: 'DRAFT' }, '"1"'))
    .mockResolvedValueOnce(response({ ...snapshot, version: 8 }, '"8"'))
  const { client } = mount(); await open()
  fireEvent.change(screen.getByLabelText('Manufacturer part number'), { target: { value: 'My part' } })
  submit(); await screen.findByRole('button', { name: 'Retry original details' })
  await act(async () => { await client.invalidateQueries({ queryKey: ['catalog'] }) })
  expect(screen.getByLabelText('Manufacturer part number')).toHaveValue('My part')
  fireEvent.click(screen.getByRole('button', { name: 'Retry original details' }))
  await screen.findByText('Descriptive detail change accepted.')
  const first = fetch.mock.calls[1][1]!, retry = fetch.mock.calls[3][1]!
  expect(retry.body).toBe(first.body)
  expect(new Headers(retry.headers).get('If-Match')).toBe('"0"')
  expect(new Headers(retry.headers).get('Idempotency-Key')).toBe(new Headers(first.headers).get('Idempotency-Key'))
})

it('retains stale edits until an explicitly confirmed reload adopts fresh details', async () => {
  const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(snapshot))
    .mockResolvedValueOnce(response({ code: 'VERSION_CONFLICT' }, '"2"', 412))
    .mockResolvedValueOnce(response({ ...snapshot, version: 2, details: { ...details, manufacturerPartNumber: 'Reviewed part' } }, '"2"'))
  mount(); await open(); fireEvent.change(screen.getByLabelText('Manufacturer part number'), { target: { value: 'Unsaved part' } })
  submit(); await screen.findByText('Stale details')
  expect(screen.getByLabelText('Manufacturer part number')).toHaveValue('Unsaved part')
  fireEvent.click(screen.getByRole('button', { name: 'Reload details for review' }))
  expect(fetch).toHaveBeenCalledTimes(2); expect(confirm).toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Reload details for review' }))
  await waitFor(() => expect(screen.getByLabelText('Manufacturer part number')).toHaveValue('Reviewed part'))
  expect(screen.getByText('"2"')).toBeInTheDocument()
})

it('distinguishes an accepted write with failed follow-up read from an unknown write', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(snapshot))
    .mockResolvedValueOnce(response({ id: productId, version: 1, status: 'DRAFT' }, '"1"'))
    .mockRejectedValueOnce(new TypeError('Read unavailable'))
  mount(); await open(); submit(); await screen.findByText('Follow-up read failed')
  expect(screen.queryByRole('button', { name: 'Retry original details' })).not.toBeInTheDocument()
  expect(fetch.mock.calls.filter(([, init]) => init?.method === 'PUT')).toHaveLength(1)
})

it('shows supplied details read-only without management controls', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...snapshot, details: { ...details, countryOfOrigin: 'پاکستان' } }))
  mount(false); fireEvent.click(screen.getByRole('button', { name: 'Open descriptive details' }))
  expect(await screen.findByText('پاکستان')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Save descriptive details' })).not.toBeInTheDocument()
})

it('rejects details for a different product rather than offering a write', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ ...snapshot, productId: id }))
  mount(); fireEvent.click(screen.getByRole('button', { name: 'Open descriptive details' }))
  await screen.findByRole('alert')
  expect(screen.queryByRole('button', { name: 'Save descriptive details' })).not.toBeInTheDocument()
})

it('requires a reason while permitting all supplied fields to be explicitly cleared', async () => {
  const cleared = { manufacturerPartNumber: '', countryOfOrigin: '', storageNotes: '' }
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ ...snapshot, details: null }))
    .mockResolvedValueOnce(response({ id: productId, version: 1, status: 'DRAFT' }, '"1"'))
    .mockResolvedValueOnce(response({ ...snapshot, version: 1, details: cleared }, '"1"'))
  mount(); await open(); submit(' ')
  await screen.findByText('Enter a reason of 1 to 500 characters.'); expect(fetch).toHaveBeenCalledTimes(1)
  submit('Explicitly clear details'); await screen.findByText('Descriptive detail change accepted.')
  expect(JSON.parse(String(fetch.mock.calls[1][1]?.body))).toEqual({ ...cleared, reason: 'Explicitly clear details' })
})

it('does not start late reads after the editor unmounts during a pending write', async () => {
  let finish!: (value: Response) => void
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response(snapshot))
    .mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
  const view = mount(); await open(); submit(); await waitFor(() => expect(finish).toBeDefined())
  view.unmount()
  await act(async () => { finish(response({ id: productId, version: 1, status: 'DRAFT' }, '"1"')) })
  expect(fetch).toHaveBeenCalledTimes(2)
})
