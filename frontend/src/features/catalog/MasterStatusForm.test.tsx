import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { Master } from '../../api/catalog'
import { MasterStatusForm } from './MasterStatusForm'
import { useCatalogCommands } from './useCatalogCommands'

const id = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1, csrfToken: 'csrf' } as BrowserContext
const master: Master = { id, kind: 'CATEGORY', code: null, names: { en: 'Category' }, active: true, version: 0,
  parentId: null, pathIds: [id], manufacturerId: null, dimension: null, precision: null, fractionalAllowed: null }
const fresh = { data: { ...master, active: false, version: 1 }, etag: '"1"' }
const response = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ETag: '"1"' } })
type Reload = () => Promise<{ data: Master; etag: string }>
function Harness({ value = master, disabled = false, reload }: { value?: Master; disabled?: boolean; reload: Reload }) {
  const commands = useCatalogCommands(context)
  return <><MasterStatusForm master={value} etag={`"${value.version}"`} kind="categories" disabled={disabled}
    reloadToken={0} commands={commands} reload={reload} onDirtyChange={() => undefined} />
    {commands.pending && <button onClick={commands.replay}>Retry original status command</button>}
    {commands.stale && <p>Stale status revision</p>}
    {commands.followUpFailed && <p>Follow-up read failed</p>}
  </>
}
function mount(reload: Reload, value = master, disabled = false) {
  const client = new QueryClient()
  const wrap = (next = value, unavailable = disabled) => <QueryClientProvider client={client}><Harness value={next} disabled={unavailable} reload={reload} /></QueryClientProvider>
  const view = render(wrap())
  return { ...view, replace: (next: Master, unavailable = false) => view.rerender(wrap(next, unavailable)) }
}
function submit(reason = 'Temporarily unavailable') {
  fireEvent.change(screen.getByLabelText('Status change reason'), { target: { value: reason } })
  fireEvent.submit(screen.getByRole('button', { name: 'Save master status' }).closest('form')!)
}
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('MasterStatusForm', () => {
  it('saves an explicit boolean, reason, parent-independent master ETag and session command identity', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ id, version: 1, status: 'READY' }))
    mount(vi.fn().mockResolvedValue(fresh))
    submit()
    await screen.findByText('Status change accepted.')
    await waitFor(() => expect(screen.getByLabelText('Status change reason')).toHaveValue(''))
    const [url, init] = fetch.mock.calls[0]
    expect(String(url)).toContain(`/categories/${id}/status`)
    expect(init?.method).toBe('PATCH')
    expect(JSON.parse(String(init?.body))).toEqual({ active: false, reason: 'Temporarily unavailable' })
    const headers = new Headers(init?.headers)
    expect(headers.get('If-Match')).toBe('"0"')
    expect(headers.get('X-CSRF-Token')).toBe('csrf')
    expect(headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/i)
  })

  it('replays an uncertain status change with the same body, key and reviewed ETag after background reads', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new TypeError('response lost'))
      .mockResolvedValueOnce(response({ id, version: 1, status: 'READY' }))
    const view = mount(vi.fn().mockResolvedValue(fresh))
    submit('Original reason')
    await screen.findByRole('button', { name: 'Retry original status command' })
    view.replace({ ...master, active: false, version: 7 })
    fireEvent.click(screen.getByRole('button', { name: 'Retry original status command' }))
    await screen.findByText('Status change accepted.')
    const first = fetch.mock.calls[0][1]!, second = fetch.mock.calls[1][1]!
    expect(first.body).toBe(second.body)
    expect(new Headers(first.headers).get('Idempotency-Key')).toBe(new Headers(second.headers).get('Idempotency-Key'))
    expect(new Headers(second.headers).get('If-Match')).toBe('"0"')
  })

  it('preserves a stale reason and desired status until the operator reloads and reviews the new baseline', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ code: 'VERSION_CONFLICT' }, 412))
      .mockResolvedValueOnce(response({ id, version: 2, status: 'READY' }))
    const reload = vi.fn().mockResolvedValueOnce(fresh).mockResolvedValueOnce({ data: { ...master, version: 2 }, etag: '"2"' })
    const view = mount(reload)
    submit('Keep my reason')
    await screen.findByText('Stale status revision')
    view.replace(fresh.data)
    expect(screen.getByLabelText('Status change reason')).toHaveValue('Keep my reason')
    fireEvent.click(screen.getByRole('button', { name: 'Reload status for review' }))
    await waitFor(() => expect(reload).toHaveBeenCalledTimes(1))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Save master status' })).not.toBeDisabled())
    expect(screen.getByLabelText('Status change reason')).toHaveValue('Keep my reason')
    fireEvent.change(screen.getByLabelText('New master status'), { target: { value: 'true' } })
    fireEvent.submit(screen.getByRole('button', { name: 'Save master status' }).closest('form')!)
    await screen.findByText('Status change accepted.')
    expect(new Headers(fetch.mock.calls[1][1]?.headers).get('If-Match')).toBe('"1"')
  })

  it('never offers an accepted status change for replay when the follow-up read fails', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ id, version: 1, status: 'READY' }))
    mount(vi.fn().mockRejectedValue(new Error('read unavailable')))
    submit()
    await screen.findByText('Follow-up read failed')
    expect(screen.getByText('Status change accepted.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Retry original status command' })).not.toBeInTheDocument()
    expect(fetch).toHaveBeenCalledTimes(1)
  })

  it('adopts the first verified read before enabling a form mounted during a refetch', async () => {
    const view = mount(vi.fn().mockResolvedValue(fresh), master, true)
    expect(screen.getByRole('button', { name: 'Save master status' })).toBeDisabled()
    view.replace(fresh.data)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Save master status' })).not.toBeDisabled())
    expect(screen.getByLabelText('New master status')).toHaveValue('true')
  })

  it('requires a reason and rejects an unchanged reviewed target before writing', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    mount(vi.fn().mockResolvedValue(fresh))
    submit('')
    await screen.findByRole('alert')
    expect(screen.getByLabelText('Status change reason')).toHaveAttribute('aria-describedby', 'master-status-reason-error')
    fireEvent.change(screen.getByLabelText('New master status'), { target: { value: 'true' } })
    submit('Already active')
    expect(await screen.findByText('Choose a status different from the reviewed status.')).toBeInTheDocument()
    expect(fetch).not.toHaveBeenCalled()
  })
})
