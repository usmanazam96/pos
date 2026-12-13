import { z } from 'zod'
import { BrowserContext } from './browserSession'

const uuid = z.uuid()
const instant = z.iso.datetime({ offset: true })
const revisionSchema = z.object({
  id: uuid,
  revision: z.number().int().nonnegative().refine(Number.isSafeInteger),
  name: z.string(),
  type: z.enum(['PERCENTAGE', 'FIXED_PER_UNIT']),
  value: z.string(),
  priority: z.number().int(),
  stackingGroup: z.string().nullable(),
  minimumQuantity: z.string(),
  includedVariantIds: z.array(uuid),
  excludedVariantIds: z.array(uuid),
  enabled: z.boolean(),
  createdAt: instant,
})
const mutationSchema = z.object({ id: uuid, version: z.number().int().nonnegative(), status: z.string() })
const priceCaptureSchema = z.object({
  lineId: uuid,
  priceId: uuid,
  priceVersion: z.number().int().nonnegative(),
  unitPrice: z.string(),
  taxInclusive: z.boolean(),
  priceValidUntil: instant.nullable(),
  mappingId: uuid,
  mappingVersion: z.number().int().nonnegative(),
})
const lineAllocationSchema = z.object({
  lineId: uuid,
  variantId: uuid,
  quantity: z.string(),
  unitPrice: z.string(),
  grossAmount: z.string(),
  ruleDiscounts: z.record(uuid, z.string()),
  discountAmount: z.string(),
  discountedSubtotal: z.string(),
})
const savedEvaluationSchema = z.object({
  id: uuid,
  sourceType: z.literal('RETAIL_SIMULATION'),
  sourceId: uuid,
  sourceVersion: z.number().int().nonnegative(),
  basis: z.literal('RETAIL_SIMULATION'),
  branchId: uuid,
  businessTime: instant,
  createdAt: instant,
  expiresAt: instant,
  digest: z.string().regex(/^[a-f0-9]{64}$/),
  ruleRevisionIds: z.array(z.object({ id: uuid, revision: z.number().int().nonnegative() })),
  prices: z.array(priceCaptureSchema).max(100),
  evaluation: z.object({
    businessTime: instant,
    lines: z.array(lineAllocationSchema).max(100),
    subtotal: z.string(),
    discountTotal: z.string(),
    discountedSubtotal: z.string(),
  }),
  authority: z.string(),
}).refine(value => new Set(value.evaluation.lines.map(line => line.lineId)).size === value.evaluation.lines.length
  && new Set(value.prices.map(price => price.lineId)).size === value.prices.length)
const priceScheduleSchema = z.object({
  id: uuid,
  variantId: uuid,
  unitId: uuid,
  branchId: uuid.nullable(),
  version: z.number().int().nonnegative(),
  unitPrice: z.string(),
  taxInclusive: z.boolean(),
  validFrom: instant,
  validUntil: instant.nullable(),
  createdAt: instant,
})

export type RuleInput = {
  name: string
  type: 'PERCENTAGE' | 'FIXED_PER_UNIT'
  value: string
  priority: number
  stackingGroup: string | null
  minimumQuantity: string
  includedVariantIds: string[]
  excludedVariantIds: string[]
  enabled: boolean
}
export type RuleRevision = z.infer<typeof revisionSchema>
export type SavedEvaluation = z.infer<typeof savedEvaluationSchema>
export type PriceSchedule = z.infer<typeof priceScheduleSchema>
export type PriceScheduleInput = {
  variantId: string
  unitId: string
  branchId: string | null
  unitPrice: string
  taxInclusive: boolean
  validFrom: string
  validUntil: string | null
}

export class PricingApiError extends Error {
  constructor(readonly code: string, readonly retryable: boolean) {
    super(code)
  }
}

async function read<T>(path: string, schema: z.ZodType<T>, signal?: AbortSignal): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, { credentials: 'same-origin', cache: 'no-store', headers: { Accept: 'application/json' }, signal })
  } catch {
    throw new PricingApiError('PRICING_NETWORK_ERROR', true)
  }
  return parseResponse(response, schema)
}

async function command<T>(context: BrowserContext, path: string, method: 'POST' | 'PUT', body: unknown,
  key: string, schema: z.ZodType<T>, etag?: string): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, {
      method,
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
        'X-CSRF-Token': context.csrfToken,
        'Idempotency-Key': key,
        ...(etag ? { 'If-Match': etag } : {}),
      },
      body: JSON.stringify(body),
    })
  } catch {
    throw new PricingApiError('PRICING_NETWORK_ERROR', true)
  }
  return parseResponse(response, schema)
}

async function parseResponse<T>(response: Response, schema: z.ZodType<T>): Promise<T> {
  if (!response.ok) {
    let code = 'PRICING_REQUEST_FAILED'
    try {
      const payload = await response.json() as { code?: unknown }
      if (typeof payload.code === 'string') code = payload.code
    } catch { /* use the sanitized fallback */ }
    throw new PricingApiError(code, response.status === 429 || response.status >= 500)
  }
  try {
    const value: unknown = await response.json()
    const parsed = schema.safeParse(value)
    if (!parsed.success) throw new PricingApiError('INVALID_PRICING_RESPONSE', true)
    return parsed.data
  } catch (error) {
    if (error instanceof PricingApiError) throw error
    throw new PricingApiError('INVALID_PRICING_RESPONSE', true)
  }
}

export const pricingApi = {
  rules(signal?: AbortSignal) {
    return read('/api/v1/pricing/rules', z.array(revisionSchema).max(501), signal).then(items => {
      if (new Set(items.map(item => item.id.toLowerCase())).size !== items.length) throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      return items
    })
  },
  createRule(context: BrowserContext, input: RuleInput, key: string) {
    return command(context, '/api/v1/pricing/rules', 'POST', input, key, mutationSchema)
  },
  reviseRule(context: BrowserContext, id: string, input: RuleInput, revision: number, key: string) {
    return command(context, `/api/v1/pricing/rules/${encodeURIComponent(id)}`, 'PUT', input, key,
      mutationSchema, `"${revision}"`)
  },
  history(id: string, signal?: AbortSignal) {
    const schema = z.array(revisionSchema.extend({ includedVariantIds: z.array(uuid).max(500), excludedVariantIds: z.array(uuid).max(500) })).max(501)
    return read(`/api/v1/pricing/rules/${encodeURIComponent(id)}/history`, schema, signal).then(items => {
      if (items.some(item => item.id.toLowerCase() !== id.toLowerCase()) || new Set(items.map(item => item.revision)).size !== items.length) {
        throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      }
      return items
    })
  },
  schedules(variantId: string, signal?: AbortSignal) {
    return read(`/api/v1/catalog/price-schedules?variantId=${encodeURIComponent(variantId)}`,
      z.array(priceScheduleSchema).max(201), signal).then(items => {
      if (items.some(item => item.variantId.toLowerCase() !== variantId.toLowerCase())) throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      return items
    })
  },
  schedule(id: string, signal?: AbortSignal) {
    const schema = priceScheduleSchema.extend({
      version: z.number().int().nonnegative().refine(Number.isSafeInteger),
      unitPrice: z.string().regex(/^[0-9]+(\.[0-9]+)?$/),
    })
    return read(`/api/v1/catalog/price-schedules/${encodeURIComponent(id)}`, schema, signal).then(value => {
      if (value.id.toLowerCase() !== id.toLowerCase()) throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      return value
    })
  },
  createSchedule(context: BrowserContext, input: PriceScheduleInput, key: string) {
    return command(context, '/api/v1/catalog/price-schedules', 'POST', input, key, mutationSchema)
  },
  evaluate(context: BrowserContext, input: {
    sourceType: 'RETAIL_SIMULATION'
    sourceId: string
    sourceVersion: number
    basis: 'RETAIL_SIMULATION'
    businessTime: string
    lines: { lineId: string; variantId: string; unitId: string; quantity: string }[]
  }, key: string) {
    return command(context, '/api/v1/pricing/evaluations', 'POST', input, key, savedEvaluationSchema)
  },
  evaluation(id: string, signal?: AbortSignal) {
    return read(`/api/v1/pricing/evaluations/${encodeURIComponent(id)}`, savedEvaluationSchema, signal).then(value => {
      if (value.id.toLowerCase() !== id.toLowerCase()) throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      return value
    })
  },
}
