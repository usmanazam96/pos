import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { UnitConversionCalculator } from './UnitConversionCalculator'

const variant = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
const pack = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const carton = '137ba3d4-a9e2-4dab-8814-fbdd575e137b'
const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1 } as BrowserContext
const result = { variantId: variant, productId: variant, version: 3, fromUnitId: carton, toUnitId: pack, baseUnitId: variant,
  quantity: '2', convertedQuantity: '24', baseQuantity: '144', sourceMappingId: carton, sourceMappingVersion: 0,
  targetMappingId: pack, targetMappingVersion: 0 }
const mappings = [{ unitId: carton, baseFactor: '72' }, { unitId: pack, baseFactor: '6' }]
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount() {
  const client = new QueryClient()
  const wrap = (verified = true, revision = 3) => <QueryClientProvider client={client}><UnitConversionCalculator
    variantId={variant} productId={variant} context={context} mappings={mappings} verified={verified} revision={revision} /></QueryClientProvider>
  const view = render(wrap())
  return { ...view, replace: (verified: boolean, revision = 3) => view.rerender(wrap(verified, revision)) }
}
function enter(quantity = '2') {
  fireEvent.change(screen.getByLabelText('Convert from saved unit'), { target: { value: carton } })
  fireEvent.change(screen.getByLabelText('Convert to saved unit'), { target: { value: pack } })
  fireEvent.change(screen.getByLabelText('Unit conversion quantity'), { target: { value: quantity } })
  fireEvent.click(screen.getByRole('button', { name: 'Convert saved units' }))
}
it('reads only on submit and shows exact server quantities without editing mappings', async () => {
  const read = vi.spyOn(catalogApi, 'previewUnitConversion').mockResolvedValue(result)
  mount(); expect(read).not.toHaveBeenCalled(); enter()
  expect(await screen.findByRole('status', { name: 'Exact unit conversion' })).toHaveTextContent('2 → 24')
  expect(read).toHaveBeenCalledWith(variant, carton, pack, '2', context, expect.any(AbortSignal))
  fireEvent.change(screen.getByLabelText('Unit conversion quantity'), { target: { value: '3' } })
  expect(screen.queryByRole('status', { name: 'Exact unit conversion' })).not.toBeInTheDocument()
})
it('rejects malformed input before requesting a conversion', async () => {
  const read = vi.spyOn(catalogApi, 'previewUnitConversion')
  mount(); enter('1e2')
  await screen.findByRole('alert'); expect(read).not.toHaveBeenCalled()
})
it('explains precision rejection and permits explicit retry', async () => {
  const read = vi.spyOn(catalogApi, 'previewUnitConversion').mockRejectedValueOnce(new CatalogApiError(422, 'EXCESS_QUANTITY_PRECISION'))
    .mockResolvedValueOnce(result)
  mount(); enter()
  expect(await screen.findByRole('alert')).toHaveTextContent('cannot be represented exactly')
  fireEvent.click(screen.getByRole('button', { name: 'Convert saved units' }))
  await screen.findByRole('status', { name: 'Exact unit conversion' }); expect(read).toHaveBeenCalledTimes(2)
})
it('aborts superseded reads and never restores a late result', async () => {
  let finish!: (value: typeof result) => void
  const read = vi.spyOn(catalogApi, 'previewUnitConversion').mockImplementation(() => new Promise(resolve => { finish = resolve }))
  mount(); enter(); await waitFor(() => expect(read).toHaveBeenCalledOnce())
  fireEvent.change(screen.getByLabelText('Convert to saved unit'), { target: { value: carton } })
  expect(read.mock.calls[0][5]!.aborted).toBe(true); finish(result)
  await waitFor(() => expect(screen.queryByRole('status', { name: 'Exact unit conversion' })).not.toBeInTheDocument())
})
it('hides results and unit facts when reads become unverified, revisions change or the browser goes offline', async () => {
  vi.spyOn(catalogApi, 'previewUnitConversion').mockResolvedValue(result)
  const view = mount(); enter(); await screen.findByRole('status', { name: 'Exact unit conversion' })
  view.replace(false)
  expect(screen.queryByRole('status', { name: 'Exact unit conversion' })).not.toBeInTheDocument()
  expect(screen.queryByRole('option', { name: `${carton} × 72` })).not.toBeInTheDocument()
  view.replace(true, 4)
  expect(screen.queryByRole('status', { name: 'Exact unit conversion' })).not.toBeInTheDocument()
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false); fireEvent(window, new Event('offline'))
  expect(screen.getByRole('button', { name: 'Convert saved units' })).toBeDisabled()
})
