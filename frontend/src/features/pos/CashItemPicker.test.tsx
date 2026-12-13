import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { cashItemsApi, CashItem } from '../../api/cashItems'
import { CashApiError } from '../../api/cash'
import { context, ids, time } from '../inventory/inventoryFixtures.test-support'
import { CashItemPicker } from './CashItemPicker'
const item: CashItem = { productId: ids.variant, variantId: ids.variant, unitId: ids.unit, baseFactor: '1', identifierKind: 'SKU', canonicalIdentity: 'ITEM-1', periodId: null, productVersion: 1, variantVersion: 1, asOf: time, validUntil: '2099-01-01T00:00:00Z', scope: 'CATALOG_IDENTITY_ONLY', sku: 'ITEM-1', baseUnitId: ids.unit }
afterEach(() => { cleanup(); vi.restoreAllMocks() })
describe('cash active item picker', () => {
 it('resolves scanner Enter and repeated lookups replace selection without quantity addition', async () => {
  const resolve = vi.spyOn(cashItemsApi, 'resolve').mockResolvedValue(item); const select = vi.fn()
  render(<CashItemPicker context={context} disabled={false} barcodeAllowed onSelect={select} />)
  fireEvent.change(screen.getByLabelText('SKU or barcode'), { target: { value: 'ITEM-1' } })
  fireEvent.keyDown(screen.getByLabelText('SKU or barcode'), { key: 'Enter' })
  await screen.findByText(/Selected SKU ITEM-1/)
  fireEvent.click(screen.getByRole('button', { name: 'Resolve item' }))
  await waitFor(() => expect(resolve).toHaveBeenCalledTimes(2))
  expect(select.mock.calls.filter(call => call[0] !== null)).toHaveLength(2)
 })
 it('clears old identity on edit and discards late request result', async () => {
  let finish!: (value: CashItem) => void
  vi.spyOn(cashItemsApi, 'resolve').mockReturnValue(new Promise(resolve => { finish = resolve }))
  const select = vi.fn()
  render(<CashItemPicker context={context} disabled={false} barcodeAllowed onSelect={select} />)
  fireEvent.change(screen.getByLabelText('SKU or barcode'), { target: { value: 'OLD' } })
  fireEvent.click(screen.getByRole('button', { name: 'Resolve item' }))
  fireEvent.change(screen.getByLabelText('SKU or barcode'), { target: { value: 'NEW' } })
  await act(async () => finish(item))
  expect(select).toHaveBeenLastCalledWith(null)
  expect(screen.queryByText(/Selected SKU/)).not.toBeInTheDocument()
 })
 it('leaves no selected item after unit or gate failure', async () => {
  vi.spyOn(cashItemsApi, 'resolve').mockRejectedValue(new CashApiError('CASH_ALTERNATE_UNIT_UNSUPPORTED')); const select = vi.fn()
  render(<CashItemPicker context={context} disabled={false} barcodeAllowed onSelect={select} />)
  fireEvent.change(screen.getByLabelText('SKU or barcode'), { target: { value: 'PACK' } })
  fireEvent.click(screen.getByRole('button', { name: 'Resolve item' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('CASH_ALTERNATE_UNIT_UNSUPPORTED')
  expect(select).toHaveBeenLastCalledWith(null)
 })
 it('disables barcode options without barcode permission and locks all inputs during a command', () => {
  render(<CashItemPicker context={context} disabled barcodeAllowed={false} onSelect={vi.fn()} />)
  expect(screen.getByRole('option', { name: 'EAN-13' })).toBeDisabled()
  expect(screen.getByRole('option', { name: 'UPC-A' })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Resolve item' })).toBeDisabled()
 })
})
