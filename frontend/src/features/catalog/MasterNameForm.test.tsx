import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { Master } from '../../api/catalog'
import { MasterNameForm } from './MasterNameForm'
import { useCatalogCommands } from './useCatalogCommands'

const id = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1, csrfToken: 'csrf' } as BrowserContext
const manufacturer: Master = { id, kind: 'MANUFACTURER', code: 'MFG', names: { legal: 'Original Ltd', display: 'Original' },
  active: false, version: 0, parentId: null, pathIds: [], manufacturerId: null, dimension: null, precision: null, fractionalAllowed: null }
const brand: Master = { ...manufacturer, kind: 'BRAND', code: null, names: { en: 'Original brand' }, manufacturerId: id }
const unit: Master = { ...manufacturer, kind: 'UNIT', code: 'EA', names: { en: 'EA' }, dimension: 'COUNT', precision: 0, fractionalAllowed: false }
const response = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json', ETag: '"1"' } })
type Reload = () => Promise<{ data: Master; etag: string }>
function Harness({ value, reload, disabled }: { value: Master; reload: Reload; disabled: boolean }) {
  const commands = useCatalogCommands(context)
  return <><MasterNameForm master={value} etag={`"${value.version}"`} disabled={disabled} reloadToken={0}
    commands={commands} reload={reload} onDirtyChange={vi.fn()} />
    {commands.pending && <button onClick={commands.replay}>Retry original name change</button>}
    {commands.stale && <p>Stale master names</p>}
    {commands.followUpFailed && <p>Follow-up read failed</p>}
  </>
}
function mount(reload: Reload, value = manufacturer) {
  const client = new QueryClient()
  const wrap = (next = value, disabled = false) => <QueryClientProvider client={client}><Harness value={next} reload={reload} disabled={disabled} /></QueryClientProvider>
  const view = render(wrap())
  return { ...view, replace: (next: Master, disabled = false) => view.rerender(wrap(next, disabled)) }
}
function submit(reason = 'Correct spelling') {
  fireEvent.change(screen.getByLabelText('Name change reason'), { target: { value: reason } })
  fireEvent.submit(screen.getByRole('button', { name: 'Save master names' }).closest('form')!)
}
afterEach(() => { cleanup(); vi.restoreAllMocks() })

it.each([manufacturer, brand, unit])('saves only the reviewed names and reason for $kind', async value => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ id, version: 1, status: 'READY' }))
  mount(vi.fn().mockResolvedValue({ data: { ...value, version: 1 }, etag: '"1"' }), value)
  if (value.kind === 'MANUFACTURER') fireEvent.change(screen.getByLabelText('Manufacturer display name'), { target: { value: 'Corrected display' } })
  else fireEvent.change(screen.getByLabelText(value.kind === 'UNIT' ? 'Updated unit display name' : 'Updated brand name'), { target: { value: 'Corrected name' } })
  submit()
  await screen.findByText('Master name change accepted.')
  const [url, init] = fetch.mock.calls[0]
  expect(String(url)).toContain(value.kind === 'MANUFACTURER' ? '/manufacturers/' : value.kind === 'UNIT' ? `/units/${id}/name` : '/brands/')
  expect(init?.method).toBe('PATCH')
  expect(JSON.parse(String(init?.body))).toEqual(value.kind === 'MANUFACTURER'
    ? { legalName: 'Original Ltd', displayName: 'Corrected display', reason: 'Correct spelling' }
    : { name: 'Corrected name', reason: 'Correct spelling' })
  expect(new Headers(init?.headers).get('If-Match')).toBe('"0"')
  expect(new Headers(init?.headers).get('X-CSRF-Token')).toBe('csrf')
})

it('retains the exact unit name command across uncertain outcomes and newer background revisions', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new TypeError('Response lost'))
    .mockResolvedValueOnce(response({ id, version: 1, status: 'READY' }))
  const view = mount(vi.fn().mockResolvedValue({ data: { ...unit, version: 8, names: { en: 'Latest' } }, etag: '"8"' }), unit)
  fireEvent.change(screen.getByLabelText('Updated unit display name'), { target: { value: 'Single piece' } })
  submit('Correct display label')
  await screen.findByRole('button', { name: 'Retry original name change' })
  view.replace({ ...unit, version: 7, names: { en: 'Other name' } })
  expect(screen.getByLabelText('Updated unit display name')).toHaveValue('Single piece')
  fireEvent.click(screen.getByRole('button', { name: 'Retry original name change' }))
  await screen.findByText('Master name change accepted.')
  const first = fetch.mock.calls[0][1]!, second = fetch.mock.calls[1][1]!
  expect(second.body).toBe(first.body)
  expect(new Headers(second.headers).get('If-Match')).toBe('"0"')
  expect(new Headers(second.headers).get('Idempotency-Key')).toBe(new Headers(first.headers).get('Idempotency-Key'))
})

it('replays a lost response with the same names, reason, ETag and key after a background read', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new TypeError('Response lost'))
    .mockResolvedValueOnce(response({ id, version: 1, status: 'READY' }))
  const view = mount(vi.fn().mockResolvedValue({ data: { ...manufacturer, version: 8 }, etag: '"8"' }))
  fireEvent.change(screen.getByLabelText('Manufacturer legal name'), { target: { value: 'My correction' } })
  submit('Original reason')
  await screen.findByRole('button', { name: 'Retry original name change' })
  view.replace({ ...manufacturer, version: 7, names: { legal: 'Other edit', display: 'Other' } })
  expect(screen.getByLabelText('Manufacturer legal name')).toHaveValue('My correction')
  fireEvent.click(screen.getByRole('button', { name: 'Retry original name change' }))
  await screen.findByText('Master name change accepted.')
  const first = fetch.mock.calls[0][1]!, second = fetch.mock.calls[1][1]!
  expect(second.body).toBe(first.body)
  expect(new Headers(second.headers).get('If-Match')).toBe('"0"')
  expect(new Headers(second.headers).get('Idempotency-Key')).toBe(new Headers(first.headers).get('Idempotency-Key'))
})

it('retains stale edits until a confirmed reload reviews the replacement names and ETag', async () => {
  const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ code: 'VERSION_CONFLICT' }, 412))
    .mockResolvedValueOnce(response({ id, version: 3, status: 'READY' }))
  const fresh = { data: { ...brand, version: 2, names: { en: 'Another operator' } }, etag: '"2"' }
  const reload = vi.fn().mockResolvedValue(fresh)
  const view = mount(reload, brand)
  fireEvent.change(screen.getByLabelText('Updated brand name'), { target: { value: 'Keep my name' } }); submit()
  await screen.findByText('Stale master names'); view.replace(fresh.data)
  expect(screen.getByLabelText('Updated brand name')).toHaveValue('Keep my name')
  fireEvent.click(screen.getByRole('button', { name: 'Reload names for review' }))
  expect(confirm).toHaveBeenCalled(); expect(reload).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Reload names for review' }))
  await waitFor(() => expect(screen.getByLabelText('Updated brand name')).toHaveValue('Another operator'))
  submit('Reviewed correction'); await screen.findByText('Master name change accepted.')
  expect(new Headers(fetch.mock.calls[1][1]?.headers).get('If-Match')).toBe('"2"')
})

it('preserves names and the reviewed revision when an explicit reload fails', async () => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  const reload = vi.fn().mockRejectedValue(new Error('Read unavailable'))
  mount(reload)
  fireEvent.change(screen.getByLabelText('Manufacturer legal name'), { target: { value: 'Unsaved' } })
  fireEvent.click(screen.getByRole('button', { name: 'Reload names for review' }))
  await screen.findByRole('alert')
  expect(screen.getByLabelText('Manufacturer legal name')).toHaveValue('Unsaved')
  expect(screen.getByText('"0"')).toBeInTheDocument()
})

it('does not offer an accepted write for replay when its follow-up read fails', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ id, version: 1, status: 'READY' }))
  mount(vi.fn().mockRejectedValue(new Error('Read unavailable')))
  submit(); await screen.findByText('Follow-up read failed')
  expect(fetch).toHaveBeenCalledTimes(1)
  expect(screen.queryByRole('button', { name: 'Retry original name change' })).not.toBeInTheDocument()
})

it('validates names and reason before sending and disables edits while detail is unverified', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch')
  const view = mount(vi.fn())
  fireEvent.change(screen.getByLabelText('Manufacturer legal name'), { target: { value: ' ' } }); submit(' ')
  await screen.findByText('Enter a name of 1 to 200 characters.')
  expect(fetch).not.toHaveBeenCalled()
  view.replace(manufacturer, true)
  expect(screen.getByLabelText('Manufacturer legal name')).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Save master names' })).toBeDisabled()
})

it('does not issue a late follow-up read after the editor unmounts', async () => {
  let complete!: (response: Response) => void
  vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise(resolve => { complete = resolve }))
  const reload = vi.fn(); const view = mount(reload)
  submit(); await waitFor(() => expect(complete).toBeDefined())
  view.unmount(); complete(response({ id, version: 1, status: 'READY' }))
  await new Promise(resolve => setTimeout(resolve, 0))
  expect(reload).not.toHaveBeenCalled()
})
