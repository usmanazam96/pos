import { z } from 'zod'
import { BrowserContext } from './browserSession'

const uuidSchema = z.uuid()
const versionSchema = z.number().int().nonnegative().refine(Number.isSafeInteger)
const draftBarcodeSchema = z.object({ id: uuidSchema, variantId: uuidSchema, unitId: uuidSchema,
  symbology: z.enum(['EAN_13', 'UPC_A']), rawValue: z.string().regex(/^[0-9]{12,13}$/),
  canonicalGtin14: z.string().regex(/^[0-9]{14}$/),
  baseFactor: z.string().regex(/^[0-9]+(\.[0-9]+)?$/), status: z.enum(['DRAFT', 'ACTIVE', 'INACTIVE', 'RETIRED']) })
const masterSchema = z.object({
  id: uuidSchema,
  kind: z.enum(['MANUFACTURER', 'BRAND', 'CATEGORY', 'UNIT']),
  code: z.string().nullable(),
  names: z.record(z.string(), z.string()),
  active: z.boolean(),
  version: versionSchema,
  parentId: uuidSchema.nullable(),
  pathIds: z.array(uuidSchema),
  manufacturerId: uuidSchema.nullable(),
  dimension: z.enum(['COUNT', 'MASS', 'VOLUME', 'LENGTH']).nullable(),
  precision: z.number().int().nullable(),
  fractionalAllowed: z.boolean().nullable(),
})
const variantSchema = z.object({
  id: uuidSchema,
  productId: uuidSchema,
  sku: z.string(),
  attributes: z.record(z.string(), z.string()),
  baseUnitId: uuidSchema,
  status: z.string(),
  version: versionSchema,
})
const productSchema = z.object({
  id: uuidSchema,
  sku: z.string(),
  names: z.record(z.string(), z.string()),
  description: z.string(),
  categoryId: uuidSchema,
  manufacturerId: uuidSchema.nullable(),
  brandId: uuidSchema.nullable(),
  status: z.string(),
  type: z.enum(['STOCKED_GOOD', 'NON_STOCK_SERVICE']),
  version: versionSchema,
  inventoryPolicy: z.record(z.string(), z.boolean()),
  variants: z.array(variantSchema),
})
const productDiscoveryNamesSchema = z.object({
  en: z.string().min(1).max(200).optional(),
  ur: z.string().min(1).max(200).optional(),
}).strict().refine(names => Object.values(names).some(name => name !== undefined && name.trim().length > 0))
const productDiscoveryVariantSchema = variantSchema.extend({
  sku: z.string().min(1).max(64),
  attributes: z.record(z.string(), z.string().min(1).max(100)).refine(attributes => {
    const allowed = new Set(['size', 'color', 'material', 'model', 'capacity'])
    const keys = Object.keys(attributes)
    return keys.length <= 5 && keys.every(key => allowed.has(key))
  }),
  status: z.literal('DRAFT'),
}).strict()
const productDiscoveryItemSchema = z.object({
  id: uuidSchema,
  sku: z.string().min(1).max(64),
  names: productDiscoveryNamesSchema,
  status: z.literal('DRAFT'),
  type: z.enum(['STOCKED_GOOD', 'NON_STOCK_SERVICE']),
  categoryId: uuidSchema,
  manufacturerId: uuidSchema.nullable(),
  brandId: uuidSchema.nullable(),
  variants: z.array(productDiscoveryVariantSchema).max(1),
  matchType: z.enum([
    'EXACT_PRODUCT_SKU', 'EXACT_VARIANT_SKU', 'EXACT_NAME', 'EXACT_ALIAS', 'ALIAS_PREFIX', 'EXACT_PART_NUMBER', 'PART_NUMBER_PREFIX', 'NAME_PREFIX', 'NAME_SUBSTRING', 'NAME_FUZZY', 'BROWSE',
  ]),
}).strict().refine(item => item.variants.length === 0 || item.variants[0].productId === item.id)
  .refine(item => !['EXACT_PART_NUMBER', 'PART_NUMBER_PREFIX'].includes(item.matchType) || item.variants.length === 1)
const pageSchema = <T extends z.ZodType>(item: T) => z.object({
  items: z.array(item),
  nextCursor: z.string().nullable(),
  asOf: z.iso.datetime({ offset: true }),
  completeness: z.literal('COMPLETE'),
})
const productDiscoveryPageSchema = z.object({
  items: z.array(productDiscoveryItemSchema).max(100),
  nextCursor: z.string().max(4096).nullable(),
  asOf: z.iso.datetime({ offset: true }),
  completeness: z.literal('COMPLETE'),
}).strict().refine(page => {
    const identities = page.items.map(item => item.variants[0]?.id ?? item.id)
    return new Set(identities).size === identities.length
  })
const mutationSchema = z.object({ id: uuidSchema, version: versionSchema, status: z.string() })
const variantUnitsSchema = z.object({
  variantId: uuidSchema,
  productId: uuidSchema,
  version: versionSchema,
  items: z.array(z.object({
    id: uuidSchema,
    variantId: uuidSchema,
    unitId: uuidSchema,
    baseFactor: z.string(),
    saleAllowed: z.boolean(),
    purchaseAllowed: z.boolean(),
    wholePackOnly: z.boolean(),
    historicalUsed: z.boolean(),
    version: versionSchema,
  })),
})
const trackingSchema = z.object({
  variantId: uuidSchema,
  productId: uuidSchema,
  version: versionSchema,
  policy: z.object({
    id: uuidSchema,
    variantId: uuidSchema,
    baseKind: z.enum(['PIECE', 'MASS', 'VOLUME', 'LENGTH', 'PACK']),
    trackingMode: z.enum(['NONE', 'LOT', 'SERIAL', 'LOT_AND_SERIAL']),
    expiryRequired: z.boolean(),
    shelfLifeDays: z.number().int().nullable(),
    minimumRemainingDays: z.number().int(),
    nearExpiryDays: z.number().int(),
    variableWeight: z.boolean(),
    historicalUsed: z.boolean(),
    version: versionSchema,
  }).nullable(),
})
const conversionSchema = z.object({
  variantId: uuidSchema,
  productId: uuidSchema,
  version: versionSchema,
  mappingId: uuidSchema,
  mappingVersion: versionSchema,
  unitId: uuidSchema,
  baseUnitId: uuidSchema,
  quantity: z.string(),
  baseFactor: z.string(),
  baseQuantity: z.string(),
})
const historyPageSchema = pageSchema(z.object({
  id: uuidSchema,
  at: z.iso.datetime({ offset: true }),
  actorRef: z.object({ sourceType: z.string(), sourceId: uuidSchema, readable: z.boolean() }),
  action: z.string(),
  safeReason: z.string().nullable(),
  fromVersion: versionSchema.nullable(),
  toVersion: versionSchema,
  changes: z.array(z.object({ field: z.string(), before: z.unknown(), after: z.unknown() })),
}))

export type MasterKind = 'manufacturers' | 'brands' | 'categories' | 'units'
export type Master = z.infer<typeof masterSchema>
export type MasterHistoryPage = z.infer<typeof historyPageSchema>
export type CatalogHistoryEntry = MasterHistoryPage['items'][number]
export type Product = z.infer<typeof productSchema>
export type ProductDiscoveryItem = z.infer<typeof productDiscoveryItemSchema>
export type ProductDiscoveryPage = z.infer<typeof productDiscoveryPageSchema>
export type ProductDiscoveryOptions = {
  q?: string
  context?: 'CATALOG'
  status?: 'DRAFT'
  categoryId?: string
  manufacturerId?: string
  brandId?: string
  limit?: number
  cursor?: string
}
export type Variant = z.infer<typeof variantSchema>
export type CatalogPage<T> = { items: T[]; nextCursor: string | null; asOf: string; completeness: 'COMPLETE' }
export type CatalogMutation = z.infer<typeof mutationSchema>
export type VariantUnits = z.infer<typeof variantUnitsSchema>
export type VariantTracking = z.infer<typeof trackingSchema>
export type ConversionPreview = z.infer<typeof conversionSchema>
export type ProductInput = {
  sku: string
  names: Record<string, string>
  description: string
  categoryId: string
  manufacturerId: string | null
  brandId: string | null
  type: 'STOCKED_GOOD' | 'NON_STOCK_SERVICE'
}
export type VariantInput = { sku: string; attributes: Record<string, string>; baseUnitId: string }
export type VariantUnitInput = {
  baseFactor: string
  saleAllowed: boolean
  purchaseAllowed: boolean
  wholePackOnly: boolean
  reason: string
}
export type VariantTrackingInput = {
  baseKind: 'PIECE' | 'MASS' | 'VOLUME' | 'LENGTH' | 'PACK'
  trackingMode: 'NONE' | 'LOT' | 'SERIAL' | 'LOT_AND_SERIAL'
  expiryRequired: boolean
  shelfLifeDays: number | null
  minimumRemainingDays: number
  nearExpiryDays: number
  variableWeight: boolean
  reason: string
}
export type CategoryReplacement = { name: string; parentId: string | null; reason: string }
export type Command = {
  method: 'POST' | 'PATCH' | 'PUT'
  path: string
  body: unknown
  idempotencyKey: string
  ifMatch?: string
}

export class CatalogApiError extends Error {
  constructor(public readonly status: number, public readonly code: string, public readonly retryable = false,
    public readonly retryAfterSeconds: number | null = null) {
    super(code)
    this.name = 'CatalogApiError'
  }

  get outcomeUnknown() {
    return this.retryable || this.status === 0 || this.status >= 500
  }
}

export function createIdempotencyKey() {
  return crypto.randomUUID()
}

export function createCatalogCommand(
  method: Command['method'], path: string, body: unknown, ifMatch?: string,
): Command {
  return { method, path, body: structuredClone(body), idempotencyKey: createIdempotencyKey(), ifMatch }
}

function parse<T>(schema: z.ZodType<T>, value: unknown): T {
  const result = schema.safeParse(value)
  if (!result.success) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
  return result.data
}

async function request<T>(
  path: string,
  schema: z.ZodType<T>,
  context: BrowserContext,
  options: { signal?: AbortSignal; command?: Command; params?: URLSearchParams; previewBody?: unknown } = {},
): Promise<{ data: T; etag: string | null }> {
  const url = new URL(`/api/v1/catalog${path}`, window.location.origin)
  options.params?.forEach((value, key) => url.searchParams.append(key, value))
  const headers = new Headers({ Accept: 'application/json' })
  const command = options.command
  const hasBody = command != null || options.previewBody !== undefined
  if (hasBody) {
    headers.set('Content-Type', 'application/json')
    headers.set('X-CSRF-Token', context.csrfToken)
  }
  if (command) {
    headers.set('Idempotency-Key', command.idempotencyKey)
    if (command.ifMatch) headers.set('If-Match', command.ifMatch)
  }
  let response: Response
  try {
    response = await fetch(url, {
      method: command?.method ?? (hasBody ? 'POST' : 'GET'),
      credentials: 'same-origin',
      cache: 'no-store',
      headers,
      signal: options.signal,
      ...(hasBody ? { body: JSON.stringify(command ? command.body : options.previewBody) } : {}),
    })
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error
    throw new CatalogApiError(0, 'CATALOG_NETWORK_ERROR', true)
  }
  if (!response.ok) {
    let problem: { code?: unknown; retryable?: unknown } = {}
    try { problem = await response.json() as typeof problem } catch { /* Keep the status-based safe error. */ }
    throw new CatalogApiError(response.status,
      typeof problem.code === 'string' ? problem.code : 'CATALOG_REQUEST_FAILED', problem.retryable === true,
      retryAfter(response))
  }
  let body: unknown
  try { body = await response.json() } catch { throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE') }
  return { data: parse(schema, body), etag: response.headers.get('ETag') }
}

function pageParams(options: { q?: string; active?: boolean; parentId?: string; limit?: number; cursor?: string }) {
  const params = new URLSearchParams()
  if (options.q) params.set('q', options.q)
  if (options.active !== undefined) params.set('active', String(options.active))
  if (options.parentId) params.set('parentId', options.parentId)
  if (options.limit !== undefined) params.set('limit', String(options.limit))
  if (options.cursor) params.set('cursor', options.cursor)
  return params
}

function discoveryParams(options: ProductDiscoveryOptions) {
  const params = new URLSearchParams()
  if (options.q !== undefined) params.set('q', options.q)
  if (options.context !== undefined) params.set('context', options.context)
  if (options.status !== undefined) params.set('status', options.status)
  if (options.categoryId !== undefined) params.set('categoryId', options.categoryId)
  if (options.manufacturerId !== undefined) params.set('manufacturerId', options.manufacturerId)
  if (options.brandId !== undefined) params.set('brandId', options.brandId)
  if (options.limit !== undefined) params.set('limit', String(options.limit))
  if (options.cursor !== undefined) params.set('cursor', options.cursor)
  return params
}

function retryAfter(response: Response) {
  if (response.status !== 429) return null
  const header = response.headers.get('Retry-After')
  if (!header || !/^\d+$/.test(header)) return null
  const seconds = Number(header)
  return Number.isSafeInteger(seconds) && seconds > 0 ? seconds : null
}

function requireEtag(etag: string | null) {
  if (!etag || !/^"\d+"$/.test(etag)) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
  return etag
}

export const catalogApi = {
  productSearchAliases(productId: string, context: BrowserContext, signal?: AbortSignal) {
    const schema = z.object({ productId: uuidSchema, version: versionSchema,
      items: z.array(z.object({ locale: z.enum(['en', 'ur', 'ur-Latn']), text: z.string().min(1).max(200) })).max(20) })
    return request(`/products/${encodeURIComponent(productId)}/search-aliases`, schema, context, { signal }).then(result => {
      if (result.data.productId !== productId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return { data: result.data, etag: requireEtag(result.etag) }
    })
  },
  setProductSearchAliasesCommand(productId: string, input: { items: { locale: 'en' | 'ur' | 'ur-Latn'; text: string }[]; reason: string }, etag: string) {
    return createCatalogCommand('PUT', `/products/${encodeURIComponent(productId)}/search-aliases`, input, etag)
  },
  setMasterStatusCommand(kind: MasterKind, id: string, input: { active: boolean; reason: string }, etag: string) {
    return createCatalogCommand('PATCH', `/${kind}/${encodeURIComponent(id)}/status`, input, etag)
  },
  reviewVariantSetup(variantId: string, context: BrowserContext, signal?: AbortSignal) {
    const check = z.object({ code: z.enum(['CATALOG_REFERENCES', 'BASE_UNIT', 'UNIT_MAPPINGS', 'SALE_UNITS',
      'PURCHASE_UNITS', 'TRACKING_POLICY', 'TRACKING_MAPPING_COMPATIBILITY', 'TRADING_READINESS']),
      status: z.enum(['CONFIGURED', 'NOT_CONFIGURED', 'NEEDS_REVIEW', 'NOT_ASSESSED']), issueCode: z.string().nullable() })
    const schema = z.object({ variantId: uuidSchema, productId: uuidSchema, version: versionSchema,
      asOf: z.iso.datetime({ offset: true }), scope: z.literal('DRAFT_CONFIGURATION_ONLY'), activationAvailable: z.literal(false),
      checks: z.array(check).length(8).refine(checks => new Set(checks.map(value => value.code)).size === 8)
        .refine(checks => checks.every(value => value.code !== 'TRADING_READINESS' || value.status === 'NOT_ASSESSED')) })
    return request(`/variants/${encodeURIComponent(variantId)}/setup-review`, schema, context, { signal }).then(result => {
      if (result.data.variantId !== variantId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return result.data
    })
  },
  draftBarcodes(variantId: string, context: BrowserContext, signal?: AbortSignal) {
    const schema = z.object({ variantId: z.uuid(), productId: z.uuid(), version: z.number().int().nonnegative(),
      items: z.array(draftBarcodeSchema).max(50) })
    return request(`/variants/${encodeURIComponent(variantId)}/barcodes`, schema, context, { signal })
      .then(result => ({ data: result.data, etag: requireEtag(result.etag) }))
  },
  assignDraftBarcode(variantId: string, input: { unitId: string; rawValue: string; symbology: 'EAN_13' | 'UPC_A'; reason: string }, etag: string) {
    return createCatalogCommand('POST', `/variants/${encodeURIComponent(variantId)}/barcodes`, input, etag)
  },
  retireDraftBarcode(variantId: string, barcodeId: string, reason: string, etag: string) {
    return createCatalogCommand('POST', `/variants/${encodeURIComponent(variantId)}/barcodes/${encodeURIComponent(barcodeId)}/retire`, { reason }, etag)
  },
  lookupDraftBarcode(input: { rawValue: string; symbology: 'EAN_13' | 'UPC_A' }, context: BrowserContext, signal?: AbortSignal) {
    const schema = z.object({ assignment: draftBarcodeSchema, productId: uuidSchema, productSku: z.string(),
      productNames: z.object({ en: z.string().optional(), ur: z.string().optional() })
        .refine(names => Boolean(names.en || names.ur)),
      productStatus: z.enum(['DRAFT', 'ACTIVE', 'INACTIVE', 'DISCONTINUED']), productVersion: versionSchema, variantSku: z.string(), variantStatus: z.enum(['DRAFT', 'ACTIVE', 'INACTIVE', 'DISCONTINUED']) })
    return request('/barcodes/lookup', schema, context, { previewBody: input, signal }).then(result => {
      if (result.data.assignment.canonicalGtin14 !== input.rawValue.padStart(14, '0')) {
        throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      }
      return result.data
    })
  },
  validateBarcode(input: { rawValue: string; symbology: 'EAN_13' | 'UPC_A' }, context: BrowserContext, signal?: AbortSignal) {
    const schema = z.object({ symbology: z.enum(['EAN_13', 'UPC_A']), value: z.string().regex(/^[0-9]{12,13}$/),
      canonicalGtin14: z.string().regex(/^[0-9]{14}$/) })
    return request('/barcodes/validate', schema, context, { previewBody: input, signal }).then(result => {
      if (result.data.value !== input.rawValue || result.data.symbology !== input.symbology
        || result.data.canonicalGtin14 !== input.rawValue.padStart(14, '0')) {
        throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      }
      return result.data
    })
  },
  completeBarcode(input: { digits: string; symbology: 'EAN_13' | 'UPC_A' }, context: BrowserContext, signal?: AbortSignal) {
    const schema = z.object({ symbology: z.enum(['EAN_13', 'UPC_A']), value: z.string().regex(/^[0-9]{12,13}$/),
      canonicalGtin14: z.string().regex(/^[0-9]{14}$/) })
    return request('/barcodes/check-digit', schema, context, { previewBody: input, signal }).then(result => {
      const value = result.data
      if (value.symbology !== input.symbology || value.value.length !== (input.symbology === 'EAN_13' ? 13 : 12)
        || value.value.slice(0, -1) !== input.digits || value.canonicalGtin14 !== value.value.padStart(14, '0')) {
        throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      }
      return value
    })
  },
  discoverProducts(options: ProductDiscoveryOptions, context: BrowserContext, signal?: AbortSignal) {
    return request('/products', productDiscoveryPageSchema, context, { params: discoveryParams(options), signal })
      .then(result => result.data)
  },
  listMasters(kind: MasterKind, context: BrowserContext, options: { q?: string; active?: boolean; parentId?: string; limit?: number; cursor?: string } = {}, signal?: AbortSignal) {
    return request(`/` + kind, pageSchema(masterSchema), context, { params: pageParams(options), signal }).then(result => result.data)
  },
  compatibleBrands(manufacturerId: string | null, context: BrowserContext,
    options: { q?: string; active?: boolean; limit?: number; cursor?: string } = {}, signal?: AbortSignal) {
    const params = pageParams(options)
    if (manufacturerId !== null) params.set('manufacturerId', manufacturerId)
    return request('/brands/compatible', pageSchema(masterSchema), context, { params, signal }).then(result => {
      if (result.data.items.some(item => item.kind !== 'BRAND' || (item.manufacturerId !== null
        && item.manufacturerId.toLowerCase() !== manufacturerId?.toLowerCase()))) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return result.data
    })
  },
  getMaster(kind: MasterKind, id: string, context: BrowserContext, signal?: AbortSignal) {
    return request(`/${kind}/${encodeURIComponent(id)}`, masterSchema, context, { signal }).then(result => ({ data: result.data, etag: requireEtag(result.etag) }))
  },
  getProduct(id: string, context: BrowserContext, signal?: AbortSignal) {
    return request(`/products/${encodeURIComponent(id)}`, productSchema, context, { signal }).then(result => ({ data: result.data, etag: requireEtag(result.etag) }))
  },
  getVariant(id: string, context: BrowserContext, signal?: AbortSignal) {
    return request(`/variants/${encodeURIComponent(id)}`, variantSchema, context, { signal }).then(result => ({ data: result.data, etag: requireEtag(result.etag) }))
  },
  getVariantUnits(id: string, context: BrowserContext, signal?: AbortSignal) {
    return request(`/variants/${encodeURIComponent(id)}/units`, variantUnitsSchema, context, { signal }).then(result => ({ data: result.data, etag: requireEtag(result.etag) }))
  },
  getVariantTracking(id: string, context: BrowserContext, signal?: AbortSignal) {
    return request(`/variants/${encodeURIComponent(id)}/tracking-policy`, trackingSchema, context, { signal }).then(result => ({ data: result.data, etag: requireEtag(result.etag) }))
  },
  previewConversion(variantId: string, unitId: string, quantity: string, context: BrowserContext, signal?: AbortSignal) {
    const params = new URLSearchParams({ quantity })
    return request(`/variants/${encodeURIComponent(variantId)}/units/${encodeURIComponent(unitId)}/conversion`, conversionSchema, context, { params, signal }).then(result => result.data)
  },
  previewUnitConversion(variantId: string, fromUnitId: string, toUnitId: string, quantity: string, context: BrowserContext, signal?: AbortSignal) {
    const decimal = z.string().regex(/^[0-9]+(\.[0-9]+)?$/)
    const schema = z.object({ variantId: uuidSchema, productId: uuidSchema, version: versionSchema,
      fromUnitId: uuidSchema, toUnitId: uuidSchema, baseUnitId: uuidSchema, quantity: decimal,
      convertedQuantity: decimal, baseQuantity: decimal, sourceMappingId: uuidSchema, sourceMappingVersion: versionSchema,
      targetMappingId: uuidSchema, targetMappingVersion: versionSchema })
    return request(`/variants/${encodeURIComponent(variantId)}/unit-conversion`, schema, context,
      { params: new URLSearchParams({ fromUnitId, toUnitId, quantity }), signal }).then(result => {
      if (result.data.variantId !== variantId || result.data.fromUnitId !== fromUnitId || result.data.toUnitId !== toUnitId) {
        throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      }
      return result.data
    })
  },
  productHistory(id: string, context: BrowserContext, options: { limit?: number; cursor?: string } = {}, signal?: AbortSignal) {
    const params = new URLSearchParams()
    if (options.limit !== undefined) params.set('limit', String(options.limit))
    if (options.cursor) params.set('cursor', options.cursor)
    return request(`/products/${encodeURIComponent(id)}/history`, historyPageSchema, context, { params, signal }).then(result => result.data)
  },
  masterHistory(kind: MasterKind, id: string, context: BrowserContext, options: { limit?: number; cursor?: string } = {}, signal?: AbortSignal) {
    const params = new URLSearchParams()
    if (options.limit !== undefined) params.set('limit', String(options.limit))
    if (options.cursor) params.set('cursor', options.cursor)
    return request(`/${kind}/${encodeURIComponent(id)}/history`, historyPageSchema, context, { params, signal }).then(result => result.data)
  },
  async runCommand<T = CatalogMutation>(command: Command, schema: z.ZodType<T>, context: BrowserContext, signal?: AbortSignal) {
    const result = await request(command.path, schema, context, { command, signal })
    return { data: result.data, etag: requireEtag(result.etag) }
  },
  createMasterCommand(kind: 'manufacturers' | 'brands' | 'categories' | 'units', body: unknown) {
    return createCatalogCommand('POST', `/${kind}`, body)
  },
  createProductCommand(body: ProductInput) {
    return createCatalogCommand('POST', '/products', body)
  },
  updateProductCommand(id: string, body: Omit<ProductInput, 'sku' | 'type'> & { reason: string }, etag: string) {
    return createCatalogCommand('PATCH', `/products/${encodeURIComponent(id)}`, body, etag)
  },
  updateCategoryCommand(id: string, body: CategoryReplacement, etag: string) {
    return createCatalogCommand('PATCH', `/categories/${encodeURIComponent(id)}`, body, etag)
  },
  updateManufacturerNamesCommand(id: string, body: { legalName: string; displayName: string; reason: string }, etag: string) {
    return createCatalogCommand('PATCH', `/manufacturers/${encodeURIComponent(id)}`, body, etag)
  },
  updateBrandNameCommand(id: string, body: { name: string; reason: string }, etag: string) {
    return createCatalogCommand('PATCH', `/brands/${encodeURIComponent(id)}`, body, etag)
  },
  updateUnitNameCommand(id: string, body: { name: string; reason: string }, etag: string) {
    return createCatalogCommand('PATCH', `/units/${encodeURIComponent(id)}/name`, body, etag)
  },
  variantDetails(variantId: string, context: BrowserContext, signal?: AbortSignal) {
    const details = z.object({ manufacturerPartNumber: z.string().max(200), countryOfOrigin: z.string().max(200), storageNotes: z.string().max(2000) })
    const schema = z.object({ variantId: uuidSchema, productId: uuidSchema, version: versionSchema, details: details.nullable() })
    return request(`/variants/${encodeURIComponent(variantId)}/descriptive-details`, schema, context, { signal }).then(result => {
      if (result.data.variantId !== variantId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return { data: result.data, etag: requireEtag(result.etag) }
    })
  },
  setVariantDetailsCommand(variantId: string, body: { manufacturerPartNumber: string; countryOfOrigin: string; storageNotes: string; reason: string }, etag: string) {
    return createCatalogCommand('PUT', `/variants/${encodeURIComponent(variantId)}/descriptive-details`, body, etag)
  },
  packHierarchy(variantId: string, context: BrowserContext, signal?: AbortSignal) {
    const edge = z.object({ parentUnitId: uuidSchema, childUnitId: uuidSchema, childCount: z.string().regex(/^[0-9]{1,14}$/).refine(value => /[1-9]/.test(value)) })
    const unit = z.object({ unitId: uuidSchema, code: z.string(), baseFactor: z.string().regex(/^[0-9]+(\.[0-9]+)?$/), active: z.boolean(), historicalUsed: z.boolean() })
    const schema = z.object({ variantId: uuidSchema, productId: uuidSchema, version: versionSchema,
      units: z.array(unit).min(1).max(51), edges: z.array(edge).max(50) }).refine(value => {
      const ids = new Set(value.units.map(unit => unit.unitId))
      return ids.size === value.units.length && value.edges.every(edge => ids.has(edge.parentUnitId) && ids.has(edge.childUnitId))
    })
    return request(`/variants/${encodeURIComponent(variantId)}/pack-hierarchy`, schema, context, { signal }).then(result => {
      if (result.data.variantId !== variantId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return { data: result.data, etag: requireEtag(result.etag) }
    })
  },
  setPackHierarchyCommand(variantId: string, body: { edges: { parentUnitId: string; childUnitId: string; childCount: string }[]; reason: string }, etag: string) {
    return createCatalogCommand('PUT', `/variants/${encodeURIComponent(variantId)}/pack-hierarchy`, body, etag)
  },
  createVariantCommand(productId: string, body: VariantInput, productEtag: string) {
    return createCatalogCommand('POST', `/products/${encodeURIComponent(productId)}/variants`, body, productEtag)
  },
  setVariantUnitCommand(variantId: string, unitId: string, body: VariantUnitInput, productEtag: string) {
    return createCatalogCommand('PUT', `/variants/${encodeURIComponent(variantId)}/units/${encodeURIComponent(unitId)}`, body, productEtag)
  },
  setVariantTrackingCommand(variantId: string, body: VariantTrackingInput, productEtag: string) {
    return createCatalogCommand('PUT', `/variants/${encodeURIComponent(variantId)}/tracking-policy`, body, productEtag)
  },
  mutationSchema,
  masterSchema,
  productSchema,
  variantSchema,
  variantUnitsSchema,
  trackingSchema,
  conversionSchema,
}
