import { useQuery, useQueryClient } from '@tanstack/react-query'
import { FormEvent, useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { CatalogMutation, CategoryReplacement, MasterKind, catalogApi } from '../../api/catalog'
import { catalogMessages as messages } from '../../locales/en/catalog'
import { CategoryEditForm } from './CategoryEditForm'
import { MasterHistory } from './MasterHistory'
import { MasterStatusForm } from './MasterStatusForm'
import { MasterNameForm } from './MasterNameForm'
import { masterNameText } from '../../locales/en/masterNames'
import { masterStatusText } from '../../locales/en/masterStatus'
import { useCatalogCommands } from './useCatalogCommands'

const masterKinds: { value: MasterKind; label: string }[] = [
  { value: 'manufacturers', label: 'Manufacturers' },
  { value: 'brands', label: 'Brands' },
  { value: 'categories', label: 'Categories' },
  { value: 'units', label: 'Units' },
]
const baseFormSchema = z.object({
  code: z.string().trim().max(64).optional(), legalName: z.string().trim().max(200).optional(), displayName: z.string().trim().max(200).optional(),
  name: z.string().trim().max(200).optional(), manufacturerId: z.string().optional(), parentId: z.string().optional(),
  dimension: z.enum(['COUNT', 'MASS', 'VOLUME', 'LENGTH']).optional(),
  precision: z.number().int().min(0).max(6).optional(), fractionalAllowed: z.boolean().optional(), active: z.boolean().optional(),
})
type MasterFormValues = z.infer<typeof baseFormSchema>
const idSchema = z.uuid()

function schemaFor(kind: MasterKind) {
  return baseFormSchema.superRefine((value, ctx) => {
    const required = kind === 'manufacturers' ? ['code', 'legalName', 'displayName']
      : kind === 'units' ? ['code', 'dimension', 'precision'] : ['name']
    required.forEach(field => {
      if (value[field as keyof typeof value] === undefined || value[field as keyof typeof value] === '') {
        ctx.addIssue({ code: 'custom', path: [field], message: 'This field is required.' })
      }
    })
    if (kind === 'brands' && value.manufacturerId && !idSchema.safeParse(value.manufacturerId).success) {
      ctx.addIssue({ code: 'custom', path: ['manufacturerId'], message: 'Enter a valid ID.' })
    }
    if (kind === 'brands' && value.name?.trim() === '') {
      ctx.addIssue({ code: 'custom', path: ['name'], message: 'This field is required.' })
    }
    if (kind === 'categories' && value.parentId && !idSchema.safeParse(value.parentId).success) {
      ctx.addIssue({ code: 'custom', path: ['parentId'], message: 'Enter a valid ID.' })
    }
    if (kind === 'categories' && value.name?.trim() === '') {
      ctx.addIssue({ code: 'custom', path: ['name'], message: 'This field is required.' })
    }
  })
}

interface MasterWorkspaceProps {
  context: BrowserContext
  canRead: boolean
  canManage: boolean
  canManageUnits: boolean
  canReadHistory: boolean
  reloadToken: number
  commands: ReturnType<typeof useCatalogCommands>
}

export function MasterWorkspace({ context, canRead: accessCanRead, canManage, canManageUnits, canReadHistory, reloadToken, commands }: MasterWorkspaceProps) {
  const queryClient = useQueryClient()
  const [kind, setKind] = useState<MasterKind>('categories')
  const [searchInput, setSearchInput] = useState('')
  const [search, setSearch] = useState('')
  const [cursors, setCursors] = useState<string[]>([])
  const [categoryPath, setCategoryPath] = useState<string[]>([])
  const [categoryParentInput, setCategoryParentInput] = useState('')
  const [categoryParentError, setCategoryParentError] = useState('')
  const [masterIdInput, setMasterIdInput] = useState('')
  const [masterIdError, setMasterIdError] = useState('')
  const [categoryReloadToken, setCategoryReloadToken] = useState(0)
  const [selectedId, setSelectedId] = useState('')
  const [statusDirty, setStatusDirty] = useState(false)
  const [namesDirty, setNamesDirty] = useState(false)
  const cursor = cursors.at(-1)
  const parentId = kind === 'categories' ? categoryPath.at(-1) : undefined
  const scope = [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch]
  const scopeKey = JSON.stringify(scope)
  const currentScope = useRef(scopeKey)
  currentScope.current = scopeKey
  const mounted = useRef(true)
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  const masters = useQuery({
    queryKey: ['catalog', ...scope, 'masters', kind, search, parentId ?? null, cursor ?? null],
    queryFn: ({ signal }) => catalogApi.listMasters(kind, context, { q: search || undefined, parentId, limit: 50, cursor }, signal),
    enabled: accessCanRead, retry: false, gcTime: 0,
  })
  const detail = useQuery({
    queryKey: ['catalog', ...scope, 'master', kind, selectedId],
    queryFn: ({ signal }) => catalogApi.getMaster(kind, selectedId, context, signal),
    enabled: accessCanRead && selectedId.length > 0, retry: false, gcTime: 0,
  })

  function changeKind(value: MasterKind) {
    if (!canLeaveStatus()) return
    setStatusDirty(false)
    setKind(value)
    setSelectedId('')
    setMasterIdError('')
    setCursors([])
    setCategoryPath([])
    setCategoryParentInput('')
    setCategoryParentError('')
  }
  function searchSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!canLeaveStatus()) return
    setStatusDirty(false)
    setSearch(searchInput.trim())
    setCursors([])
    setSelectedId('')
  }
  function categoryParentSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const parsed = idSchema.safeParse(categoryParentInput.trim())
    if (!parsed.success) {
      setCategoryParentError('Enter a valid category ID.')
      return
    }
    setCategoryParentError('')
    browseCategories([parsed.data])
  }
  function openMaster(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const parsed = idSchema.safeParse(masterIdInput.trim())
    if (!parsed.success) {
      setMasterIdError(messages.masters.validId)
      return
    }
    setMasterIdError('')
    selectMaster(parsed.data)
  }
  function canLeaveStatus() {
    return !(statusDirty || namesDirty) || (!(commands.busy || commands.pending) && window.confirm(namesDirty ? masterNameText.discard : masterStatusText.discard))
  }
  function selectMaster(id: string) {
    if (id === selectedId || !canLeaveStatus()) return
    setStatusDirty(false); setSelectedId(id)
  }
  function browseCategories(path: string[]) {
    if (!canLeaveStatus()) return
    setStatusDirty(false); setCategoryPath(path); setCursors([]); setSelectedId('')
  }
  async function reloadMasterStatus() {
    const id = selectedId; const currentKind = kind
    if (!mounted.current || currentScope.current !== scopeKey) throw new Error('Catalog scope changed')
    await queryClient.invalidateQueries({ queryKey: ['catalog', ...scope], refetchType: 'active' })
    if (!mounted.current || currentScope.current !== scopeKey) throw new Error('Catalog scope changed')
    return queryClient.fetchQuery({ queryKey: ['catalog', ...scope, 'master', currentKind, id],
      queryFn: ({ signal }) => catalogApi.getMaster(currentKind, id, context, signal), staleTime: Infinity })
  }
  function create(values: MasterFormValues) {
    if (!canLeaveStatus()) return
    let body: unknown
    if (kind === 'manufacturers') body = { code: values.code, legalName: values.legalName, displayName: values.displayName, active: values.active ?? true }
    else if (kind === 'brands') body = { name: values.name, manufacturerId: values.manufacturerId || null }
    else if (kind === 'categories') body = { name: values.name, parentId: values.parentId || null }
    else body = { code: values.code, dimension: values.dimension, precision: values.precision, fractionalAllowed: values.fractionalAllowed ?? false }
    const command = catalogApi.createMasterCommand(kind, body)
    commands.submit(command, catalogApi.mutationSchema, `Create ${kind}`, async result => {
      const created = result as CatalogMutation
      setSelectedId(created.id)
      await queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'masters', kind] })
    })
  }

  function updateCategory(value: CategoryReplacement, etag: string) {
    const id = selectedId
    const command = catalogApi.updateCategoryCommand(id, value, etag)
    commands.submit(command, catalogApi.mutationSchema, `Update category ${id}`, async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'masters', 'categories'] }),
        queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'master', 'categories', id] }),
        queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'master-history', 'categories', id] }),
      ])
      setCategoryReloadToken(token => token + 1)
    })
  }

  return (
    <section className="catalog-panel" aria-labelledby="masters-title">
      <h2 id="masters-title">{messages.masters.title}</h2>
      <p>{messages.masters.description}</p>
      {!accessCanRead && <p role="alert">{messages.noRead}</p>}
      <div className="catalog-filter-row">
        <label htmlFor="master-kind">Master type</label>
        <select id="master-kind" value={kind} onChange={event => changeKind(event.target.value as MasterKind)}>
          {masterKinds.map(item => <option key={item.value} value={item.value}>{item.label}</option>)}
        </select>
        <form onSubmit={searchSubmit} className="catalog-search-form">
          <label htmlFor="master-search">Search display name</label>
          <input id="master-search" value={searchInput} maxLength={128} onChange={event => setSearchInput(event.target.value)} />
          <button type="submit" disabled={!accessCanRead}>Search</button>
        </form>
      </div>
      <form className="catalog-inline-form" onSubmit={openMaster}>
        <label htmlFor="master-id-input">{messages.masters.openById}</label>
        <input id="master-id-input" value={masterIdInput} onChange={event => setMasterIdInput(event.target.value)} placeholder="UUID" />
        <button type="submit" disabled={!accessCanRead}>{messages.masters.open}</button>
        {masterIdError && <p className="field-error" role="alert">{masterIdError}</p>}
      </form>
      {kind === 'categories' && (
        <div className="category-hierarchy">
          <nav className="category-breadcrumbs" aria-label="Category hierarchy">
            <button type="button" onClick={() => browseCategories([])}>Root categories</button>
            {categoryPath.map((id, index) => <button type="button" key={`${id}-${index}`}
              aria-current={index === categoryPath.length - 1 ? 'location' : undefined}
              onClick={() => browseCategories(categoryPath.slice(0, index + 1))}>
              Children of {id}
            </button>)}
          </nav>
          <form className="catalog-inline-form" onSubmit={categoryParentSubmit}>
            <label htmlFor="category-parent-filter">Open children by parent ID</label>
            <input id="category-parent-filter" value={categoryParentInput}
              onChange={event => setCategoryParentInput(event.target.value)} placeholder="UUID" />
            <button type="submit" disabled={!accessCanRead}>Open category children</button>
            {categoryParentError && <p className="field-error" role="alert">{categoryParentError}</p>}
          </form>
        </div>
      )}
      <div className="catalog-split">
        <section aria-label={messages.masters.results}>
          {accessCanRead && masters.isPending && <p role="status">Loading one bounded page…</p>}
          {masters.isError && <p role="alert">Master data could not be loaded. The server remains authoritative.</p>}
          {masters.data && masters.data.items.length === 0 && <p>{messages.masters.empty}</p>}
          {masters.data && masters.data.items.length > 0 && <ul className="catalog-list">
            {masters.data.items.map(master => (
              <li key={master.id}>
                <button type="button" className="catalog-list-item" onClick={() => selectMaster(master.id)}>
                  <strong>{master.names.display ?? master.names.en ?? master.code ?? master.id}</strong>
                  <span>{master.active ? 'Active' : 'Inactive'} · v{master.version}</span>
                  <code>{master.id}</code>
                </button>
                {kind === 'categories' && <button type="button" className="category-children-button"
                  onClick={() => browseCategories([...categoryPath, master.id])}>
                  Browse child categories
                </button>}
              </li>
            ))}
          </ul>}
          {masters.data && <div className="catalog-pagination">
            <button type="button" disabled={cursors.length === 0 || masters.isFetching}
              onClick={() => setCursors(value => value.slice(0, -1))}>{messages.masters.previous}</button>
            <span>Page {cursors.length + 1} · snapshot {masters.data.asOf}</span>
            <button type="button" disabled={!masters.data.nextCursor || masters.isFetching}
              onClick={() => masters.data?.nextCursor && setCursors(value => [...value, masters.data!.nextCursor!])}>{messages.masters.next}</button>
          </div>}
        </section>
        <section className="catalog-detail" aria-labelledby="master-detail-title">
          <h3 id="master-detail-title">{messages.masters.detail}</h3>
          {!selectedId && <p>Select a master to load its server detail.</p>}
          {detail.isFetching && <p role="status">Loading master detail…</p>}
          {detail.isError && <p role="alert">Master detail could not be verified.</p>}
          {detail.data && <>
            <dl className="catalog-definition-list">
              <dt>ID</dt><dd><code>{detail.data.data.id}</code></dd>
              <dt>Names</dt><dd>{Object.entries(detail.data.data.names).map(([locale, name]) => <span key={locale}>{locale}: {name} </span>)}</dd>
              <dt>{messages.masters.active}</dt><dd>{detail.data.data.active ? messages.masters.active : messages.masters.inactive}</dd>
              <dt>Revision</dt><dd>{detail.data.data.version} (ETag {detail.data.etag})</dd>
              {detail.data.data.code && <><dt>Code</dt><dd>{detail.data.data.code}</dd></>}
              {detail.data.data.parentId && <><dt>{messages.masters.parentCategory}</dt><dd><code>{detail.data.data.parentId}</code></dd></>}
              {detail.data.data.pathIds.length > 0 && <><dt>{messages.masters.categoryPath}</dt><dd>{detail.data.data.pathIds.map(id => <code key={id}>{id} </code>)}</dd></>}
              {detail.data.data.manufacturerId && <><dt>{messages.masters.manufacturer}</dt><dd><code>{detail.data.data.manufacturerId}</code></dd></>}
              {detail.data.data.dimension && <><dt>Dimension</dt><dd>{detail.data.data.dimension}</dd></>}
              {detail.data.data.precision !== null && <><dt>{messages.masters.precision}</dt><dd>{detail.data.data.precision}</dd></>}
              {detail.data.data.fractionalAllowed !== null && <><dt>{messages.masters.fractionalQuantities}</dt>
                <dd>{detail.data.data.fractionalAllowed ? messages.masters.allowed : messages.masters.notAllowed}</dd></>}
            </dl>
            {accessCanRead && canManage && (kind !== 'units' || canManageUnits) && <MasterStatusForm
              key={`status:${scope.join(':')}:${kind}:${detail.data.data.id}`} master={detail.data.data} etag={detail.data.etag}
              kind={kind} disabled={detail.isFetching || detail.isError || !navigator.onLine}
              reloadToken={reloadToken} commands={commands} reload={reloadMasterStatus} onDirtyChange={setStatusDirty} />}
            {kind === 'categories' && canManage && <CategoryEditForm key={detail.data.data.id}
              master={detail.data.data} etag={detail.data.etag} reloadToken={reloadToken + categoryReloadToken}
              disabled={commands.busy || commands.pending != null} onSubmit={updateCategory} />}
            {accessCanRead && canManage && (kind === 'manufacturers' || kind === 'brands' || (kind === 'units' && canManageUnits)) && <MasterNameForm
              key={`names:${scope.join(':')}:${kind}:${detail.data.data.id}`} master={detail.data.data} etag={detail.data.etag}
              disabled={detail.isFetching || detail.isError || !navigator.onLine} reloadToken={reloadToken}
              commands={commands} reload={reloadMasterStatus} onDirtyChange={setNamesDirty} />}
            <MasterHistory key={`${kind}-${detail.data.data.id}`} kind={kind} masterId={detail.data.data.id}
              context={context} canReadHistory={canReadHistory} />
          </>}
        </section>
      </div>
      {canManage && (kind !== 'units' || canManageUnits) && (
        <MasterCreateForm key={kind} kind={kind} disabled={commands.busy || commands.pending != null} onSubmit={create} />
      )}
    </section>
  )
}

function MasterCreateForm({ kind, disabled, onSubmit }: { kind: MasterKind; disabled: boolean; onSubmit: (values: MasterFormValues) => void }) {
  const schema = schemaFor(kind)
  const { register, handleSubmit, formState: { errors, isSubmitting } } = useForm<MasterFormValues>({
    resolver: zodResolver(schema), defaultValues: { active: true, fractionalAllowed: false },
  })
  return (
    <form className="catalog-form" onSubmit={handleSubmit(onSubmit)}>
      <h3>{messages.masters.create}: {masterKinds.find(item => item.value === kind)?.label}</h3>
      {kind === 'manufacturers' && <>
        <label htmlFor="manufacturer-code">Code</label><input id="manufacturer-code" {...register('code')} maxLength={64} />
        <FieldError message={errors.code?.message} />
        <label htmlFor="manufacturer-legal">Legal name</label><input id="manufacturer-legal" {...register('legalName')} maxLength={200} />
        <FieldError message={errors.legalName?.message} />
        <label htmlFor="manufacturer-display">Display name</label><input id="manufacturer-display" {...register('displayName')} maxLength={200} />
        <FieldError message={errors.displayName?.message} />
        <label className="catalog-checkbox"><input type="checkbox" {...register('active')} /> Active</label>
      </>}
      {kind === 'brands' && <>
        <label htmlFor="brand-name">Brand name</label><input id="brand-name" {...register('name')} maxLength={200} />
        <FieldError message={errors.name?.message} />
        <label htmlFor="brand-manufacturer">Manufacturer ID (optional)</label><input id="brand-manufacturer" {...register('manufacturerId')} />
        <FieldError message={errors.manufacturerId?.message} />
      </>}
      {kind === 'categories' && <>
        <label htmlFor="category-name">Category name</label><input id="category-name" {...register('name')} maxLength={200} />
        <FieldError message={errors.name?.message} />
        <label htmlFor="category-parent">Parent category ID (optional)</label><input id="category-parent" {...register('parentId')} />
        <FieldError message={errors.parentId?.message} />
      </>}
      {kind === 'units' && <>
        <label htmlFor="unit-code">Unit code</label><input id="unit-code" {...register('code')} maxLength={64} />
        <FieldError message={errors.code?.message} />
        <label htmlFor="unit-dimension">Dimension</label>
        <select id="unit-dimension" defaultValue="" {...register('dimension')}>
          <option value="" disabled>Select dimension</option><option value="COUNT">Count</option><option value="MASS">Mass</option>
          <option value="VOLUME">Volume</option><option value="LENGTH">Length</option>
        </select>
        <FieldError message={errors.dimension?.message} />
        <label htmlFor="unit-precision">Decimal precision</label><input id="unit-precision" type="number" min="0" max="6" {...register('precision', { valueAsNumber: true })} />
        <FieldError message={errors.precision?.message} />
        <label className="catalog-checkbox"><input type="checkbox" {...register('fractionalAllowed')} /> Fractional quantities allowed</label>
      </>}
      <button type="submit" disabled={disabled || isSubmitting}>Create master</button>
    </form>
  )
}

function FieldError({ message }: { message?: string }) {
  return message ? <p className="field-error" role="alert">{message}</p> : null
}
