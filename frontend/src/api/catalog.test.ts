import { afterEach, describe, expect, it, vi } from 'vitest'
import { BrowserContext } from './browserSession'
import { CatalogApiError, catalogApi } from './catalog'

const context: BrowserContext = {
  userId: 'operator', businessId: 'business', activeBranchId: 'branch', displayName: 'Operator',
  capabilities: [], authorizationEpoch: 4, csrfToken: 'csrf-secret',
  idleExpiresAt: '2026-10-29T17:00:00Z', absoluteExpiresAt: '2026-10-30T00:00:00Z',
}
const product = {
  id: '137ba3d4-a9e2-4dab-8814-fbdd575e137e', sku: 'RICE-01', names: { en: 'Rice' }, description: '',
  categoryId: '137ba3d4-a9e2-4dab-8814-fbdd575e137f', manufacturerId: null, brandId: null,
  status: 'DRAFT', type: 'STOCKED_GOOD', version: 3, inventoryPolicy: { trackInventory: true }, variants: [],
}
const discoveryItem = {
  id: product.id,
  sku: 'RICE-01',
  names: { en: 'Rice', ur: 'چاول' },
  status: 'DRAFT',
  type: 'STOCKED_GOOD',
  categoryId: product.categoryId,
  manufacturerId: null,
  brandId: null,
  variants: [],
  matchType: 'BROWSE',
}
const json = (body: unknown, headers: HeadersInit = {}, status = 200) => new Response(JSON.stringify(body), { status, headers })

afterEach(() => vi.restoreAllMocks())

describe('catalog transport', () => {
  it('requests unit-to-unit previews with decimal strings and rejects another destination or numeric quantities', async () => {
    const from = product.id; const to = product.categoryId
    const value = { variantId: product.id, productId: product.id, version: 3, fromUnitId: from, toUnitId: to,
      baseUnitId: from, quantity: '2', convertedQuantity: '24', baseQuantity: '144', sourceMappingId: from,
      sourceMappingVersion: 0, targetMappingId: to, targetMappingVersion: 0 }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(value))
    expect(await catalogApi.previewUnitConversion(product.id, from, to, '2', context)).toEqual(value)
    const url = new URL(String(fetch.mock.calls[0][0]))
    expect(url.searchParams.get('quantity')).toBe('2'); expect(url.searchParams.get('toUnitId')).toBe(to)
    expect(fetch.mock.calls[0][1]?.method ?? 'GET').toBe('GET')
    fetch.mockResolvedValue(json({ ...value, toUnitId: from }))
    await expect(catalogApi.previewUnitConversion(product.id, from, to, '2', context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValue(json({ ...value, convertedQuantity: 24 }))
    await expect(catalogApi.previewUnitConversion(product.id, from, to, '2', context)).rejects.toBeInstanceOf(CatalogApiError)
  })

  it('posts supplied barcode digits with CSRF and rejects substituted calculation responses', async () => {
    const value = { symbology: 'UPC_A', value: '036000291452', canonicalGtin14: '00036000291452' }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(value))
    const input = { digits: '03600029145', symbology: 'UPC_A' as const }
    expect(await catalogApi.completeBarcode(input, context)).toEqual(value)
    const [url, init] = fetch.mock.calls[0]
    expect(String(url)).toContain('/barcodes/check-digit')
    expect(init?.method).toBe('POST'); expect(JSON.parse(String(init?.body))).toEqual(input)
    expect(new Headers(init?.headers).get('X-CSRF-Token')).toBe(context.csrfToken)
    expect(new Headers(init?.headers).has('Idempotency-Key')).toBe(false)
    for (const changed of [{ ...value, symbology: 'EAN_13' }, { ...value, value: '136000291452' },
      { ...value, canonicalGtin14: '00000000000000' }]) {
      fetch.mockResolvedValue(json(changed))
      await expect(catalogApi.completeBarcode(input, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    }
  })

  it('accepts variant part-number match labels and rejects a part-number root without a variant', async () => {
    const variant={id:product.id,productId:product.id,sku:'PART-V',attributes:{},baseUnitId:product.categoryId,status:'DRAFT',version:0}
    const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValue(json({items:[{...discoveryItem,variants:[variant],matchType:'EXACT_PART_NUMBER'}],nextCursor:null,asOf:'2026-12-05T10:00:00Z',completeness:'COMPLETE'}))
    expect((await catalogApi.discoverProducts({q:'00012-aB'},context)).items[0].matchType).toBe('EXACT_PART_NUMBER')
    expect(new URL(String(fetch.mock.calls[0][0])).searchParams.get('q')).toBe('00012-aB')
    fetch.mockResolvedValue(json({items:[{...discoveryItem,matchType:'PART_NUMBER_PREFIX'}],nextCursor:null,asOf:'2026-12-05T10:00:00Z',completeness:'COMPLETE'}))
    await expect(catalogApi.discoverProducts({q:'00012'},context)).rejects.toMatchObject({code:'INVALID_CATALOG_RESPONSE'})
  })

  it('reads compatible brands with explicit filters and rejects another manufacturer in the response', async () => {
    const brand = { id: product.id, kind: 'BRAND', code: null, names: { en: 'Brand' }, active: true, version: 0,
      parentId: null, pathIds: [], manufacturerId: product.categoryId, dimension: null, precision: null, fractionalAllowed: null }
    const page = { items: [brand], nextCursor: null, asOf: '2026-12-04T10:00:00Z', completeness: 'COMPLETE' }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(page))
    const controller = new AbortController()
    await catalogApi.compatibleBrands(product.categoryId, context, { q: '%_!', active: true, limit: 50, cursor: 'next' }, controller.signal)
    const url = new URL(String(fetch.mock.calls[0][0]))
    expect(url.pathname).toBe('/api/v1/catalog/brands/compatible')
    expect(url.searchParams.get('manufacturerId')).toBe(product.categoryId)
    expect(url.searchParams.get('q')).toBe('%_!'); expect(url.searchParams.get('cursor')).toBe('next')
    expect(fetch.mock.calls[0][1]).toMatchObject({ method: 'GET', signal: controller.signal, cache: 'no-store', credentials: 'same-origin' })
    expect(new Headers(fetch.mock.calls[0][1]?.headers).has('Idempotency-Key')).toBe(false)
    await expect(catalogApi.compatibleBrands(null, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
  })

  it('reads a scoped setup review without mutation headers and rejects activation claims or mismatched identities', async () => {
    const codes = ['CATALOG_REFERENCES', 'BASE_UNIT', 'UNIT_MAPPINGS', 'SALE_UNITS', 'PURCHASE_UNITS',
      'TRACKING_POLICY', 'TRACKING_MAPPING_COMPATIBILITY', 'TRADING_READINESS']
    const review = { variantId: product.id, productId: product.id, version: 2, asOf: '2026-12-04T10:00:00Z',
      scope: 'DRAFT_CONFIGURATION_ONLY', activationAvailable: false,
      checks: codes.map(code => ({ code, status: code === 'TRADING_READINESS' ? 'NOT_ASSESSED' : 'CONFIGURED', issueCode: null })) }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(review))
    const controller = new AbortController()
    expect((await catalogApi.reviewVariantSetup(product.id, context, controller.signal)).activationAvailable).toBe(false)
    const [url, init] = fetch.mock.calls[0]
    expect(String(url)).toContain(`/variants/${product.id}/setup-review`)
    expect(init).toMatchObject({ method: 'GET', credentials: 'same-origin', cache: 'no-store', signal: controller.signal })
    expect(new Headers(init?.headers).has('Idempotency-Key')).toBe(false)
    fetch.mockResolvedValue(json({ ...review, activationAvailable: true }))
    await expect(catalogApi.reviewVariantSetup(product.id, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValue(json({ ...review, checks: review.checks.map(check => ({ ...check, status: 'CONFIGURED' })) }))
    await expect(catalogApi.reviewVariantSetup(product.id, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValue(json({ ...review, variantId: '137ba3d4-a9e2-4dab-8814-fbdd575e137f' }))
    await expect(catalogApi.reviewVariantSetup(product.id, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
  })

  it('looks up equivalent barcode identities through a cancellable CSRF POST without command keys', async () => {
    const input = { rawValue: '0036000291452', symbology: 'EAN_13' as const }
    const record = { assignment: { id: product.id, variantId: product.id, unitId: product.id, symbology: 'UPC_A',
      rawValue: '036000291452', canonicalGtin14: '00036000291452', baseFactor: '1', status: 'RETIRED' },
      productId: product.id, productSku: product.sku, productNames: product.names, productStatus: 'DRAFT',
      productVersion: 3, variantSku: 'RICE-PACK', variantStatus: 'DRAFT' }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(record))
    const controller = new AbortController()
    expect((await catalogApi.lookupDraftBarcode(input, context, controller.signal)).assignment.status).toBe('RETIRED')
    const [url, init] = fetch.mock.calls[0]
    expect(String(url)).toBe(`${window.location.origin}/api/v1/catalog/barcodes/lookup`)
    expect(init).toMatchObject({ method: 'POST', credentials: 'same-origin', cache: 'no-store', signal: controller.signal })
    const headers = new Headers(init?.headers)
    expect(headers.get('X-CSRF-Token')).toBe(context.csrfToken)
    expect(headers.has('Idempotency-Key')).toBe(false)
    expect(headers.has('If-Match')).toBe(false)
    expect(JSON.parse(String(init?.body))).toEqual(input)
    fetch.mockResolvedValue(json({ ...record, assignment: { ...record.assignment, canonicalGtin14: '06291041500213' } }))
    await expect(catalogApi.lookupDraftBarcode(input, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
  })

  it('checks barcodes with a cancellable CSRF-protected POST without creating a command identity', async () => {
    const input = { rawValue: '036000291452', symbology: 'UPC_A' as const }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      symbology: 'UPC_A', value: input.rawValue, canonicalGtin14: '00036000291452',
    }))
    const controller = new AbortController()
    expect(await catalogApi.validateBarcode(input, context, controller.signal)).toMatchObject({ value: input.rawValue })
    const [url, init] = fetch.mock.calls[0]
    expect(String(url)).toBe(`${window.location.origin}/api/v1/catalog/barcodes/validate`)
    expect(init).toMatchObject({ method: 'POST', credentials: 'same-origin', cache: 'no-store', signal: controller.signal })
    const headers = new Headers(init?.headers)
    expect(headers.get('X-CSRF-Token')).toBe(context.csrfToken)
    expect(headers.has('Idempotency-Key')).toBe(false)
    expect(JSON.parse(String(init?.body))).toEqual(input)
  })

  it('rejects barcode responses that change the submitted identity', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      symbology: 'EAN_13', value: '6291041500213', canonicalGtin14: '06291041500213',
    }))
    await expect(catalogApi.validateBarcode({ rawValue: '036000291452', symbology: 'UPC_A' }, context))
      .rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
  })

  it('uses verified same-origin cookies, no-store, cancellation, and the server product ETag', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(product, { ETag: '"3"' }))
    const controller = new AbortController()
    const result = await catalogApi.getProduct(product.id, context, controller.signal)

    expect(result).toEqual({ data: product, etag: '"3"' })
    expect(String(fetch.mock.calls[0][0])).toBe(`${window.location.origin}/api/v1/catalog/products/${product.id}`)
    expect(fetch.mock.calls[0][1]).toMatchObject({ credentials: 'same-origin', cache: 'no-store', signal: controller.signal })
  })

  it('preserves decimal quantities as strings and sends CSRF, idempotency, and the original parent ETag', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: product.id, version: 4, status: 'DRAFT' }, { ETag: '"4"' }))
    const command = catalogApi.setVariantUnitCommand('variant-id', 'unit-id', {
      baseFactor: '0.000125', saleAllowed: true, purchaseAllowed: false, wholePackOnly: false, reason: 'Reviewed factor',
    }, '"3"')
    await catalogApi.runCommand(command, catalogApi.mutationSchema, context)

    const [, init] = fetch.mock.calls[0]
    const headers = new Headers(init?.headers)
    expect(init?.method).toBe('PUT')
    expect(headers.get('X-CSRF-Token')).toBe('csrf-secret')
    expect(headers.get('Idempotency-Key')).toBe(command.idempotencyKey)
    expect(headers.get('If-Match')).toBe('"3"')
    expect(JSON.parse(String(init?.body))).toMatchObject({ baseFactor: '0.000125' })
    expect(init).toMatchObject({ credentials: 'same-origin', cache: 'no-store' })
  })

  it('uses only documented master filters and cursor parameters', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      items: [], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE',
    }))
    await catalogApi.listMasters('categories', context, { q: 'rice & flour', active: true, parentId: 'parent-id', limit: 50, cursor: 'cursor-token' })
    expect(String(fetch.mock.calls[0][0])).toBe(`${window.location.origin}/api/v1/catalog/categories?q=rice+%26+flour&active=true&parentId=parent-id&limit=50&cursor=cursor-token`)
  })

  it('sends the bounded discovery query with no-store transport and cancellation', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      items: [discoveryItem], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE',
    }))
    const controller = new AbortController()
    const options = {
      q: 'rice & flour', context: 'CATALOG' as const, status: 'DRAFT' as const,
      categoryId: product.categoryId, manufacturerId: product.id, brandId: product.categoryId,
      limit: 25, cursor: 'cursor-token',
    }
    const page = await catalogApi.discoverProducts(options, context, controller.signal)

    expect(page.items).toEqual([discoveryItem])
    expect(String(fetch.mock.calls[0][0])).toBe(`${window.location.origin}/api/v1/catalog/products?q=rice+%26+flour&context=CATALOG&status=DRAFT&categoryId=${product.categoryId}&manufacturerId=${product.id}&brandId=${product.categoryId}&limit=25&cursor=cursor-token`)
    expect(fetch.mock.calls[0][1]).toMatchObject({ credentials: 'same-origin', cache: 'no-store', signal: controller.signal })
  })

  it('rejects malformed discovery identities, names, variant cardinality and duplicate row identities', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch')
    const page = (items: unknown[]) => ({ items, nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' })
    const variant = { id: product.categoryId, productId: product.id, sku: 'RICE-A', attributes: {},
      baseUnitId: product.categoryId, status: 'DRAFT', version: 0 }
    fetch.mockResolvedValueOnce(json(page([{ ...discoveryItem, variants: [variant], id: product.categoryId }])))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValueOnce(json(page([{ ...discoveryItem, variants: [variant, { ...variant, id: product.id }] }])))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValueOnce(json(page([{ ...discoveryItem, names: { fr: 'Riz' } }])))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValueOnce(json(page([discoveryItem, discoveryItem])))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValueOnce(json(page([{ ...discoveryItem, names: { en: ' ' } }])))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValueOnce(json(page([{ ...discoveryItem, variants: [{ ...variant, attributes: { warehouse: 'A' } }] }])))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValueOnce(json({ ...page([]), nextCursor: 'x'.repeat(4097) }))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    fetch.mockResolvedValueOnce(json(page(Array.from({ length: 101 }, (_, index) => ({
      ...discoveryItem, id: `137ba3d4-a9e2-4dab-8814-fbdd575e${String(index).padStart(4, '0')}`,
    })))))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
  })

  it('exposes safe retry-after seconds for throttled search reads only', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      code: 'CATALOG_SEARCH_THROTTLED', message: 'safe', retryable: false,
    }, { 'Retry-After': '17' }, 429))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({
      status: 429, code: 'CATALOG_SEARCH_THROTTLED', retryAfterSeconds: 17, outcomeUnknown: false,
    })
  })

  it('keeps search unavailability distinct from command outcome errors', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      code: 'CATALOG_SEARCH_UNAVAILABLE', message: 'retry the read', retryable: true,
    }, {}, 503))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({
      status: 503, code: 'CATALOG_SEARCH_UNAVAILABLE', retryable: true,
    })
  })

  it('propagates denied discovery reads as safe authorization errors', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'FORBIDDEN', message: 'safe', retryable: false }, {}, 403))
    await expect(catalogApi.discoverProducts({}, context)).rejects.toMatchObject({
      status: 403, code: 'FORBIDDEN', retryable: false,
    })
  })

  it.each(['manufacturers', 'brands', 'categories', 'units'] as const)(
    'uses bounded active reference reads and strong independent detail reads for %s', async kind => {
      const kindName = kind === 'manufacturers' ? 'MANUFACTURER' : kind === 'brands' ? 'BRAND'
        : kind === 'categories' ? 'CATEGORY' : 'UNIT'
      const id = '137ba3d4-a9e2-4dab-8814-fbdd575e137f'
      const master = {
        id, kind: kindName, code: kind === 'units' ? 'KG' : null, names: { en: 'Example' }, active: true, version: 2,
        parentId: null, pathIds: kind === 'categories' ? [id] : [], manufacturerId: null,
        dimension: kind === 'units' ? 'MASS' : null, precision: kind === 'units' ? 3 : null,
        fractionalAllowed: kind === 'units' ? true : null,
      }
      const fetch = vi.spyOn(globalThis, 'fetch')
        .mockResolvedValueOnce(json({ items: [master], nextCursor: 'next', asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }))
        .mockResolvedValueOnce(json(master, { ETag: '"2"' }))
      const controller = new AbortController()
      const options = { q: 'rice & flour', active: true, ...(kind === 'categories' ? { parentId: id } : {}), limit: 50, cursor: 'page-2' }
      const page = await catalogApi.listMasters(kind, context, options, controller.signal)

      const listUrl = new URL(String(fetch.mock.calls[0][0]))
      expect(listUrl.pathname).toBe(`/api/v1/catalog/${kind}`)
      expect([...listUrl.searchParams.entries()]).toEqual([
        ['q', 'rice & flour'], ['active', 'true'], ...(kind === 'categories' ? [['parentId', id]] : []), ['limit', '50'], ['cursor', 'page-2'],
      ])
      expect(page.items[0].id).toBe(id)
      expect(fetch.mock.calls[0][1]).toMatchObject({ credentials: 'same-origin', cache: 'no-store', signal: controller.signal })

      const detail = await catalogApi.getMaster(kind, id, context, controller.signal)
      expect(detail).toEqual({ data: master, etag: '"2"' })
      expect(String(fetch.mock.calls[1][0])).toBe(`${window.location.origin}/api/v1/catalog/${kind}/${id}`)
      expect(fetch.mock.calls[1][1]).toMatchObject({ credentials: 'same-origin', cache: 'no-store', signal: controller.signal })
    },
  )

  it('rejects malformed reference pages and weak reference-detail ETags', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ items: [{ id: 'bad' }], nextCursor: null,
      asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }))
    await expect(catalogApi.listMasters('brands', context, { active: true, limit: 50 }))
      .rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      id: product.categoryId, kind: 'CATEGORY', code: null, names: { en: 'Pantry' }, active: true, version: 2,
      parentId: null, pathIds: [product.categoryId], manufacturerId: null, dimension: null, precision: null, fractionalAllowed: null,
    }, { ETag: 'W/"2"' }))
    await expect(catalogApi.getMaster('categories', product.categoryId, context))
      .rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    expect(fetch).toHaveBeenCalledOnce()
  })

  it('loads the installed master-history route with its cursor and validates entries', async () => {
    const entry = {
      id: '137ba3d4-a9e2-4dab-8814-fbdd575e137a', at: '2026-10-29T12:00:00Z',
      actorRef: { sourceType: 'USER', sourceId: product.id, readable: false }, action: 'UPDATED', safeReason: 'Reviewed label',
      fromVersion: 2, toVersion: 3, changes: [{ field: 'name', before: 'Old', after: 'New' }],
    }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({
      items: [entry], nextCursor: null, asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE',
    }))
    const page = await catalogApi.masterHistory('categories', product.id, context, { limit: 50, cursor: 'next-token' })

    expect(page.items).toEqual([entry])
    expect(String(fetch.mock.calls[0][0])).toBe(`${window.location.origin}/api/v1/catalog/categories/${product.id}/history?limit=50&cursor=next-token`)
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ items: [{ ...entry, actorRef: {} }], nextCursor: null,
      asOf: '2026-10-29T12:00:00Z', completeness: 'COMPLETE' }))
    await expect(catalogApi.masterHistory('units', product.id, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
  })

  it('sends category replacement including explicit root move under the reviewed ETag', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: product.id, version: 4, status: 'DRAFT' }, { ETag: '"4"' }))
    const command = catalogApi.updateCategoryCommand(product.id, { name: 'Pantry', parentId: null, reason: 'Move to root' }, '"3"')
    await catalogApi.runCommand(command, catalogApi.mutationSchema, context)

    const [, init] = fetch.mock.calls[0]
    const headers = new Headers(init?.headers)
    expect(init?.method).toBe('PATCH')
    expect(new URL(String(fetch.mock.calls[0][0])).pathname).toBe(`/api/v1/catalog/categories/${product.id}`)
    expect(headers.get('If-Match')).toBe('"3"')
    expect(headers.get('Idempotency-Key')).toBe(command.idempotencyKey)
    expect(JSON.parse(String(init?.body))).toEqual({ name: 'Pantry', parentId: null, reason: 'Move to root' })
  })

  it('rejects malformed DTOs and missing or weak ETags', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ permissions: ['catalog.read'] }))
    await expect(catalogApi.getProduct(product.id, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json(product))
    await expect(catalogApi.getProduct(product.id, context)).rejects.toMatchObject({ code: 'INVALID_CATALOG_RESPONSE' })
  })

  it('requires a strong response ETag for successful commands', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ id: product.id, version: 4, status: 'DRAFT' }))
    const command = catalogApi.createProductCommand({
      sku: 'RICE-01', names: { en: 'Rice' }, description: '', categoryId: product.categoryId,
      manufacturerId: null, brandId: null, type: 'STOCKED_GOOD',
    })
    await expect(catalogApi.runCommand(command, catalogApi.mutationSchema, context)).rejects.toMatchObject({
      code: 'INVALID_CATALOG_RESPONSE', status: 502, outcomeUnknown: true,
    })
  })

  it('sends the supplied bilingual product names in the installed draft request', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(
      { id: product.id, version: 4, status: 'DRAFT' }, { ETag: '"4"' },
    ))
    const names = { en: 'Rice', ur: 'چاول' }
    const command = catalogApi.createProductCommand({
      sku: 'RICE-01', names, description: '', categoryId: product.categoryId,
      manufacturerId: null, brandId: null, type: 'STOCKED_GOOD',
    })
    await catalogApi.runCommand(command, catalogApi.mutationSchema, context)

    const [url, init] = fetch.mock.calls[0]
    const headers = new Headers(init?.headers)
    expect(String(url)).toBe(`${window.location.origin}/api/v1/catalog/products`)
    expect(init?.method).toBe('POST')
    expect(headers.get('X-CSRF-Token')).toBe(context.csrfToken)
    expect(headers.get('Idempotency-Key')).toBe(command.idempotencyKey)
    expect(JSON.parse(String(init?.body))).toMatchObject({ names })
  })

  it('returns only safe server error codes and preserves retryable unknown outcomes', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'VERSION_CONFLICT', message: 'private detail', retryable: false }, {}, 412))
    await expect(catalogApi.listMasters('units', context)).rejects.toMatchObject({
      status: 412, code: 'VERSION_CONFLICT', message: 'VERSION_CONFLICT',
    })
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'CATALOG_UNAVAILABLE', message: 'internal detail', retryable: true }, {}, 503))
    await expect(catalogApi.listMasters('units', context)).rejects.toMatchObject({
      status: 503, code: 'CATALOG_UNAVAILABLE', retryable: true,
    })
  })

  it('marks network failures as unknown and never performs an implicit retry', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('offline'))
    let error: unknown
    try { await catalogApi.listMasters('brands', context) } catch (failure) { error = failure }
    expect(error).toBeInstanceOf(CatalogApiError)
    expect(error).toMatchObject({ status: 0, outcomeUnknown: true })
    expect(fetch).toHaveBeenCalledOnce()
  })
  it('keeps administrative ACTIVE and INACTIVE identifier lookup separate from trading resolution', async () => {
    const unit = '137ba3d4-a9e2-4dab-8814-fbdd575e137c'
    const variant = '137ba3d4-a9e2-4dab-8814-fbdd575e137d'
    const record = { assignment: { id: unit, variantId: variant, unitId: unit, symbology: 'UPC_A',
      rawValue: '036000291452', canonicalGtin14: '00036000291452', baseFactor: '1', status: 'ACTIVE' },
      productId: product.id, productSku: 'RICE', productNames: { en: 'Rice' }, productStatus: 'ACTIVE', productVersion: 5,
      variantSku: 'RICE-PACK', variantStatus: 'ACTIVE' }
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json(record))
      .mockResolvedValueOnce(json({ ...record, assignment: { ...record.assignment, status: 'INACTIVE' }, productStatus: 'INACTIVE', variantStatus: 'INACTIVE' }))
    expect((await catalogApi.lookupDraftBarcode({ rawValue: '036000291452', symbology: 'UPC_A' }, context)).productStatus).toBe('ACTIVE')
    expect((await catalogApi.lookupDraftBarcode({ rawValue: '036000291452', symbology: 'UPC_A' }, context)).productStatus).toBe('INACTIVE')
    expect(fetch.mock.calls.every(([url]) => String(url).endsWith('/barcodes/lookup'))).toBe(true)
  })

})
