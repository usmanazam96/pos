import { useQuery } from '@tanstack/react-query'
import { KeyboardEvent, useRef, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { CatalogApiError, Master, MasterKind, catalogApi } from '../../api/catalog'
import { catalogMessages as messages } from '../../locales/en/catalog'

const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

export interface MasterReferencePickerProps {
  context: BrowserContext
  canRead: boolean
  kind: MasterKind
  value: string
  onSelect: (id: string) => void
  disabled: boolean
  idPrefix: string
  label: string
  resetToken: string
  manufacturerId?: string
}

export function MasterReferencePicker({ context, canRead, kind, value, onSelect, disabled, idPrefix, label, resetToken, manufacturerId }: MasterReferencePickerProps) {
  const [expanded, setExpanded] = useState(false)
  const trigger = useRef<HTMLButtonElement>(null)
  const panelId = `${idPrefix}-reference-panel`
  const scopeKey = JSON.stringify([context.userId, context.businessId ?? null, context.activeBranchId ?? null,
    context.authorizationEpoch, resetToken, kind === 'brands' ? manufacturerId?.trim().toLowerCase() : undefined])

  function closePanel() {
    setExpanded(false)
    trigger.current?.focus()
  }

  function select(id: string) {
    onSelect(id)
    closePanel()
  }

  return (
    <div className="catalog-reference-picker">
      <button ref={trigger} type="button" aria-expanded={expanded} aria-controls={panelId}
        aria-describedby={expanded ? `${panelId}-description` : undefined}
        onClick={() => expanded ? closePanel() : setExpanded(true)}>
        {expanded ? messages.referencePicker.close : messages.referencePicker.open(label)}
      </button>
      <div id={panelId} className="catalog-reference-panel" hidden={!expanded}>
        {expanded && (canRead
          ? <ReferencePickerPanel key={scopeKey} context={context} kind={kind} value={value} onSelect={select}
            disabled={disabled} idPrefix={idPrefix} label={label} manufacturerId={manufacturerId} />
          : <p id={`${panelId}-description`} role="status">{messages.referencePicker.noRead}</p>)}
      </div>
    </div>
  )
}

interface ReferencePickerPanelProps {
  context: BrowserContext
  kind: MasterKind
  value: string
  onSelect: (id: string) => void
  disabled: boolean
  idPrefix: string
  label: string
  manufacturerId?: string
}

function ReferencePickerPanel({ context, kind, value, onSelect, disabled, idPrefix, label, manufacturerId }: ReferencePickerPanelProps) {
  const [searchDraft, setSearchDraft] = useState('')
  const [search, setSearch] = useState('')
  const [categoryPath, setCategoryPath] = useState<string[]>([])
  const [cursors, setCursors] = useState<string[]>([])
  const cursor = cursors.at(-1)
  const parentId = kind === 'categories' ? categoryPath.at(-1) : undefined
  const scope = [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch]
  const selectedId = uuidPattern.test(value.trim()) ? value.trim() : ''
  const compatible = kind === 'brands' && manufacturerId !== undefined
  const manufacturer = manufacturerId?.trim().toLowerCase() || null
  const validManufacturer = !compatible || manufacturer === null || uuidPattern.test(manufacturer)
  const list = useQuery({
    queryKey: ['catalog', ...scope, 'masters', kind, {
      purpose: 'reference-picker', q: search, active: true, parentId: parentId ?? null, limit: 50, cursor: cursor ?? null,
      compatible, manufacturer,
    }],
    queryFn: ({ signal }) => compatible ? catalogApi.compatibleBrands(manufacturer, context, {
      q: search || undefined, active: true, limit: 50, cursor,
    }, signal) : catalogApi.listMasters(kind, context, {
      q: search || undefined, active: true, parentId, limit: 50, cursor,
    }, signal),
    enabled: validManufacturer,
    retry: false,
    gcTime: 0,
  })
  const detail = useQuery({
    queryKey: ['catalog', ...scope, 'master', kind, selectedId],
    queryFn: ({ signal }) => catalogApi.getMaster(kind, selectedId, context, signal),
    enabled: selectedId.length > 0,
    retry: false,
    gcTime: 0,
  })
  const panelId = `${idPrefix}-reference-panel`
  const listStatusId = `${idPrefix}-reference-list-status`
  const detailStatusId = `${idPrefix}-reference-detail-status`
  const verifiedList = validManufacturer && list.data && !list.isFetching && !list.isError && list.fetchStatus !== 'paused'
    ? list.data : undefined
  const verifiedDetail = detail.data?.data.id === selectedId && !detail.isFetching && !detail.isError
    && detail.fetchStatus !== 'paused' ? detail.data.data : undefined
  const invalidCursor = list.error instanceof CatalogApiError && list.error.code === 'INVALID_CURSOR'

  function applySearch() {
    setSearch(searchDraft.slice(0, 128).trim())
    setCursors([])
  }

  function handleSearchKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter') {
      event.preventDefault()
      applySearch()
    }
  }

  function changeCategoryLevel(path: string[]) {
    setCategoryPath(path)
    setSearchDraft('')
    setSearch('')
    setCursors([])
  }

  return (
    <section className="catalog-reference-content" aria-labelledby={`${idPrefix}-reference-title`}>
      <h3 id={`${idPrefix}-reference-title`}>{messages.referencePicker.title(label)}</h3>
      <p id={`${panelId}-description`}>{messages.referencePicker.searchGuidance[kind]}</p>
      <p>{messages.referencePicker.current}: <bdi dir="ltr"><code>{value || messages.referencePicker.none}</code></bdi></p>
      {kind === 'brands' && <p>{messages.referencePicker.brandAssociation}</p>}
      {compatible && <p>{manufacturer === null ? messages.referencePicker.unlinkedBrands : messages.referencePicker.compatibleBrands}</p>}
      {!validManufacturer && <p role="alert">{messages.referencePicker.invalidManufacturer}</p>}
      {kind === 'categories' && <>
        <nav className="catalog-reference-breadcrumbs" aria-label={messages.referencePicker.categoryHierarchy}>
          <button type="button" aria-current={categoryPath.length === 0 ? 'location' : undefined}
            onClick={() => changeCategoryLevel([])}>{messages.referencePicker.rootCategories}</button>
          {categoryPath.map((id, index) => <button type="button" key={`${id}-${index}`}
            aria-current={index === categoryPath.length - 1 ? 'location' : undefined}
            onClick={() => changeCategoryLevel(categoryPath.slice(0, index + 1))}>
            {messages.referencePicker.childrenOf} <bdi dir="ltr"><code>{id}</code></bdi>
          </button>)}
        </nav>
      </>}
      <div className="catalog-reference-search">
        <label htmlFor={`${idPrefix}-reference-search`}>{messages.referencePicker.search}</label>
        <input id={`${idPrefix}-reference-search`} value={searchDraft} maxLength={128}
          aria-describedby={`${idPrefix}-reference-search-hint`} onKeyDown={handleSearchKeyDown}
          onChange={event => setSearchDraft(event.target.value)} />
        <p id={`${idPrefix}-reference-search-hint`}>{messages.referencePicker.searchLimit}</p>
        <button type="button" onClick={applySearch}>{messages.referencePicker.searchAction}</button>
      </div>
      {list.fetchStatus === 'paused' && <p id={listStatusId} role="status">{messages.referencePicker.offline}</p>}
      {validManufacturer && list.isPending && list.fetchStatus !== 'paused' && <p id={listStatusId} role="status">{messages.referencePicker.loading}</p>}
      {verifiedList && verifiedList.items.length === 0 && <p id={listStatusId} role="status">{messages.referencePicker.empty}</p>}
      {list.isError && list.fetchStatus !== 'paused' && <div id={listStatusId} className="catalog-reference-error" role="alert">
        <p>{messages.referencePicker.failed}</p>
        {invalidCursor && <button type="button" onClick={() => setCursors([])}>{messages.referencePicker.restart}</button>}
        <button type="button" onClick={() => void list.refetch()}>{messages.referencePicker.retry}</button>
      </div>}
      {verifiedList && verifiedList.items.length > 0 && <ul className="catalog-reference-results" aria-label={messages.referencePicker.results}>
        {verifiedList.items.map(master => <li key={master.id}>
          <div className="catalog-reference-result-details">
            <strong>{primaryLabel(master, kind)}</strong>
            {master.kind === 'MANUFACTURER' && master.code && <span>{messages.referencePicker.code}: <bdi dir="ltr"><code>{master.code}</code></bdi></span>}
            {Object.entries(master.names).map(([locale, name]) => <span key={locale}>{locale}: {name}</span>)}
            {master.kind === 'BRAND' && master.manufacturerId && <span>{messages.referencePicker.manufacturerAssociation}: <ReferenceId id={master.manufacturerId} /></span>}
            {master.kind === 'CATEGORY' && master.pathIds.length > 0 && <span>{messages.referencePicker.categoryPath}: <ReferenceIds ids={master.pathIds} /></span>}
            {master.kind === 'UNIT' && <UnitDetails master={master} />}
            <span>{master.active ? messages.referencePicker.active : messages.referencePicker.inactive} · v{master.version}</span>
            <ReferenceId id={master.id} />
          </div>
          <div className="catalog-reference-result-actions">
            <button type="button" disabled={disabled} onClick={() => onSelect(master.id)}>{messages.referencePicker.select}</button>
            {kind === 'categories' && <button type="button" onClick={() => changeCategoryLevel([...categoryPath, master.id])}>
              {messages.referencePicker.browseChildren}
            </button>}
          </div>
        </li>)}
      </ul>}
      {verifiedList && <div className="catalog-pagination" aria-label={messages.referencePicker.pagination}>
        <button type="button" disabled={cursors.length === 0 || list.isFetching}
          onClick={() => setCursors(current => current.slice(0, -1))}>{messages.referencePicker.previous}</button>
        <span>{messages.referencePicker.page} {cursors.length + 1} · {verifiedList.asOf}</span>
        <button type="button" disabled={!verifiedList.nextCursor || list.isFetching}
          onClick={() => verifiedList.nextCursor && setCursors(current => [...current, verifiedList.nextCursor!])}>
          {messages.referencePicker.next}
        </button>
      </div>}
      <section className="catalog-reference-selected" aria-labelledby={`${idPrefix}-selected-title`}>
        <h4 id={`${idPrefix}-selected-title`}>{messages.referencePicker.selectedDetail}</h4>
        {!selectedId && <p id={detailStatusId} role="status">{messages.referencePicker.noSelection}</p>}
        {selectedId && detail.fetchStatus === 'paused' && <p id={detailStatusId} role="status">{messages.referencePicker.offline} {messages.referencePicker.idRetained}</p>}
        {selectedId && detail.isPending && detail.fetchStatus !== 'paused' && <p id={detailStatusId} role="status">{messages.referencePicker.loadingDetail}</p>}
        {selectedId && detail.isError && detail.fetchStatus !== 'paused' && <div id={detailStatusId} className="catalog-reference-error" role="alert">
          <p>{messages.referencePicker.unavailable} {messages.referencePicker.idRetained}</p>
          <button type="button" onClick={() => void detail.refetch()}>{messages.referencePicker.retry}</button>
        </div>}
        {verifiedDetail && <MasterDetails master={verifiedDetail} kind={kind} />}
        {compatible && verifiedDetail?.manufacturerId && verifiedDetail.manufacturerId.toLowerCase() !== manufacturer
          && <p role="alert">{messages.referencePicker.brandMismatch}</p>}
      </section>
    </section>
  )
}

function primaryLabel(master: Master, kind: MasterKind) {
  if (kind === 'units') return master.code ?? master.id
  const preferredNames = kind === 'manufacturers'
    ? ['display', 'displayName', 'legal', 'legalName', 'en', 'ur']
    : ['display', 'en', 'ur']
  for (const key of preferredNames) {
    if (master.names[key]) return master.names[key]
  }
  return master.code ?? Object.values(master.names)[0] ?? master.id
}

function ReferenceId({ id }: { id: string }) {
  return <bdi dir="ltr"><code>{id}</code></bdi>
}

function ReferenceIds({ ids }: { ids: string[] }) {
  return <span className="catalog-reference-identifiers">{ids.map(id => <ReferenceId key={id} id={id} />)}</span>
}

function UnitDetails({ master }: { master: Master }) {
  return <span className="catalog-reference-unit-details">
    {master.dimension && <span>{messages.referencePicker.dimension}: {master.dimension}</span>}
    {master.precision !== null && <span>{messages.referencePicker.precision}: {master.precision}</span>}
    {master.fractionalAllowed !== null && <span>{messages.referencePicker.fractional}: {master.fractionalAllowed ? messages.referencePicker.allowed : messages.referencePicker.notAllowed}</span>}
  </span>
}

function MasterDetails({ master, kind }: { master: Master; kind: MasterKind }) {
  return <dl className="catalog-definition-list catalog-reference-definition-list">
    <dt>{messages.referencePicker.identifier}</dt><dd><ReferenceId id={master.id} /></dd>
    <dt>{messages.referencePicker.name}</dt><dd>{Object.entries(master.names).length > 0
      ? Object.entries(master.names).map(([locale, name]) => <span key={locale}>{locale}: {name}</span>)
      : <span>{primaryLabel(master, kind)}</span>}</dd>
    {kind === 'manufacturers' && master.code && <><dt>{messages.referencePicker.code}</dt><dd><ReferenceId id={master.code} /></dd></>}
    {kind === 'brands' && master.manufacturerId && <><dt>{messages.referencePicker.manufacturerAssociation}</dt><dd><ReferenceId id={master.manufacturerId} /></dd></>}
    {kind === 'categories' && <>
      {master.parentId && <><dt>{messages.referencePicker.parentCategory}</dt><dd><ReferenceId id={master.parentId} /></dd></>}
      {master.pathIds.length > 0 && <><dt>{messages.referencePicker.categoryPath}</dt><dd><ReferenceIds ids={master.pathIds} /></dd></>}
    </>}
    {kind === 'units' && <>
      {master.code && <><dt>{messages.referencePicker.code}</dt><dd><ReferenceId id={master.code} /></dd></>}
      {master.dimension && <><dt>{messages.referencePicker.dimension}</dt><dd>{master.dimension}</dd></>}
      {master.precision !== null && <><dt>{messages.referencePicker.precision}</dt><dd>{master.precision}</dd></>}
      {master.fractionalAllowed !== null && <><dt>{messages.referencePicker.fractional}</dt>
        <dd>{master.fractionalAllowed ? messages.referencePicker.allowed : messages.referencePicker.notAllowed}</dd></>}
    </>}
    <dt>{messages.referencePicker.status}</dt><dd>{master.active ? messages.referencePicker.active : messages.referencePicker.inactive}</dd>
  </dl>
}
