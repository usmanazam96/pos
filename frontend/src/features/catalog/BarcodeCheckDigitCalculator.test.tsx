import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { BarcodeCheckDigitCalculator } from './BarcodeCheckDigitCalculator'

const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1 } as BrowserContext
const valid = { symbology: 'UPC_A' as const, value: '036000291452', canonicalGtin14: '00036000291452' }
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount() {
  const client = new QueryClient()
  const wrap = (online: boolean) => <QueryClientProvider client={client}><BarcodeCheckDigitCalculator context={context} online={online} /></QueryClientProvider>
  const view = render(wrap(true))
  return { ...view, offline: () => view.rerender(wrap(false)) }
}
function enter(value = '03600029145') {
  fireEvent.change(screen.getByLabelText('Calculation barcode format'), { target: { value: 'UPC_A' } })
  fireEvent.change(screen.getByLabelText('Digits without check digit'), { target: { value } })
  fireEvent.submit(screen.getByRole('button', { name: 'Calculate check digit' }).closest('form')!)
}

it('calculates on explicit submit, preserves leading zeros and identifies the unassigned result', async () => {
  const calculate = vi.spyOn(catalogApi, 'completeBarcode').mockResolvedValue(valid)
  mount()
  expect(calculate).not.toHaveBeenCalled()
  enter()
  expect(await screen.findByText(valid.value)).toHaveAttribute('dir', 'ltr')
  expect(screen.getByText('2')).toBeInTheDocument()
  expect(calculate).toHaveBeenCalledWith({ digits: '03600029145', symbology: 'UPC_A' }, context, expect.any(AbortSignal))
  expect(screen.getByText(/does not allocate a number/)).toBeInTheDocument()
})

it.each([' 03600029145', '036000291452', '٠٣٦٠٠٠٢٩١٤٥', '0360002914A'])('rejects malformed supplied digits without a request: %s', async digits => {
  const calculate = vi.spyOn(catalogApi, 'completeBarcode')
  mount(); enter(digits)
  await screen.findByRole('alert')
  expect(screen.getByLabelText('Digits without check digit')).toHaveAttribute('aria-describedby', 'barcode-calculation-error')
  expect(calculate).not.toHaveBeenCalled()
})

it('aborts replaced input and ignores an old response', async () => {
  let finish!: (value: typeof valid) => void
  const calculate = vi.spyOn(catalogApi, 'completeBarcode').mockImplementation(() => new Promise(resolve => { finish = resolve }))
  mount(); enter()
  await waitFor(() => expect(calculate).toHaveBeenCalledOnce())
  fireEvent.change(screen.getByLabelText('Digits without check digit'), { target: { value: '03600029146' } })
  expect(calculate.mock.calls[0][2]!.aborted).toBe(true)
  finish(valid)
  await waitFor(() => expect(screen.queryByLabelText('Calculated barcode number')).not.toBeInTheDocument())
})

it('hides prior results on offline or failed refresh and supports an explicit retry', async () => {
  const calculate = vi.spyOn(catalogApi, 'completeBarcode').mockResolvedValueOnce(valid)
    .mockRejectedValueOnce(new CatalogApiError(403, 'FORBIDDEN')).mockResolvedValueOnce(valid)
  const view = mount(); enter()
  await screen.findByText(valid.value)
  fireEvent.click(screen.getByRole('button', { name: 'Calculate check digit' }))
  await screen.findByRole('alert')
  expect(screen.queryByLabelText('Calculated barcode number')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Calculate check digit' }))
  await screen.findByText(valid.value)
  view.offline()
  expect(screen.queryByText(valid.value)).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Calculate check digit' })).toBeDisabled()
  expect(calculate).toHaveBeenCalledTimes(3)
})
