import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { artifact } from './hardwareFixtures.test-support'
import { receiptHtml, ReceiptPreview } from './ReceiptPreview'
beforeEach(() => sessionStorage.clear())
afterEach(() => { cleanup(); vi.restoreAllMocks(); sessionStorage.clear() })
it('escapes frozen strings and includes exact tender/tax/source/copy facts', () => {
  const html = receiptHtml({ ...artifact, copyNumber: 1, copyLabel: 'COPY 1', receipt: { ...artifact.receipt, item: { ...artifact.receipt.item, productName: '<script>alert(1)</script> & Urdu' } } })
  expect(html).toContain('&lt;script&gt;'); expect(html).not.toContain('<script>'); expect(html).toContain('12.34567890'); expect(html).toContain('7.65')
  expect(html).toContain('COPY 1'); expect(html).toContain(artifact.receiptDigest); expect(html).toContain('DISABLED / EXCLUSIVE / 0% / HALF_UP'); expect(html).toContain("default-src 'none'")
})
it('never prints on load/reload; saves possible invocation before a single explicit dialog', () => {
  const first = render(<ReceiptPreview artifact={artifact} scope="owner" />)
  const frame = screen.getByTitle('Frozen print receipt') as HTMLIFrameElement
  const print = vi.spyOn(frame.contentWindow!, 'print').mockImplementation(() => { expect(sessionStorage.getItem(`pos.hardware.dialog.v1:owner:${artifact.jobId}`)).toBe('possibly-opened') })
  vi.spyOn(frame.contentWindow!, 'focus').mockImplementation(() => {})
  fireEvent.load(frame); expect(print).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Open print dialog once' })); expect(print).toHaveBeenCalledTimes(1)
  expect(screen.getByRole('button', { name: 'Open print dialog once' })).toBeDisabled()
  first.unmount(); render(<ReceiptPreview artifact={artifact} scope="owner" />)
  fireEvent.load(screen.getByTitle('Frozen print receipt')); expect(screen.getByRole('button', { name: 'Open print dialog once' })).toBeDisabled()
})
it('does not open dialog if its possible invocation cannot be persisted', () => {
  render(<ReceiptPreview artifact={artifact} scope="owner" />)
  const frame = screen.getByTitle('Frozen print receipt') as HTMLIFrameElement
  const print = vi.spyOn(frame.contentWindow!, 'print').mockImplementation(() => {})
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw Error('quota') })
  fireEvent.load(frame); fireEvent.click(screen.getByRole('button', { name: 'Open print dialog once' }))
  expect(print).not.toHaveBeenCalled(); expect(screen.getByRole('alert')).toHaveTextContent('PRINT_ATTEMPT_STORAGE_UNAVAILABLE')
})
it('rechecks a marker added after preview mount before invoking a dialog', () => {
  render(<ReceiptPreview artifact={artifact} scope="owner" />)
  const frame = screen.getByTitle('Frozen print receipt') as HTMLIFrameElement
  const print = vi.spyOn(frame.contentWindow!, 'print').mockImplementation(() => {})
  fireEvent.load(frame)
  sessionStorage.setItem(`pos.hardware.dialog.v1:owner:${artifact.jobId}`, 'possibly-opened')
  fireEvent.click(screen.getByRole('button', { name: 'Open print dialog once' }))
  expect(print).not.toHaveBeenCalled(); expect(screen.getByRole('button', { name: 'Open print dialog once' })).toBeDisabled()
})
