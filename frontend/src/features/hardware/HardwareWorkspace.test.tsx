import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { hardwareApi, HardwareApiError } from '../../api/hardware'
import { context, ids, access } from '../inventory/inventoryFixtures.test-support'
import { HardwareWorkspace } from './HardwareWorkspace'
import { hardwareJournalKey, hardwareScope, useHardwareCommand } from './useHardwareCommand'
import { artifact, device, handed, queued } from './hardwareFixtures.test-support'
const grants = ['hardware.devices.read', 'hardware.devices.manage', 'hardware.print.read', 'hardware.print.request', 'hardware.print.handoff', 'hardware.print.copy']
function Harness({ permissions }: { permissions: string[] }) { const commands = useHardwareCommand(context); return <HardwareWorkspace context={context} access={{ ...access, permissions }} commands={commands} /> }
function mount(permissions = grants) { return render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })}><Harness permissions={permissions} /></QueryClientProvider>) }
beforeEach(() => sessionStorage.clear())
afterEach(() => { cleanup(); vi.restoreAllMocks(); sessionStorage.clear() })
async function findInvoice() { fireEvent.change(screen.getByLabelText('Invoice ID'), { target: { value: ids.posting } }); fireEvent.click(screen.getByRole('button', { name: 'Discover receipt jobs' })) }
async function findDevices() { fireEvent.change(screen.getByLabelText('Register ID'), { target: { value: ids.unit } }); fireEvent.click(screen.getByRole('button', { name: 'Read register devices' })); await screen.findByText(/P1 — Printer one \/ Manual/) }
it('records explicit original job and requires resource read-back without automatic handoff', async () => {
  vi.spyOn(hardwareApi, 'devices').mockResolvedValue([device]); vi.spyOn(hardwareApi, 'discover').mockResolvedValue({ invoiceId: ids.posting, receiptVersion: 0, state: 'notRequested', jobs: [] })
  vi.spyOn(hardwareApi, 'job').mockResolvedValue(queued)
  const execute = vi.spyOn(hardwareApi, 'execute').mockResolvedValue({ id: queued.id, version: 0, status: 'QUEUED', copyNumber: 0 })
  mount(); await findDevices(); await findInvoice()
  fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Checked' } }); fireEvent.change(screen.getByLabelText('Receipt target'), { target: { value: device.id } })
  fireEvent.click(await screen.findByRole('button', { name: 'Request original receipt job' }))
  await screen.findByRole('region', { name: 'Current print job' })
  expect(execute.mock.calls[0][1]).toEqual({ operation: 'request', source: ids.posting, version: 0, body: { deviceId: device.id, reason: 'Checked' } })
  expect(execute).toHaveBeenCalledTimes(1); expect(screen.getByRole('button', { name: 'Record manual handoff intent' })).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: 'Acknowledge resource read-back' }))
  await waitFor(() => expect(screen.getByRole('button', { name: 'Record manual handoff intent' })).toBeEnabled())
})
it('recovers a saved uncertain handoff after reload without a dialog or new key', async () => {
  const intent = { operation: 'handoff', source: queued.id, version: 0, body: { reason: 'Checked' } }
  sessionStorage.setItem(hardwareJournalKey, JSON.stringify({ scope: hardwareScope(context), key: ids.approval, intent, result: null }))
  const execute = vi.spyOn(hardwareApi, 'execute').mockResolvedValue({ id: queued.id, version: 1, status: 'DELIVERY_UNCERTAIN', copyNumber: 0 })
  vi.spyOn(hardwareApi, 'job').mockResolvedValue(handed); vi.spyOn(hardwareApi, 'artifact').mockResolvedValue(artifact)
  mount(); expect(screen.queryByTitle('Frozen print receipt')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Recover original hardware command' }))
  await waitFor(() => expect(screen.getByRole('button', { name: 'Acknowledge resource read-back' })).toBeEnabled())
  expect(execute).toHaveBeenCalledWith(context, intent, ids.approval); expect(screen.queryByTitle('Frozen print receipt')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Acknowledge resource read-back' }))
  await screen.findByTitle('Frozen print receipt'); expect(execute).toHaveBeenCalledTimes(1)
})
it('requires uncertain acknowledgement and reviewed original revision for an explicit copy', async () => {
  vi.spyOn(hardwareApi, 'devices').mockResolvedValue([device]); vi.spyOn(hardwareApi, 'discover').mockResolvedValue({ invoiceId: ids.posting, receiptVersion: 0, state: 'jobs', jobs: [handed] })
  const execute = vi.spyOn(hardwareApi, 'execute').mockRejectedValue(new HardwareApiError('OUTCOME_UNKNOWN', true))
  mount(); await findDevices(); await findInvoice(); fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Customer copy' } }); fireEvent.change(screen.getByLabelText('Receipt target'), { target: { value: device.id } })
  const copy = await screen.findByRole('button', { name: 'Request explicit numbered copy' }); expect(copy).toBeDisabled()
  fireEvent.click(screen.getByRole('checkbox')); fireEvent.click(copy)
  await waitFor(() => expect(execute).toHaveBeenCalledTimes(1)); expect(execute.mock.calls[0][1]).toEqual({ operation: 'copy', source: handed.id, version: 1, body: { deviceId: device.id, acknowledgeUncertainDelivery: true, reason: 'Customer copy' } })
})
it('does not infer not-requested when discovery fails', async () => {
  vi.spyOn(hardwareApi, 'discover').mockRejectedValue(new HardwareApiError('FORBIDDEN', false, 403)); mount(); await findInvoice()
  await screen.findByRole('button', { name: 'Retry job discovery' }); expect(screen.queryByRole('button', { name: 'Request original receipt job' })).not.toBeInTheDocument()
})
it('keeps printing and mutation controls unavailable without grants', () => {
  mount([]); expect(screen.getByRole('button', { name: 'Discover receipt jobs' })).toBeDisabled(); expect(screen.queryByRole('button', { name: 'Register declared device' })).not.toBeInTheDocument()
})

it('retains a failed artifact GET through command acknowledgement until explicit retry', async () => {
  sessionStorage.setItem(hardwareJournalKey, JSON.stringify({ scope: hardwareScope(context), key: ids.approval, intent: { operation: 'handoff', source: queued.id, version: 0, body: { reason: 'Checked' } }, result: { id: queued.id, version: 1, status: 'DELIVERY_UNCERTAIN', copyNumber: 0 } }))
  const job = vi.spyOn(hardwareApi, 'job').mockResolvedValue(handed)
  const read = vi.spyOn(hardwareApi, 'artifact').mockRejectedValueOnce(new HardwareApiError('READ_FAILED')).mockResolvedValueOnce(artifact)
  mount(); await screen.findByRole('button', { name: 'Retry frozen artifact read' })
  fireEvent.click(screen.getByRole('button', { name: 'Acknowledge resource read-back' }))
  await waitFor(() => expect(screen.queryByRole('button', { name: 'Acknowledge resource read-back' })).not.toBeInTheDocument())
  expect(read).toHaveBeenCalledTimes(1); expect(job).toHaveBeenCalledTimes(1)
  expect(screen.queryByTitle('Frozen print receipt')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Retry frozen artifact read' }))
  await screen.findByTitle('Frozen print receipt'); expect(read).toHaveBeenCalledTimes(2)
})
