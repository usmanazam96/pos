import { z } from 'zod'
import { BrowserContext } from './browserSession'
import { receiptSchema } from './cash'

const id = z.uuid()
const revision = z.number().int().nonnegative().refine(Number.isSafeInteger)
const digest = z.string().regex(/^[a-f0-9]{64}$/)
const instant = z.iso.datetime({ offset: true })
const reason = z.string().trim().min(1).max(500)
export const deviceSchema = z.object({ id, branchId: id, registerId: id, kind: z.enum(['SCANNER', 'RECEIPT_PRINTER']), transport: z.enum(['HID_KEYBOARD', 'BROWSER_DIALOG']), code: z.string(), name: z.string(), model: z.string(), status: z.enum(['REGISTERED', 'WITHDRAWN']), version: revision, createdBy: id, createdAt: instant, reason: z.string(), scope: z.literal('DECLARED_MANUAL_CHANNEL_ONLY') }).strict().refine(d => d.transport === (d.kind === 'SCANNER' ? 'HID_KEYBOARD' : 'BROWSER_DIALOG') && d.version === (d.status === 'REGISTERED' ? 0 : 1))
export const jobSchema = z.object({ id, branchId: id, invoiceId: id, registerId: id, deviceId: id, receiptVersion: z.literal(0), receiptDigest: digest, copyNumber: z.number().int().min(0).max(99), originalJobId: id.nullable(), uncertainAcknowledged: z.boolean(), observedOriginalVersion: z.union([z.literal(0), z.literal(1)]).nullable(), state: z.enum(['QUEUED', 'DELIVERY_UNCERTAIN']), attemptCount: z.union([z.literal(0), z.literal(1)]), handoffId: id.nullable(), version: z.union([z.literal(0), z.literal(1)]), createdBy: id, createdAt: instant, reason: z.string(), channel: z.literal('BROWSER_DIALOG'), templateVersion: z.literal(1) }).strict().refine(j => (j.state === 'QUEUED' ? j.version === 0 && j.attemptCount === 0 && j.handoffId === null : j.version === 1 && j.attemptCount === 1 && j.handoffId !== null) && (j.copyNumber === 0 ? j.originalJobId === null && j.observedOriginalVersion === null && !j.uncertainAcknowledged : j.originalJobId !== null && j.observedOriginalVersion !== null && (j.observedOriginalVersion === 0 || j.uncertainAcknowledged)))
export type HardwareDevice = z.infer<typeof deviceSchema>
export type PrintJob = z.infer<typeof jobSchema>
export const artifactSchema = z.object({ jobId: id, copyNumber: z.number().int().min(0).max(99), originalJobId: id.nullable(), copyLabel: z.string(), receiptDigest: digest, channel: z.literal('BROWSER_DIALOG'), templateVersion: z.literal(1), receipt: receiptSchema.shape.receipt, deliveryEvidence: z.literal('BROWSER_HANDOFF_ONLY_NOT_PHYSICAL_OUTPUT') }).strict()
export type ReceiptArtifact = z.infer<typeof artifactSchema>
export const hardwareIntentSchema = z.discriminatedUnion('operation', [
  z.object({ operation: z.literal('register'), body: z.object({ registerId: id, kind: z.enum(['SCANNER', 'RECEIPT_PRINTER']), code: z.string().trim().min(1).max(32), name: z.string().trim().min(1).max(200), model: z.string().trim().min(1).max(200), reason }).strict() }).strict(),
  z.object({ operation: z.literal('withdraw'), source: id, version: z.literal(0), body: z.object({ reason }).strict() }).strict(),
  z.object({ operation: z.literal('request'), source: id, version: z.literal(0), body: z.object({ deviceId: id, reason }).strict() }).strict(),
  z.object({ operation: z.literal('handoff'), source: id, version: z.literal(0), body: z.object({ reason }).strict() }).strict(),
  z.object({ operation: z.literal('copy'), source: id, version: z.union([z.literal(0), z.literal(1)]), body: z.object({ deviceId: id, acknowledgeUncertainDelivery: z.boolean(), reason }).strict() }).strict(),
])
export type HardwareIntent = z.infer<typeof hardwareIntentSchema>
export const hardwareResultSchema = z.object({ id, version: z.union([z.literal(0), z.literal(1)]), status: z.enum(['REGISTERED', 'WITHDRAWN', 'QUEUED', 'DELIVERY_UNCERTAIN']), copyNumber: z.number().int().min(0).max(99).nullable() }).strict()
export class HardwareApiError extends Error {
  constructor(public readonly code: string, public readonly uncertain = false, public readonly status?: number) { super(code) }
}
async function request<T>(path: string, schema: z.ZodType<T>, context: BrowserContext, command?: { body: unknown; key?: string; version?: number }, signal?: AbortSignal): Promise<T> {
  let response: Response
  try { response = await fetch('/api/v1/hardware' + path, { method: command ? 'POST' : 'GET', credentials: 'same-origin', cache: 'no-store', signal,
    headers: { Accept: 'application/json', ...(command ? { 'Content-Type': 'application/json', 'X-CSRF-Token': context.csrfToken } : {}), ...(command?.key ? { 'Idempotency-Key': command.key } : {}), ...(command?.version !== undefined ? { 'If-Match': `"${command.version}"` } : {}) }, ...(command ? { body: JSON.stringify(command.body) } : {}) }) }
  catch { throw new HardwareApiError('HARDWARE_NETWORK_ERROR', !!command?.key) }
  if (!response.ok) {
    let code = 'HARDWARE_REQUEST_FAILED'
    try { const body = await response.json() as { code?: unknown }; if (typeof body.code === 'string' && /^[A-Z0-9_]{1,100}$/.test(body.code)) code = body.code } catch { /* Never display untrusted messages. */ }
    throw new HardwareApiError(code, !!command?.key && (response.status >= 500 || [408, 429].includes(response.status)), response.status)
  }
  try { return schema.parse(await response.json() as unknown) } catch { throw new HardwareApiError('INVALID_HARDWARE_RESPONSE', !!command?.key) }
}
const pathId = (value: string) => encodeURIComponent(id.parse(value))
function check(condition: boolean) { if (!condition) throw new HardwareApiError('INVALID_HARDWARE_SOURCE') }
export const hardwareApi = {
  async devices(context: BrowserContext, register: string, signal?: AbortSignal) {
    const rows = await request(`/registers/${pathId(register)}/devices`, z.array(deviceSchema).max(100), context, undefined, signal)
    rows.forEach(d => check(d.branchId === context.activeBranchId && d.registerId === register)); return rows
  },
  async device(context: BrowserContext, source: string, signal?: AbortSignal) { const d = await request(`/devices/${pathId(source)}`, deviceSchema, context, undefined, signal); check(d.id === source && d.branchId === context.activeBranchId); return d },
  async discover(context: BrowserContext, invoice: string, signal?: AbortSignal) {
    const value = await request(`/receipts/${pathId(invoice)}/print-jobs`, z.object({ invoiceId: id, receiptVersion: z.literal(0), state: z.enum(['notRequested', 'jobs']), jobs: z.array(jobSchema).max(100) }).strict(), context, undefined, signal)
    check(value.invoiceId === invoice && (value.state === 'notRequested' ? value.jobs.length === 0 : value.jobs.length > 0))
    value.jobs.forEach((j, i) => check(j.branchId === context.activeBranchId && j.invoiceId === invoice && j.copyNumber === i && (i === 0 || j.originalJobId === value.jobs[0].id))); return value
  },
  async job(context: BrowserContext, source: string, signal?: AbortSignal) { const j = await request(`/print-jobs/${pathId(source)}`, jobSchema, context, undefined, signal); check(j.id === source && j.branchId === context.activeBranchId); return j },
  async artifact(context: BrowserContext, job: PrintJob, signal?: AbortSignal) {
    const a = await request(`/print-jobs/${pathId(job.id)}/artifact`, artifactSchema, context, undefined, signal)
    check(job.state === 'DELIVERY_UNCERTAIN' && a.jobId === job.id && a.copyNumber === job.copyNumber && a.originalJobId === job.originalJobId && a.copyLabel === (job.copyNumber === 0 ? 'ORIGINAL' : `COPY ${job.copyNumber}`) && a.receiptDigest === job.receiptDigest && a.receipt.invoiceId === job.invoiceId && a.receipt.registerId === job.registerId && a.receipt.branchId === context.activeBranchId); return a
  },
  async execute(context: BrowserContext, raw: HardwareIntent, key: string) {
    const intent = hardwareIntentSchema.parse(raw); id.parse(key)
    const path = intent.operation === 'register' ? '/devices' : intent.operation === 'withdraw' ? `/devices/${pathId(intent.source)}/withdraw` : intent.operation === 'request' ? `/receipts/${pathId(intent.source)}/print-jobs` : `/print-jobs/${pathId(intent.source)}/${intent.operation === 'copy' ? 'copies' : 'handoff'}`
    const result = await request(path, hardwareResultSchema, context, { body: intent.body, key, ...('version' in intent ? { version: intent.version } : {}) })
    const status = ({ register: 'REGISTERED', withdraw: 'WITHDRAWN', request: 'QUEUED', copy: 'QUEUED', handoff: 'DELIVERY_UNCERTAIN' } as const)[intent.operation]
    // Successful but malformed acknowledgement is an unknown outcome, never a fresh command.
    if (result.status !== status || result.version !== (intent.operation === 'withdraw' || intent.operation === 'handoff' ? 1 : 0) || ((intent.operation === 'register' || intent.operation === 'withdraw') ? result.copyNumber !== null : result.copyNumber === null) || ((intent.operation === 'withdraw' || intent.operation === 'handoff') && result.id !== intent.source) || (intent.operation === 'request' && result.copyNumber !== 0) || (intent.operation === 'copy' && !result.copyNumber)) throw new HardwareApiError('INVALID_HARDWARE_RESPONSE', true)
    return result
  },
}
