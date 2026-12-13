import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { hardwareApi, HardwareApiError, HardwareIntent } from '../../api/hardware'
import { HardwareCommand, hardwareScope } from './useHardwareCommand'
import { ReceiptPreview } from './ReceiptPreview'

const permissions = { register: 'hardware.devices.manage', withdraw: 'hardware.devices.manage', request: 'hardware.print.request', handoff: 'hardware.print.handoff', copy: 'hardware.print.copy' }
export function HardwareWorkspace({ context, access, commands }: { context: BrowserContext; access: CurrentAccess; commands: HardwareCommand }) {
  const can = (p: string) => access.permissions.includes(p)
  const [registerInput, setRegisterInput] = useState('')
  const [register, setRegister] = useState('')
  const [invoiceInput, setInvoiceInput] = useState('')
  const [invoice, setInvoice] = useState('')
  const [jobInput, setJobInput] = useState('')
  const [selectedJob, setSelectedJob] = useState('')
  const [selectedJobVersion, setSelectedJobVersion] = useState<number>()
  const [deviceId, setDeviceId] = useState('')
  const [kind, setKind] = useState<'SCANNER' | 'RECEIPT_PRINTER'>('RECEIPT_PRINTER')
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [model, setModel] = useState('')
  const [reason, setReason] = useState('')
  const [uncertain, setUncertain] = useState(false)
  const scope = JSON.stringify([hardwareScope(context), context.authorizationEpoch, access.permissions])
  const journal = commands.matches ? commands.journal : null
  const result = journal?.result
  const printResult = result && journal && ['request', 'handoff', 'copy'].includes(journal.intent.operation) ? result : null
  const jobId = printResult?.id ?? selectedJob
  const deviceResult = result && journal && ['register', 'withdraw'].includes(journal.intent.operation) ? result : null
  const devices = useQuery({ queryKey: ['hardware', scope, 'devices', register], queryFn: ({ signal }) => hardwareApi.devices(context, register, signal), enabled: !!register && can('hardware.devices.read'), retry: false })
  const device = useQuery({ queryKey: ['hardware', scope, 'device', deviceResult?.id, deviceResult?.version], queryFn: ({ signal }) => hardwareApi.device(context, deviceResult!.id, signal), enabled: !!deviceResult && can('hardware.devices.read'), retry: false })
  const discovery = useQuery({ queryKey: ['hardware', scope, 'discovery', invoice], queryFn: ({ signal }) => hardwareApi.discover(context, invoice, signal), enabled: !!invoice && can('hardware.print.read'), retry: false })
  const job = useQuery({ queryKey: ['hardware', scope, 'job', jobId, printResult?.version ?? selectedJobVersion], queryFn: ({ signal }) => hardwareApi.job(context, jobId, signal), enabled: !!jobId && can('hardware.print.read'), retry: false })
  const reviewedJob = !job.isFetching && !job.isError ? job.data : undefined
  const artifact = useQuery({ queryKey: ['hardware', scope, 'artifact', reviewedJob?.id, reviewedJob?.version], queryFn: ({ signal }) => hardwareApi.artifact(context, reviewedJob!, signal), enabled: reviewedJob?.state === 'DELIVERY_UNCERTAIN' && can('hardware.print.read'), retry: false })
  const rows = !devices.isFetching && !devices.isError ? devices.data : undefined
  const found = !discovery.isFetching && !discovery.isError ? discovery.data : undefined
  const target = rows?.find(d => d.id === deviceId && d.kind === 'RECEIPT_PRINTER' && d.status === 'REGISTERED')
  const root = found?.jobs[0]
  const locked = commands.busy || commands.blocked || !!commands.journal
  const submit = (intent: HardwareIntent) => { if (can(permissions[intent.operation])) commands.submit(intent) }
  const error = (failure: unknown) => failure instanceof HardwareApiError ? failure.code : 'HARDWARE_READ_UNAVAILABLE'
  const readback = !!result && (deviceResult ? !device.isFetching && !device.isError && !!device.data : !!reviewedJob)
  return <section aria-labelledby="hardware-title"><h1 id="hardware-title">Receipt devices and jobs</h1>
    <p><a href="/app/pos">Return to cash sale</a>. A print request never posts a sale or collects cash. Declared manual devices are not commissioned hardware.</p>
    {commands.blocked && <p role="alert">Saved-command storage is invalid or unavailable. Writes are blocked; preserve this tab and resolve the original operation before clearing data.</p>}
    {commands.journal && !commands.matches && <p role="alert">A saved hardware command belongs to another user, business or branch. Return to its original context to recover it.</p>}
    {commands.error && <p role="alert">{commands.error}</p>}
    {journal && !result && <section aria-label="Hardware outcome unknown"><p role="alert">Outcome unknown. Recover the identical original command; do not create another job or print.</p><p>Original key: {journal.key}</p><button disabled={commands.busy || commands.blocked || !can(permissions[journal.intent.operation])} onClick={commands.replay}>Recover original hardware command</button></section>}
    {result && <section aria-label="Hardware command recorded"><p>Recorded command result: {result.status}, revision {result.version}, ID {result.id}. Read current resource state below; replay does not reset it.</p>
      {deviceResult && (device.isError ? <p role="alert">{error(device.error)} <button onClick={() => void device.refetch()}>Retry device read</button></p> : !device.isFetching && device.data && <p>Current device: {device.data.code}, {device.data.status}, revision {device.data.version}</p>)}
      <button disabled={!readback || commands.busy} onClick={() => { if (printResult) { setSelectedJob(printResult.id); setSelectedJobVersion(printResult.version) }; commands.acknowledge(); if (register) void devices.refetch(); if (invoice) void discovery.refetch() }}>Acknowledge resource read-back</button>
    </section>}
    <fieldset disabled={locked}><legend>Device ownership</legend>
      <label>Register ID<input value={registerInput} onChange={e => setRegisterInput(e.target.value)} /></label>
      <button disabled={!z.uuid().safeParse(registerInput).success || !can('hardware.devices.read')} onClick={() => { setRegister(registerInput); setDeviceId(''); if (register === registerInput) void devices.refetch() }}>Read register devices</button>
      <label>Reason<input maxLength={500} value={reason} onChange={e => setReason(e.target.value)} /></label>
      {can('hardware.devices.manage') && <><label>Device kind<select value={kind} onChange={e => setKind(e.target.value as typeof kind)}><option value="RECEIPT_PRINTER">Browser receipt dialog</option><option value="SCANNER">HID keyboard scanner</option></select></label>
        <label>Device code<input maxLength={32} value={code} onChange={e => setCode(e.target.value)} /></label><label>Device name<input maxLength={200} value={name} onChange={e => setName(e.target.value)} /></label><label>Device model<input maxLength={200} value={model} onChange={e => setModel(e.target.value)} /></label>
        <button disabled={!register} onClick={() => submit({ operation: 'register', body: { registerId: register, kind, code, name, model, reason } })}>Register declared device</button></>}
    </fieldset>
    {devices.isError && <p role="alert">{error(devices.error)} <button onClick={() => void devices.refetch()}>Retry device list</button></p>}
    {rows && <ul>{rows.map(d => <li key={d.id}>{d.code} — {d.name} / {d.model} / {d.kind} / {d.status} / revision {d.version}
      {d.status === 'REGISTERED' && can('hardware.devices.manage') && <button disabled={locked} onClick={() => submit({ operation: 'withdraw', source: d.id, version: 0, body: { reason } })}>Withdraw {d.code} permanently</button>}</li>)}</ul>}
    <fieldset disabled={locked}><legend>Find a committed receipt or print job</legend>
      <label>Invoice ID<input value={invoiceInput} onChange={e => setInvoiceInput(e.target.value)} /></label><button disabled={!z.uuid().safeParse(invoiceInput).success || !can('hardware.print.read')} onClick={() => { setInvoice(invoiceInput); setSelectedJob(''); setSelectedJobVersion(undefined); setUncertain(false); if (invoice === invoiceInput) void discovery.refetch() }}>Discover receipt jobs</button>
      <label>Existing print job ID<input value={jobInput} onChange={e => setJobInput(e.target.value)} /></label><button disabled={!z.uuid().safeParse(jobInput).success || !can('hardware.print.read')} onClick={() => { setSelectedJob(jobInput); setSelectedJobVersion(undefined); setUncertain(false); if (selectedJob === jobInput) void job.refetch() }}>Read existing print job</button>
      <label>Receipt target<select value={target?.id ?? ''} onChange={e => setDeviceId(e.target.value)}><option value="">Select registered receipt device</option>{rows?.filter(d => d.kind === 'RECEIPT_PRINTER' && d.status === 'REGISTERED').map(d => <option key={d.id} value={d.id}>{d.code} — {d.name}</option>)}</select></label>
      {found?.state === 'notRequested' && <><p>No print job was requested. Sale remains committed.</p><button disabled={!target || !can('hardware.print.request')} onClick={() => submit({ operation: 'request', source: invoice, version: 0, body: { deviceId, reason } })}>Request original receipt job</button></>}
    </fieldset>
    {discovery.isError && <p role="alert">{error(discovery.error)} <button onClick={() => void discovery.refetch()}>Retry job discovery</button></p>}
    {found?.jobs.map(j => <p key={j.id}><button disabled={locked} onClick={() => { setSelectedJob(j.id); setSelectedJobVersion(j.version) }}>{j.copyNumber === 0 ? 'ORIGINAL' : `COPY ${j.copyNumber}`} — {j.id} — {j.state}</button></p>)}
    {job.isError && <p role="alert">{error(job.error)} <button onClick={() => void job.refetch()}>Retry job read</button></p>}
    {reviewedJob && <section aria-label="Current print job"><h2>{reviewedJob.copyNumber === 0 ? 'ORIGINAL' : `COPY ${reviewedJob.copyNumber}`}</h2><p>Job {reviewedJob.id}; invoice {reviewedJob.invoiceId}; register {reviewedJob.registerId}; device {reviewedJob.deviceId}; {reviewedJob.state}; revision {reviewedJob.version}; handoff attempts {reviewedJob.attemptCount}.</p>
      <button disabled={commands.busy} onClick={() => void job.refetch()}>Refresh current job</button>
      {reviewedJob.state === 'QUEUED' && <><p>Record uncertain handoff before fetching the protected receipt. This action does not open a dialog.</p><button disabled={locked || !can('hardware.print.handoff')} onClick={() => submit({ operation: 'handoff', source: reviewedJob.id, version: 0, body: { reason } })}>Record manual handoff intent</button></>}
      {reviewedJob.state === 'DELIVERY_UNCERTAIN' && <p>Delivery uncertain. Read-back, reload and recovery never open the print dialog automatically.</p>}
    </section>}
    {root && <fieldset disabled={locked}><legend>Explicit numbered copy of discovered original</legend><p>Original {root.id}, reviewed revision {root.version}, {root.state}. The selected target must belong to register {root.registerId}.</p>
      <label><input type="checkbox" checked={uncertain} onChange={e => setUncertain(e.target.checked)} />I acknowledge the original may already have printed.</label>
      <button disabled={!target || target.registerId !== root.registerId || (root.state === 'DELIVERY_UNCERTAIN' && !uncertain) || !can('hardware.print.copy')} onClick={() => submit({ operation: 'copy', source: root.id, version: root.version, body: { deviceId, acknowledgeUncertainDelivery: uncertain, reason } })}>Request explicit numbered copy</button>
    </fieldset>}
    {artifact.isError && reviewedJob?.state === 'DELIVERY_UNCERTAIN' && <p role="alert">{error(artifact.error)} <button onClick={() => void artifact.refetch()}>Retry frozen artifact read</button></p>}
    {!artifact.isFetching && !artifact.isError && artifact.data && reviewedJob?.state === 'DELIVERY_UNCERTAIN' && !locked && can('hardware.print.handoff') && <ReceiptPreview key={`${scope}:${artifact.data.jobId}`} scope={hardwareScope(context)} artifact={artifact.data} />}
  </section>
}
