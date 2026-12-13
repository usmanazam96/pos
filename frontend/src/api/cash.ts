import { z } from 'zod'
import { BrowserContext } from './browserSession'

const id = z.uuid()
const revision = z.number().int().nonnegative().refine(Number.isSafeInteger)
export const decimal = z.string().regex(/^(?:0|[1-9][0-9]*)(?:\.[0-9]+)?$/)
const instant = z.iso.datetime({ offset: true })
const digest = z.string().regex(/^[a-f0-9]{64}$/)
export const registerSchema = z.object({ id, branchId: id, code: z.string(), name: z.string(), reason: z.string(), createdBy: id, createdAt: instant, version: z.literal(0) }).strict()
export const sessionSchema = z.object({ id, branchId: id, registerId: id, ownerId: id, openingFloat: decimal, contextId: id, contextVersion: revision, currencyCode: z.literal('PKR'), currencyScale: z.literal(2), timezone: z.string(), businessDate: z.iso.date(), openedAt: instant, reason: z.string(), status: z.enum(['OPEN', 'STOPPED']), version: revision }).strict()
const catalog = z.object({ productId: id, variantId: id, baseUnitId: id, productVersion: revision, configurationDigest: digest, taxDecisionId: id, complianceDecisionId: id, validUntil: instant, priceId: id, priceVersion: revision, unitPrice: decimal, taxInclusive: z.boolean() }).strict()
const tax = z.object({ assignmentId: id, assignmentVersion: revision, policyId: id, policyVersion: revision, mode: z.enum(['DISABLED', 'CONFIGURED']), basis: z.enum(['INCLUSIVE', 'EXCLUSIVE']), rounding: z.enum(['HALF_UP', 'HALF_EVEN', 'DOWN']), roundedLineAmount: decimal, net: decimal, tax: decimal, gross: decimal, ratePercent: decimal, validUntil: instant }).strict()
const stock = z.object({ poolId: id, poolVersion: revision, balanceVersion: revision, eligibilityReviewId: id, eligibilityVersion: revision, eligibleOnHand: decimal, baseQuantity: decimal, allocations: z.array(z.object({ movementId: id, availableBefore: decimal, baseQuantity: decimal }).strict()), validUntil: instant }).strict()
export const preparationSchema = z.object({ id, branchId: id, ownerId: id, facts: z.object({ sessionId: id, sessionVersion: revision, contextId: id, contextVersion: revision, locationId: id, variantId: id, baseQuantity: decimal, receivedCash: decimal, catalog, tax, stock, exactExtendedAmount: decimal, change: decimal }).strict(), digest, createdAt: instant, expiresAt: instant, reason: z.string(), version: z.literal(0), scope: z.literal('CASH_SALE_PREPARATION_ONLY') }).strict()
const labels = z.object({ productSku: z.string(), variantSku: z.string(), productName: z.string(), unitCode: z.string(), unitName: z.string() }).strict()
const issuer = z.object({ businessName: z.string(), branchName: z.string(), registerCode: z.string(), registerName: z.string() }).strict()
export const receiptSchema = z.object({ receipt: z.object({ invoiceId: id, number: z.string(), branchId: id, registerId: id, operatorId: id, postedAt: instant, businessDate: z.iso.date(), timezone: z.string(), currencyCode: z.literal('PKR'), issuer, item: labels, variantId: id, baseUnitId: id, quantity: decimal, unitPrice: decimal, net: decimal, tax: decimal, gross: decimal, receivedCash: decimal, change: decimal, ratePercent: decimal, taxBasis: z.enum(['INCLUSIVE', 'EXCLUSIVE']), taxMode: z.enum(['DISABLED', 'CONFIGURED']), policyId: id, policyVersion: revision, rounding: z.enum(['HALF_UP', 'HALF_EVEN', 'DOWN']), scope: z.literal('POSTED_CASH_SALE_RECEIPT') }).strict(), digest }).strict()
export type CashSession = z.infer<typeof sessionSchema>
export type Preparation = z.infer<typeof preparationSchema>
export type CashReceipt = z.infer<typeof receiptSchema>
export const intentSchema = z.discriminatedUnion('operation', [
  z.object({ operation: z.literal('open'), source: id, body: z.object({ openingFloat: decimal, reason: z.string().trim().min(1).max(500) }).strict() }).strict(),
  z.object({ operation: z.literal('prepare'), source: id, body: z.object({ locationId: id, variantId: id, baseQuantity: decimal.refine(v => /[1-9]/.test(v)), receivedCash: decimal, reason: z.string().trim().min(1).max(500) }).strict() }).strict(),
  z.object({ operation: z.literal('post'), source: id, body: z.object({ preparationDigest: digest, reason: z.string().trim().min(1).max(500) }).strict() }).strict(),
])
export type CashIntent = z.infer<typeof intentSchema>
export const resultSchema = z.object({ id, version: z.literal(0), status: z.enum(['OPEN', 'PREPARED', 'POSTED']) }).strict()
export type CashResult = z.infer<typeof resultSchema>
export class CashApiError extends Error {
  constructor(public readonly code: string, public readonly uncertain = false, public readonly status?: number) { super(code) }
}
const root = '/api/v1/pos'
async function request<T>(path: string, schema: z.ZodType<T>, command?: { context: BrowserContext; intent: CashIntent; key: string }): Promise<T> {
  let response: Response
  try {
    response = await fetch(root + path, { method: command ? 'POST' : 'GET', credentials: 'same-origin', cache: 'no-store',
      headers: { Accept: 'application/json', ...(command ? { 'Content-Type': 'application/json', 'X-CSRF-Token': command.context.csrfToken, 'Idempotency-Key': command.key, 'If-Match': '\"0\"' } : {}) },
      ...(command ? { body: JSON.stringify(command.intent.body) } : {}) })
  } catch { throw new CashApiError('CASH_NETWORK_ERROR', !!command) }
  if (!response.ok) {
    let code = 'CASH_REQUEST_FAILED'
    try { const body = await response.json() as { code?: unknown }; if (typeof body.code === 'string' && /^[A-Z0-9_]{1,100}$/.test(body.code)) code = body.code } catch { /* No untrusted messages. */ }
    throw new CashApiError(code, !!command && (response.status >= 500 || response.status === 429 || response.status === 408), response.status)
  }
  try { return schema.parse(await response.json() as unknown) }
  catch { throw new CashApiError('INVALID_CASH_RESPONSE', !!command) }
}
function scoped<T extends { branchId: string }>(context: BrowserContext, value: T): T {
  if (value.branchId !== context.activeBranchId) throw new CashApiError('INVALID_CASH_SCOPE')
  return value
}
const pathId = (value: string) => encodeURIComponent(id.parse(value))
export const cashApi = {
  async registers(context: BrowserContext) { return (await request('/cash-registers', z.array(registerSchema).max(100))).map(v => scoped(context, v)) },
  async current(context: BrowserContext, register: string) { const value = scoped(context, await request(`/cash-registers/${pathId(register)}/session`, sessionSchema)); if (value.registerId !== register) throw new CashApiError('INVALID_CASH_SOURCE'); return value },
  async session(context: BrowserContext, source: string) { const value = scoped(context, await request(`/cash-sessions/${pathId(source)}`, sessionSchema)); if (value.id !== source) throw new CashApiError('INVALID_CASH_SOURCE'); return value },
  async preparation(context: BrowserContext, source: string) { const value = scoped(context, await request(`/cash-preparations/${pathId(source)}`, preparationSchema)); if (value.id !== source || value.ownerId !== context.userId) throw new CashApiError('INVALID_CASH_SOURCE'); return value },
  async receipt(context: BrowserContext, source: string) { const value = await request(`/cash-invoices/${pathId(source)}/receipt`, receiptSchema); scoped(context, value.receipt); if (value.receipt.invoiceId !== source) throw new CashApiError('INVALID_CASH_SOURCE'); return value },
  async execute(context: BrowserContext, raw: CashIntent, key: string): Promise<CashResult> {
    const intent = intentSchema.parse(raw); id.parse(key)
    const path = intent.operation === 'open' ? `/cash-registers/${pathId(intent.source)}/sessions` : intent.operation === 'prepare' ? `/cash-sessions/${pathId(intent.source)}/preparations` : `/cash-preparations/${pathId(intent.source)}/post`
    if (intent.operation === 'post') {
      const value = await request(path, z.object({ invoiceId: id, version: z.literal(0), status: z.literal('POSTED') }).strict(), { context, intent, key })
      return { id: value.invoiceId, version: value.version, status: value.status }
    }
    return request(path, z.object({ id, version: z.literal(0), status: z.literal(intent.operation === 'open' ? 'OPEN' : 'PREPARED') }).strict(), { context, intent, key })
  },
}
