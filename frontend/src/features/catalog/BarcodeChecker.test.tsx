import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { BarcodeChecker } from './BarcodeChecker'

const context = { userId: 'operator', businessId: 'business', authorizationEpoch: 1, csrfToken: 'csrf' } as BrowserContext
const valid = { symbology: 'UPC_A' as const, value: '036000291452', canonicalGtin14: '00036000291452' }
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function mount(online = true) {
  return render(<QueryClientProvider client={new QueryClient()}><BarcodeChecker context={context} online={online} /></QueryClientProvider>)
}
function enter(value = valid.value) {
  fireEvent.change(screen.getByLabelText('Barcode format'), { target: { value: 'UPC_A' } })
  fireEvent.change(screen.getByLabelText('Barcode digits'), { target: { value } })
  fireEvent.submit(screen.getByRole('button', { name: 'Check barcode' }).closest('form')!)
}

describe('BarcodeChecker', () => {
  it('preserves leading zeros and only displays the server validation result', async () => {
    const check = vi.spyOn(catalogApi, 'validateBarcode').mockResolvedValue(valid)
    mount()
    expect(check).not.toHaveBeenCalled()
    enter()
    expect(await screen.findByText(valid.canonicalGtin14)).toHaveAttribute('dir', 'ltr')
    expect(check).toHaveBeenCalledWith({ rawValue: valid.value, symbology: 'UPC_A' }, context, expect.any(AbortSignal))
    fireEvent.change(screen.getByLabelText('Barcode digits'), { target: { value: '036000291453' } })
    expect(screen.queryByText(valid.canonicalGtin14)).not.toBeInTheDocument()
  })

  it('associates malformed-input errors with the input without sending a request', async () => {
    const check = vi.spyOn(catalogApi, 'validateBarcode')
    mount()
    enter(' 036000291452')
    await screen.findByRole('alert')
    expect(screen.getByLabelText('Barcode digits')).toHaveAttribute('aria-describedby', 'barcode-input-error')
    expect(check).not.toHaveBeenCalled()
  })

  it('shows check-digit rejection and allows an explicit retry without mutation recovery', async () => {
    const check = vi.spyOn(catalogApi, 'validateBarcode')
      .mockRejectedValueOnce(new CatalogApiError(422, 'INVALID_CHECK_DIGIT')).mockResolvedValueOnce(valid)
    mount()
    enter()
    expect(await screen.findByRole('alert')).toHaveTextContent('check digit is incorrect')
    expect(check).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByRole('button', { name: 'Check barcode' }))
    await screen.findByText(valid.canonicalGtin14)
    expect(check).toHaveBeenCalledTimes(2)
  })

  it('cancels a request when its input changes and ignores a late response', async () => {
    let finish!: (value: typeof valid) => void
    const check = vi.spyOn(catalogApi, 'validateBarcode').mockImplementation(() => new Promise(resolve => { finish = resolve }))
    mount()
    enter()
    await waitFor(() => expect(check).toHaveBeenCalledTimes(1))
    fireEvent.change(screen.getByLabelText('Barcode digits'), { target: { value: '036000291453' } })
    expect(check.mock.calls[0][2]!.aborted).toBe(true)
    finish(valid)
    await waitFor(() => expect(screen.queryByText(valid.canonicalGtin14)).not.toBeInTheDocument())
  })

  it('disables validation while offline', () => {
    const check = vi.spyOn(catalogApi, 'validateBarcode')
    mount(false)
    expect(screen.getByRole('button', { name: 'Check barcode' })).toBeDisabled()
    expect(check).not.toHaveBeenCalled()
  })
})
