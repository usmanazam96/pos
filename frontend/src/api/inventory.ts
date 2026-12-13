import { z } from 'zod'
import { BrowserContext } from './browserSession'

const uuid = z.uuid()
const version = z.number().int().nonnegative().refine(Number.isSafeInteger)
const decimal = z.string().regex(/^(?:0|[1-9][0-9]*)(?:\.[0-9]+)?$/)
const instant = z.iso.datetime({ offset: true })
const region = z.object({ id: uuid, branchId: uuid, timezone: z.string(), reason: z.string(), actorId: uuid,
  version: z.literal(0), createdAt: instant }).strict()
const location = z.object({ id: uuid, branchId: uuid, code: z.string(), name: z.string(),
  type: z.enum(['SELLABLE', 'QUARANTINE', 'TRANSIT']), reason: z.string(), actorId: uuid,
  version: z.literal(0), createdAt: instant }).strict()
const policy = z.object({ id: uuid, branchId: uuid, maximumBranchValuePkr: decimal, reason: z.string(),
  actorId: uuid, createdAt: instant }).strict()
const capture = z.object({ variantId: uuid, productId: uuid, baseUnitId: uuid, productVersion: version,
  unitVersion: version, trackingPolicyId: uuid, trackingVersion: version,
  baseKind: z.enum(['PIECE', 'PACK', 'MASS', 'VOLUME', 'LENGTH']) }).strict()
const source = z.object({ id: uuid, branchId: uuid, locationId: uuid, catalog: capture, baseQuantity: decimal,
  totalCostPkr: decimal, evidenceReference: z.string(), reason: z.string(), proposerId: uuid,
  regionId: uuid, regionVersion: z.literal(0), timezone: z.string(), businessDate: z.iso.date(), capturedAt: instant }).strict()
const approval = z.object({ id: uuid, sourceId: uuid, approverId: uuid, reason: z.string(), approvedAt: instant }).strict()
const posting = z.object({ id: uuid, sourceId: uuid, approvalId: uuid, policyId: uuid, actorId: uuid,
  reason: z.string(), postedAt: instant }).strict()
const detail = z.object({ source, approval: approval.nullable(), posting: posting.nullable(),
  status: z.enum(['AWAITING_APPROVAL', 'APPROVED_PENDING_POSTING', 'POSTED']), version }).strict().refine(value => {
  if (value.approval && value.approval.sourceId.toLowerCase() !== value.source.id.toLowerCase()) return false
  if (value.approval?.approverId.toLowerCase() === value.source.proposerId.toLowerCase()) return false
  if (value.status === 'AWAITING_APPROVAL') return value.version === 0 && value.approval === null && value.posting === null
  if (value.status === 'APPROVED_PENDING_POSTING') return value.version === 1 && value.approval !== null && value.posting === null
  return value.version === 2 && value.approval !== null && value.posting !== null
    && value.posting.sourceId.toLowerCase() === value.source.id.toLowerCase()
    && value.posting.approvalId.toLowerCase() === value.approval.id.toLowerCase()
    && value.posting.actorId.toLowerCase() === value.approval.approverId.toLowerCase()
})
const balance = z.object({ locationId: uuid, variantId: uuid, baseUnitId: uuid, segmentKey: z.literal('UNTRACKED'),
  onHand: decimal, version }).strict()
const valuation = z.object({ branchId: uuid, variantId: uuid, ownedQuantity: decimal, carryingValuePkr: decimal,
  averageBaseCostPkr: decimal, averageResidualPkr: decimal, version }).strict()
const movement = z.object({ id: uuid, sourceId: uuid, postingId: uuid, locationId: uuid, variantId: uuid,
  baseUnitId: uuid, baseQuantity: decimal, baseFactor: z.literal('1'), unitVersion: version, trackingVersion: version,
  businessDate: z.iso.date(), timezone: z.string(), occurredAt: instant, actorId: uuid, reason: z.string() }).strict()
const mutation = (status: 'AWAITING_APPROVAL' | 'APPROVED_PENDING_POSTING', revision: number) =>
  z.object({ id: uuid, version: z.literal(revision), status: z.literal(status) }).strict()
const posted = z.object({ sourceId: uuid, postingId: uuid, movementId: uuid, costEventId: uuid,
  version: z.literal(2), status: z.literal('POSTED') }).strict()

export type InventoryRegion = z.infer<typeof region>
export type InventoryLocation = z.infer<typeof location>
export type OpeningDetail = z.infer<typeof detail>
export type InventoryPolicy = z.infer<typeof policy>
export type StockBalance = z.infer<typeof balance>
export type StockValuation = z.infer<typeof valuation>
export type StockMovement = z.infer<typeof movement>
export type InventoryOperation = 'region' | 'location' | 'policy' | 'propose' | 'approve' | 'post'
export interface InventoryIntent {
  operation: InventoryOperation
  body: Record<string, string>
  sourceId?: string
  version?: 0 | 1
}
export interface InventoryReceipt {
  operation: InventoryOperation
  id: string
  status: string
  version: number
  movementId?: string
  costEventId?: string
}
export class InventoryApiError extends Error {
  constructor(public readonly code: string, public readonly uncertain: boolean, public readonly status?: number) { super(code) }
}
function invalid(uncertain: boolean): never { throw new InventoryApiError('INVALID_INVENTORY_RESPONSE', uncertain) }
const same = (a: string, b: string) => a.toLowerCase() === b.toLowerCase()
function branch(context: BrowserContext, actual: string, uncertain = false) {
  if (!context.activeBranchId || !same(context.activeBranchId, actual)) invalid(uncertain)
}
async function request<T>(path: string, schema: z.ZodType<T>, signal?: AbortSignal,
  command?: { context: BrowserContext; body: Record<string, string>; key: string; version?: number }): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, { method: command ? 'POST' : 'GET', credentials: 'same-origin', cache: 'no-store', signal,
      headers: { Accept: 'application/json', ...(command ? { 'Content-Type': 'application/json',
        'X-CSRF-Token': command.context.csrfToken, 'Idempotency-Key': command.key,
        ...(command.version !== undefined ? { 'If-Match': `"${command.version}"` } : {}) } : {}) },
      ...(command ? { body: JSON.stringify(command.body) } : {}) })
  } catch { throw new InventoryApiError('INVENTORY_NETWORK_ERROR', !!command) }
  if (!response.ok) {
    let code = 'INVENTORY_REQUEST_FAILED'
    try {
      const payload = await response.json() as { code?: unknown }
      if (typeof payload.code === 'string' && /^[A-Z0-9_]{1,100}$/.test(payload.code)) code = payload.code
    } catch { /* Do not display an untrusted server message. */ }
    throw new InventoryApiError(code, !!command && (response.status >= 500 || response.status === 429), response.status)
  }
  try {
    const parsed = schema.safeParse(await response.json() as unknown)
    if (!parsed.success) invalid(!!command)
    return parsed.data
  } catch (error) {
    if (error instanceof InventoryApiError) throw error
    return invalid(!!command)
  }
}
const root = '/api/v1/inventory'
const idPath = (id: string) => encodeURIComponent(uuid.parse(id))
export const inventoryApi = {
  async region(context: BrowserContext, signal?: AbortSignal) {
    const value = await request('/api/v1/settings/branch-region', region, signal); branch(context, value.branchId); return value
  },
  async locations(context: BrowserContext, signal?: AbortSignal) {
    const values = await request(`${root}/locations`, z.array(location).max(100), signal)
    values.forEach(value => branch(context, value.branchId))
    if (new Set(values.map(value => value.id.toLowerCase())).size !== values.length) invalid(false)
    return values
  },
  async policy(context: BrowserContext, signal?: AbortSignal) {
    const value = await request(`${root}/opening-policy`, policy, signal); branch(context, value.branchId); return value
  },
  async source(context: BrowserContext, id: string, signal?: AbortSignal) {
    const value = await request(`${root}/openings/${idPath(id)}`, detail, signal); branch(context, value.source.branchId)
    if (!same(value.source.id, id)) invalid(false)
    return value
  },
  async balance(_context: BrowserContext, locationId: string, variantId: string, signal?: AbortSignal) {
    const value = await request(`${root}/balances/${idPath(locationId)}/${idPath(variantId)}`, balance, signal)
    if (!same(value.locationId, locationId) || !same(value.variantId, variantId)) invalid(false)
    return value
  },
  async valuation(context: BrowserContext, variantId: string, signal?: AbortSignal) {
    const value = await request(`${root}/valuation/${idPath(variantId)}`, valuation, signal); branch(context, value.branchId)
    if (!same(value.variantId, variantId)) invalid(false)
    return value
  },
  async movement(_context: BrowserContext, id: string, signal?: AbortSignal) {
    const value = await request(`${root}/movements/${idPath(id)}`, movement, signal)
    if (!same(value.id, id)) invalid(false)
    return value
  },
  async execute(context: BrowserContext, intent: InventoryIntent, key: string): Promise<InventoryReceipt> {
    if (!context.activeBranchId) throw new InventoryApiError('ACTIVE_BRANCH_REQUIRED', false)
    const command = { context, body: intent.body, key }
    switch (intent.operation) {
      case 'region': {
        const value = await request('/api/v1/settings/branch-region', region, undefined, command); branch(context, value.branchId, true)
        return { operation: intent.operation, id: value.id, status: 'CONFIGURED', version: value.version }
      }
      case 'location': {
        const value = await request(`${root}/locations`, location, undefined, command); branch(context, value.branchId, true)
        return { operation: intent.operation, id: value.id, status: 'CREATED', version: value.version }
      }
      case 'policy': {
        const value = await request(`${root}/opening-policy`, policy, undefined, command); branch(context, value.branchId, true)
        return { operation: intent.operation, id: value.id, status: 'CONFIGURED', version: 0 }
      }
      case 'propose': {
        const value = await request(`${root}/openings`, mutation('AWAITING_APPROVAL', 0), undefined, command)
        return { ...value, operation: intent.operation }
      }
      case 'approve': {
        if (!intent.sourceId || intent.version !== 0) throw new InventoryApiError('INVALID_INVENTORY_COMMAND', false)
        const value = await request(`${root}/openings/${idPath(intent.sourceId)}/approve`, mutation('APPROVED_PENDING_POSTING', 1),
          undefined, { ...command, version: intent.version })
        if (!same(value.id, intent.sourceId)) invalid(true)
        return { ...value, operation: intent.operation }
      }
      case 'post': {
        if (!intent.sourceId || intent.version !== 1) throw new InventoryApiError('INVALID_INVENTORY_COMMAND', false)
        const value = await request(`${root}/openings/${idPath(intent.sourceId)}/post`, posted, undefined, { ...command, version: intent.version })
        if (!same(value.sourceId, intent.sourceId)) invalid(true)
        return { operation: intent.operation, id: value.sourceId, status: value.status, version: value.version,
          movementId: value.movementId, costEventId: value.costEventId }
      }
    }
  },
}
