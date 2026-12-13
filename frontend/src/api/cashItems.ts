import { z } from 'zod'
import { BrowserContext } from './browserSession'
import { catalogApi } from './catalog'
import { CashApiError, decimal } from './cash'

const id = z.uuid()
const version = z.number().int().nonnegative().refine(Number.isSafeInteger)
const instant = z.iso.datetime({ offset: true })
export const identityInput = z.union([
  z.object({ sku: z.string().trim().min(1).max(64) }).strict(),
  z.object({ rawValue: z.string().regex(/^[0-9]{12,13}$/), symbology: z.enum(['EAN_13', 'UPC_A']) }).strict(),
])
const resolutionSchema = z.object({ productId: id, variantId: id, unitId: id, baseFactor: decimal,
  identifierKind: z.enum(['SKU', 'BARCODE']), canonicalIdentity: z.string(), periodId: id.nullable(),
  productVersion: version, variantVersion: version, asOf: instant, validUntil: instant, scope: z.literal('CATALOG_IDENTITY_ONLY') }).strict()
export type CashItem = z.infer<typeof resolutionSchema> & { sku: string; baseUnitId: string }
const stock = z.object({ poolId: id, locationId: id, variantId: id, baseUnitId: id, poolVersion: version,
  balanceVersion: version, physicalOnHand: decimal, movementCount: version, movementQuantity: decimal }).strict()
const availabilitySchema = z.object({ branchId: id, locationId: id, variantId: id, baseUnitId: id,
  physicalOnHand: decimal.nullable(), eligibleOnHand: decimal.nullable(), activeCommitments: decimal,
  availableToSell: decimal.nullable(), confirmedIncoming: decimal.nullable(), unreservedDemand: decimal.nullable(),
  projectedAvailable: decimal.nullable(), status: z.enum(['AVAILABLE', 'OUT', 'UNKNOWN', 'BLOCKED']), reasonCodes: z.array(z.string()),
  asOf: instant, validUntil: instant.nullable(), source: stock.nullable(), eligibilityReviewId: id.nullable(), eligibilityVersion: version.nullable(),
  taxDecisionId: id.nullable(), complianceDecisionId: id.nullable(), completeness: z.enum(['CURRENT_ON_HAND_COMPLETE', 'INCOMPLETE']),
  scope: z.literal('REVIEWED_RECEIPT_REMAINDER_NO_RESERVATION_WRITES') }).strict()
async function read<T>(path: string, schema: z.ZodType<T>, signal?: AbortSignal, command?: { context: BrowserContext; body: unknown }): Promise<T> {
  const response = await fetch(path, { method: command ? 'POST' : 'GET', credentials: 'same-origin', cache: 'no-store', signal,
    headers: { Accept: 'application/json', ...(command ? { 'Content-Type': 'application/json', 'X-CSRF-Token': command.context.csrfToken } : {}) },
    ...(command ? { body: JSON.stringify(command.body) } : {}) })
  if (!response.ok) {
    let code = 'CASH_ITEM_READ_FAILED'
    try { const value = await response.json() as { code?: unknown }; if (typeof value.code === 'string' && /^[A-Z0-9_]{1,100}$/.test(value.code)) code = value.code } catch { /* Display only stable codes. */ }
    throw new CashApiError(code, false, response.status)
  }
  const parsed = schema.safeParse(await response.json() as unknown)
  if (!parsed.success) throw new CashApiError('INVALID_CASH_ITEM_RESPONSE')
  return parsed.data
}
export const cashItemsApi = {
  async resolve(context: BrowserContext, input: z.infer<typeof identityInput>, signal?: AbortSignal): Promise<CashItem> {
    const body = identityInput.parse(input)
    const value = await read('/api/v1/catalog/identifiers/resolve', resolutionSchema, signal, { context, body })
    if (value.identifierKind !== ('sku' in body ? 'SKU' : 'BARCODE') || (value.identifierKind === 'SKU') !== (value.periodId === null)) throw new CashApiError('INVALID_CASH_ITEM_RESPONSE')
    const { data: variant } = await catalogApi.getVariant(value.variantId, context, signal)
    if (variant.id !== value.variantId || variant.productId !== value.productId || variant.version !== value.variantVersion) throw new CashApiError('CASH_ITEM_CHANGED_RESOLVE_AGAIN')
    // Factor one alone is insufficient: an alternate unit can also have factor one.
    if (value.unitId !== variant.baseUnitId || !/^1(?:\.0+)?$/.test(value.baseFactor)) throw new CashApiError('CASH_ALTERNATE_UNIT_UNSUPPORTED')
    if (Date.parse(value.validUntil) <= Date.now()) throw new CashApiError('CASH_ITEM_EXPIRED_RESOLVE_AGAIN')
    return { ...value, sku: variant.sku, baseUnitId: variant.baseUnitId }
  },
  async availability(context: BrowserContext, location: string, variant: string, signal?: AbortSignal) {
    const value = await read(`/api/v1/inventory/availability/${id.parse(location)}/${id.parse(variant)}`, availabilitySchema, signal)
    if (value.branchId !== context.activeBranchId || value.locationId !== location || value.variantId !== variant) throw new CashApiError('INVALID_CASH_ITEM_SCOPE')
    return value
  },
}
