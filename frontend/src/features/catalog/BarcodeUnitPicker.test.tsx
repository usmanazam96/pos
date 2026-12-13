import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { BarcodeUnitPicker } from './BarcodeUnitPicker'

const variant = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const product = '137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const unit = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1 } as BrowserContext
const result = { data: { variantId: variant, productId: product, version: 9, edges: [], units: [
  { unitId: unit, code: 'PACK-6', baseFactor: '6', active: true, historicalUsed: false },
] }, etag: '"9"' }
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount() {
  const client = new QueryClient(); const onSelect = vi.fn()
  const wrap = (online = true, disabled = false, id = variant) => <QueryClientProvider client={client}>
    <BarcodeUnitPicker context={context} variantId={id} productId={product} verified online={online} disabled={disabled} value="" onSelect={onSelect} />
  </QueryClientProvider>
  const view = render(wrap())
  return { ...view, onSelect, replace: (online: boolean, disabled = false, id = variant) => view.rerender(wrap(online, disabled, id)) }
}
function open() { fireEvent.click(screen.getByRole('button', { name: 'Choose barcode unit from saved setup' })) }

it('reads only on demand and selects only the chosen saved unit ID', async () => {
  const read = vi.spyOn(catalogApi, 'packHierarchy').mockResolvedValue(result)
  const view = mount(); expect(read).not.toHaveBeenCalled(); open()
  expect(await screen.findByText('PACK-6')).toBeInTheDocument()
  expect(read).toHaveBeenCalledWith(variant, context, expect.any(AbortSignal))
  fireEvent.click(screen.getByRole('button', { name: 'Use this barcode unit' }))
  expect(view.onSelect).toHaveBeenCalledExactlyOnceWith(unit)
  expect(screen.queryByText('PACK-6')).not.toBeInTheDocument()
})

it('shows inactive units but does not allow selecting them', async () => {
  vi.spyOn(catalogApi, 'packHierarchy').mockResolvedValue({ ...result, data: { ...result.data, units: [{ ...result.data.units[0], active: false }] } })
  const view = mount(); open(); await screen.findByText(/Inactive unit/)
  expect(screen.getByRole('button', { name: 'Use this barcode unit' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: 'Use this barcode unit' })); expect(view.onSelect).not.toHaveBeenCalled()
})

it('hides previously loaded units after a failed refresh and offers explicit retry', async () => {
  vi.spyOn(catalogApi, 'packHierarchy').mockResolvedValueOnce(result).mockRejectedValueOnce(new CatalogApiError(403, 'FORBIDDEN')).mockResolvedValueOnce(result)
  mount(); open(); await screen.findByText('PACK-6')
  fireEvent.click(screen.getByRole('button', { name: 'Refresh barcode unit choices' }))
  await screen.findByRole('alert'); expect(screen.queryByText('PACK-6')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Refresh barcode unit choices' }))
  await screen.findByText('PACK-6')
})

it('rejects a response for another product', async () => {
  vi.spyOn(catalogApi, 'packHierarchy').mockResolvedValue({ ...result, data: { ...result.data, productId: unit } })
  const view = mount(); open(); await screen.findByRole('alert')
  expect(screen.queryByText('PACK-6')).not.toBeInTheDocument(); expect(view.onSelect).not.toHaveBeenCalled()
})

it('hides saved unit facts offline and during an unknown command', async () => {
  vi.spyOn(catalogApi, 'packHierarchy').mockResolvedValue(result)
  const view = mount(); open(); await screen.findByText('PACK-6')
  view.replace(false); expect(screen.queryByText('PACK-6')).not.toBeInTheDocument()
  view.replace(true, true); expect(screen.queryByRole('button', { name: 'Use this barcode unit' })).not.toBeInTheDocument()
})

it('aborts superseded variant reads and ignores a late old result', async () => {
  let finish!: (value: typeof result) => void
  const read = vi.spyOn(catalogApi, 'packHierarchy').mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
    .mockRejectedValueOnce(new CatalogApiError(404, 'NOT_FOUND'))
  const view = mount(); open(); await waitFor(() => expect(read).toHaveBeenCalledOnce())
  view.replace(true, false, product); await screen.findByRole('alert')
  expect(read.mock.calls[0][2]!.aborted).toBe(true); finish(result)
  await waitFor(() => expect(screen.queryByText('PACK-6')).not.toBeInTheDocument())
})
