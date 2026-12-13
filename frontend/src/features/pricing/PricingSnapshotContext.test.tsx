import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { PricingSnapshotContext } from './PricingSnapshotContext'
import { SavedEvaluation } from '../../api/pricing'

const preview = { id: '33333333-4444-4555-8666-777777777777', sourceType: 'RETAIL_SIMULATION',
  sourceId: '44444444-5555-4666-8777-888888888888', sourceVersion: 0, basis: 'RETAIL_SIMULATION',
  branchId: '55555555-6666-4777-8888-999999999999', createdAt: '2026-12-08T10:00:00Z', expiresAt: '2026-12-08T10:00:02Z' } as SavedEvaluation
afterEach(() => { cleanup(); vi.useRealTimers(); vi.restoreAllMocks() })

it('updates exactly at expiry without reads and cleans up its clock timer', () => {
  vi.useFakeTimers(); vi.setSystemTime(new Date('2026-12-08T10:00:01Z'))
  const fetch = vi.spyOn(globalThis, 'fetch'); const view = render(<PricingSnapshotContext preview={preview} />)
  expect(screen.getByRole('status')).toHaveTextContent('has not been reached')
  act(() => { vi.advanceTimersByTime(1000) })
  expect(screen.getByRole('status')).toHaveTextContent('Preview expiry reached')
  expect(fetch).not.toHaveBeenCalled(); view.unmount(); expect(vi.getTimerCount()).toBe(0)
})
it('labels future creation or inconsistent expiry as unassessed timing', () => {
  vi.useFakeTimers(); vi.setSystemTime(new Date('2026-12-08T09:59:59Z'))
  const view = render(<PricingSnapshotContext preview={preview} />)
  expect(screen.getByRole('status')).toHaveTextContent('cannot be assessed')
  vi.setSystemTime(new Date('2026-12-08T10:00:01Z')); fireEvent(window, new Event('focus'))
  expect(screen.getByRole('status')).toHaveTextContent('has not been reached')
  view.rerender(<PricingSnapshotContext preview={{ ...preview, expiresAt: preview.createdAt }} />)
  expect(screen.getByRole('status')).toHaveTextContent('cannot be assessed')
})
it('shows captured references and revision zero only on expansion, with no current-source requests', () => {
  const fetch = vi.spyOn(globalThis, 'fetch'); render(<PricingSnapshotContext preview={preview} />)
  expect(screen.queryByText(preview.sourceId)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Review captured source' }))
  expect(screen.getByText(preview.sourceId)).toBeInTheDocument(); expect(screen.getByText(preview.branchId)).toBeInTheDocument()
  expect(screen.getByText('Captured source version').nextElementSibling).toHaveTextContent('0')
  fireEvent.click(screen.getByRole('button', { name: 'Review captured source' }))
  expect(screen.queryByText(preview.sourceId)).not.toBeInTheDocument(); expect(fetch).not.toHaveBeenCalled()
})
