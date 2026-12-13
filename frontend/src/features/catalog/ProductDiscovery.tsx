import { useQuery } from '@tanstack/react-query'
import { FormEvent, KeyboardEvent, useEffect, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { CatalogApiError, ProductDiscoveryItem, ProductDiscoveryOptions, catalogApi } from '../../api/catalog'
import { catalogMessages as messages } from '../../locales/en/catalog'
import { MasterReferencePicker } from './MasterReferencePicker'

type DraftFilters = { q: string; categoryId: string; manufacturerId: string; brandId: string }

const EMPTY_FILTERS: DraftFilters = { q: '', categoryId: '', manufacturerId: '', brandId: '' }
const FIRST_PAGE_OPTIONS: ProductDiscoveryOptions = { context: 'CATALOG', status: 'DRAFT', limit: 20 }

interface ProductDiscoveryProps {
  context: BrowserContext
  canRead: boolean
  canManage: boolean
  openingDisabled?: boolean
  onOpenProduct?: (productId: string, trigger: HTMLElement) => void
  onOpenVariant?: (variantId: string, trigger: HTMLElement) => void
}

export function ProductDiscovery({ context, canRead, canManage, openingDisabled = false, onOpenProduct, onOpenVariant }: ProductDiscoveryProps) {
  const [draft, setDraft] = useState<DraftFilters>(EMPTY_FILTERS)
  const [submitted, setSubmitted] = useState<ProductDiscoveryOptions>(FIRST_PAGE_OPTIONS)
  const [cursors, setCursors] = useState<string[]>([])
  const [online, setOnline] = useState(() => typeof navigator === 'undefined' || navigator.onLine)
  const [retryAt, setRetryAt] = useState<number | null>(null)
  const [now, setNow] = useState(() => Date.now())
  const scope = [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch]
  const scopeKey = JSON.stringify(scope)
  const [appliedScopeKey, setAppliedScopeKey] = useState(scopeKey)
  const scopeChanged = appliedScopeKey !== scopeKey
  const visibleDraft = scopeChanged ? EMPTY_FILTERS : draft
  const visibleSubmitted = scopeChanged ? FIRST_PAGE_OPTIONS : submitted
  const visibleCursors = scopeChanged ? [] : cursors
  const cursor = visibleCursors.at(-1)
  const canSearch = canRead && canManage
  const query = useQuery({
    queryKey: ['catalog', ...scope, 'product-discovery', visibleSubmitted, cursor ?? null],
    queryFn: ({ signal }) => catalogApi.discoverProducts({ ...visibleSubmitted, ...(cursor === undefined ? {} : { cursor }) }, context, signal),
    enabled: canSearch,
    retry: false,
    gcTime: 0,
  })
  const apiError = query.error instanceof CatalogApiError ? query.error : null
  const retryAfter = apiError?.status === 429 ? apiError.retryAfterSeconds : null
  const secondsRemaining = retryAt === null ? 0 : Math.max(0, Math.ceil((retryAt - now) / 1000))
  const paused = !online || query.fetchStatus === 'paused' || apiError?.status === 0
  const showResults = canSearch && online && query.fetchStatus !== 'paused'
    && query.isSuccess && !query.isFetching && !query.isError

  useEffect(() => {
    const becameOnline = () => setOnline(true)
    const becameOffline = () => setOnline(false)
    window.addEventListener('online', becameOnline)
    window.addEventListener('offline', becameOffline)
    return () => {
      window.removeEventListener('online', becameOnline)
      window.removeEventListener('offline', becameOffline)
    }
  }, [])

  useEffect(() => {
    if (!scopeChanged) return
    setDraft(EMPTY_FILTERS)
    setSubmitted(FIRST_PAGE_OPTIONS)
    setCursors([])
    setAppliedScopeKey(scopeKey)
  }, [scopeChanged, scopeKey])

  useEffect(() => {
    if (apiError?.status !== 429 || retryAfter === null) {
      setRetryAt(null)
      return
    }
    const issuedAt = Date.now()
    setNow(issuedAt)
    setRetryAt(issuedAt + retryAfter * 1000)
  }, [apiError, retryAfter])

  useEffect(() => {
    if (retryAt === null) return
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [retryAt])

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const options: ProductDiscoveryOptions = {
      q: visibleDraft.q,
      context: 'CATALOG',
      status: 'DRAFT',
      limit: 20,
      ...(visibleDraft.categoryId.trim() ? { categoryId: visibleDraft.categoryId.trim() } : {}),
      ...(visibleDraft.manufacturerId.trim() ? { manufacturerId: visibleDraft.manufacturerId.trim() } : {}),
      ...(visibleDraft.brandId.trim() ? { brandId: visibleDraft.brandId.trim() } : {}),
    }
    setSubmitted(options)
    setCursors([])
  }

  function reset() {
    setDraft(EMPTY_FILTERS)
    setSubmitted(FIRST_PAGE_OPTIONS)
    setCursors([])
  }

  function update(field: keyof DraftFilters, value: string) {
    setDraft(current => ({ ...current, [field]: value }))
  }

  function submitOnEnter(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key !== 'Enter') return
    event.preventDefault()
    event.currentTarget.form?.requestSubmit()
  }

  const denied = !canRead || !canManage || apiError?.status === 401 || apiError?.status === 403
  const invalidCursor = apiError?.code === 'INVALID_CURSOR'
  const throttled = apiError?.status === 429
  const unavailable = query.isError && !denied && !invalidCursor && !throttled && !paused

  return (
    <section className="catalog-discovery" aria-labelledby="product-discovery-title">
      <header className="catalog-discovery-header">
        <div>
          <h3 id="product-discovery-title">{messages.discovery.title}</h3>
          <p>{messages.discovery.description}</p>
          <p>{messages.discovery.contextStatus}</p>
        </div>
        <p className="catalog-discovery-advisory">{messages.discovery.advisory}</p>
      </header>
      <form className="catalog-discovery-form" onSubmit={submit}>
        <fieldset disabled={!canSearch || denied}>
          <legend>{messages.discovery.filters}</legend>
          <label htmlFor="product-discovery-q">{messages.discovery.query}</label>
          <input id="product-discovery-q" value={visibleDraft.q} maxLength={256}
            onKeyDown={submitOnEnter}
            onChange={event => update('q', Array.from(event.target.value).slice(0, 128).join(''))} />
          <div className="catalog-discovery-classifications">
            <div>
              <label htmlFor="product-discovery-category">{messages.discovery.category}</label>
              <input id="product-discovery-category" value={visibleDraft.categoryId} inputMode="text" autoComplete="off"
                onChange={event => update('categoryId', event.target.value)} />
              <MasterReferencePicker context={context} canRead={canRead} kind="categories" value={visibleDraft.categoryId}
                onSelect={id => update('categoryId', id)} disabled={!canSearch || denied} idPrefix="product-discovery-category"
                label={messages.referencePicker.kindLabels.category} resetToken={scopeKey} />
            </div>
            <div>
              <label htmlFor="product-discovery-manufacturer">{messages.discovery.manufacturer}</label>
              <input id="product-discovery-manufacturer" value={visibleDraft.manufacturerId} inputMode="text" autoComplete="off"
                onChange={event => update('manufacturerId', event.target.value)} />
              <MasterReferencePicker context={context} canRead={canRead} kind="manufacturers" value={visibleDraft.manufacturerId}
                onSelect={id => update('manufacturerId', id)} disabled={!canSearch || denied} idPrefix="product-discovery-manufacturer"
                label={messages.referencePicker.kindLabels.manufacturer} resetToken={scopeKey} />
            </div>
            <div>
              <label htmlFor="product-discovery-brand">{messages.discovery.brand}</label>
              <input id="product-discovery-brand" value={visibleDraft.brandId} inputMode="text" autoComplete="off"
                onChange={event => update('brandId', event.target.value)} />
              <MasterReferencePicker context={context} canRead={canRead} kind="brands" value={visibleDraft.brandId}
                onSelect={id => update('brandId', id)} disabled={!canSearch || denied} idPrefix="product-discovery-brand"
                label={messages.referencePicker.kindLabels.brand} resetToken={scopeKey} />
            </div>
          </div>
          <p>{messages.discovery.explicit}</p>
          <div className="catalog-discovery-controls">
            <button type="submit" disabled={!canSearch || denied}>{messages.discovery.search}</button>
            <button type="button" onClick={reset} disabled={!canSearch || denied}>{messages.discovery.reset}</button>
          </div>
        </fieldset>
      </form>

      {denied && <p role="status">{messages.discovery.denied}</p>}
      {canSearch && paused && <div role="status" className="catalog-discovery-state">
        <p>{messages.discovery.offline}</p>
        <button type="button" disabled={!online} onClick={() => void query.refetch()}>{messages.discovery.retry}</button>
      </div>}
      {canSearch && online && query.isFetching && <p role="status">{messages.discovery.loading}</p>}
      {canSearch && invalidCursor && <div role="alert" className="catalog-discovery-state">
        <p>{messages.discovery.invalidCursor}</p>
        <button type="button" onClick={() => setCursors([])}>{messages.discovery.restart}</button>
      </div>}
      {canSearch && throttled && <div role="status" className="catalog-discovery-state">
        <p>{messages.discovery.throttled(retryAfter ?? 1)}</p>
        <button type="button" disabled={secondsRemaining > 0} onClick={() => void query.refetch()}>
          {secondsRemaining > 0 ? messages.discovery.wait(secondsRemaining) : messages.discovery.retry}
        </button>
      </div>}
      {canSearch && unavailable && <div role="alert" className="catalog-discovery-state">
        <p>{messages.discovery.unavailable}</p>
        <button type="button" onClick={() => void query.refetch()}>{messages.discovery.retry}</button>
      </div>}
      {showResults && query.data && <>
        {query.data.items.length === 0
          ? <p role="status">{messages.discovery.noResults}</p>
          : <>
            <p className="catalog-discovery-as-of">{messages.discovery.showingApplied} {query.data.asOf}</p>
            <ol className="catalog-discovery-results" aria-label={messages.discovery.results}>
              {query.data.items.map(item => <DiscoveryCard key={item.variants[0]?.id ?? item.id} item={item}
                openingDisabled={openingDisabled} onOpenProduct={onOpenProduct} onOpenVariant={onOpenVariant} />)}
            </ol>
            <nav className="catalog-discovery-pagination" aria-label={messages.discovery.pagination}>
              <button type="button" disabled={visibleCursors.length === 0 || query.isFetching}
                onClick={() => setCursors(current => current.slice(0, -1))}>{messages.discovery.previous}</button>
              <span>{messages.discovery.page} {visibleCursors.length + 1}</span>
              <button type="button" disabled={!query.data.nextCursor || query.isFetching}
                onClick={() => query.data?.nextCursor && setCursors(current => [...current, query.data!.nextCursor!])}>
                {messages.discovery.next}
              </button>
            </nav>
          </>}
      </>}
    </section>
  )
}

function DiscoveryCard({ item, openingDisabled, onOpenProduct, onOpenVariant }: {
  item: ProductDiscoveryItem
  openingDisabled?: boolean
  onOpenProduct?: (productId: string, trigger: HTMLElement) => void
  onOpenVariant?: (variantId: string, trigger: HTMLElement) => void
}) {
  const variant = item.variants[0]
  return <li className="catalog-discovery-card">
    <div className="catalog-discovery-card-heading">
      <div>
        {(['en', 'ur'] as const).map(locale => {
          const name = item.names[locale]
          return name === undefined ? null : <p key={locale} lang={locale} dir={locale === 'ur' ? 'rtl' : 'ltr'}>{name}</p>
        })}
      </div>
      <span className="catalog-discovery-match">{messages.discovery.matchType[item.matchType]}</span>
    </div>
    <dl className="catalog-discovery-identifiers">
      <dt>{messages.discovery.productSku}</dt><dd><bdi dir="ltr"><code>{item.sku}</code></bdi></dd>
      <dt>{messages.discovery.productId}</dt><dd><bdi dir="ltr"><code>{item.id}</code></bdi></dd>
      <dt>{messages.discovery.status}</dt><dd>{item.status} · {messages.discovery.advisoryShort}</dd>
      <dt>{messages.discovery.category}</dt><dd><bdi dir="ltr"><code>{item.categoryId}</code></bdi></dd>
      {item.manufacturerId && <><dt>{messages.discovery.manufacturer}</dt><dd><bdi dir="ltr"><code>{item.manufacturerId}</code></bdi></dd></>}
      {item.brandId && <><dt>{messages.discovery.brand}</dt><dd><bdi dir="ltr"><code>{item.brandId}</code></bdi></dd></>}
      {variant ? <>
        <dt>{messages.discovery.variantSku}</dt><dd><bdi dir="ltr"><code>{variant.sku}</code></bdi></dd>
        <dt>{messages.discovery.variantId}</dt><dd><bdi dir="ltr"><code>{variant.id}</code></bdi></dd>
        <dt>{messages.discovery.attributes}</dt><dd>{Object.entries(variant.attributes).map(([key, value]) =>
          <span key={key}>{key}: <bdi dir="ltr">{value}</bdi> </span>)}</dd>
        <dt>{messages.discovery.baseUnit}</dt><dd><bdi dir="ltr"><code>{variant.baseUnitId}</code></bdi></dd>
      </> : <><dt>{messages.discovery.variant}</dt><dd>{messages.discovery.noVariant}</dd></>}
    </dl>
    <div className="catalog-discovery-card-actions">
      {onOpenProduct && <button type="button" disabled={openingDisabled}
        onClick={event => onOpenProduct(item.id, event.currentTarget)}>{messages.discovery.openProduct}</button>}
      {variant && onOpenVariant && <button type="button" disabled={openingDisabled}
        onClick={event => onOpenVariant(variant.id, event.currentTarget)}>
        {messages.discovery.openVariant}
      </button>}
    </div>
  </li>
}
