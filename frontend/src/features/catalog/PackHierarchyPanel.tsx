import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useFieldArray, useForm } from 'react-hook-form'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { CatalogApiError, catalogApi } from '../../api/catalog'
import { packText as text } from '../../locales/en/packHierarchy'
import { useCatalogCommands } from './useCatalogCommands'

const schema = z.object({ edges: z.array(z.object({ parentUnitId: z.uuid(text.required), childUnitId: z.uuid(text.required),
  childCount: z.string().regex(/^[0-9]{1,14}$/, text.required).refine(value => /[1-9]/.test(value), text.required) })).max(50),
  reason: z.string().trim().min(1, text.reasonRequired).max(500, text.reasonRequired) })
type Input = z.infer<typeof schema>

export function PackHierarchyPanel({ variantId, productId, context, verified, canManage, commands, onDirtyChange }: {
  variantId: string; productId: string; context: BrowserContext; verified: boolean; canManage: boolean;
  commands: ReturnType<typeof useCatalogCommands>; onDirtyChange: (dirty: boolean) => void
}) {
  const client = useQueryClient()
  const [opened, setOpened] = useState(false)
  const [baseline, setBaseline] = useState<string | null>(null)
  const [accepted, setAccepted] = useState(false)
  const [online, setOnline] = useState(() => navigator.onLine)
  const scope = [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch]
  const scopeKey = JSON.stringify([...scope, variantId, productId])
  const currentScope = useRef(scopeKey); currentScope.current = scopeKey
  const mounted = useRef(true)
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const query = useQuery({ queryKey: ['catalog', ...scope, 'pack-hierarchy', variantId], queryFn: async ({ signal }) => {
    const result = await catalogApi.packHierarchy(variantId, context, signal)
    if (result.data.productId !== productId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
    return result
  }, enabled: opened && verified && online, retry: false, gcTime: 0 })
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { edges: [], reason: '' } })
  const rows = useFieldArray({ control: form.control, name: 'edges' })
  useEffect(() => { onDirtyChange(form.formState.isDirty) }, [form.formState.isDirty, onDirtyChange])
  useEffect(() => () => onDirtyChange(false), [onDirtyChange])
  useEffect(() => {
    if (baseline !== null || !verified || !query.isSuccess || query.isFetching) return
    setBaseline(query.data.etag); form.reset({ edges: query.data.data.edges, reason: '' })
  }, [baseline, form, query.data, query.isFetching, query.isSuccess, verified])
  const ready = verified && online && query.isSuccess && !query.isFetching
  const busy = commands.busy || commands.pending != null
  const assertScope = () => { if (!mounted.current || currentScope.current !== scopeKey) throw new Error('Catalog editor scope changed') }
  const reload = async () => {
    assertScope(); const fresh = await query.refetch({ throwOnError: true }); assertScope()
    if (fresh.data) { setBaseline(fresh.data.etag); form.reset({ edges: fresh.data.data.edges, reason: '' }) }
  }
  const unitLabel = (id: string) => query.data?.data.units.find(unit => unit.unitId === id)?.code ?? id
  return <section className="catalog-subpanel" aria-labelledby="pack-hierarchy-title">
    <h3 id="pack-hierarchy-title">{text.title}</h3><p>{text.notice}</p>
    <button type="button" disabled={!verified || !online || query.isFetching || busy} onClick={() => {
      if (!opened) setOpened(true)
      else if (!form.formState.isDirty || window.confirm(text.reloadConfirm)) void reload().catch(() => undefined)
    }}>{opened ? text.reload : text.open}</button>
    {opened && verified && online && query.isFetching && <p role="status">{text.loading}</p>}
    {opened && verified && online && query.isError && <p role="alert">{text.unavailable}</p>}
    {accepted && <p role="status">{text.accepted}</p>}
    {ready && <><h4>{text.units}</h4><ul>{query.data.data.units.map(unit => <li key={unit.unitId}>
      <bdi>{unit.code}</bdi> · {unit.baseFactor}{!unit.active && ` · ${text.inactive}`}{unit.historicalUsed && ` · ${text.historical}`}
    </li>)}</ul></>}
    {ready && !canManage && (query.data.data.edges.length === 0 ? <p>{text.empty}</p> : <ul>
      {query.data.data.edges.map(edge => <li key={`${edge.parentUnitId}:${edge.childUnitId}`}>
        <bdi>{unitLabel(edge.parentUnitId)}</bdi> → {edge.childCount} × <bdi>{unitLabel(edge.childUnitId)}</bdi>
      </li>)}
    </ul>)}
    {canManage && baseline && opened && verified && online && !query.isError && <form onSubmit={form.handleSubmit(input => {
      if (!ready || busy) return
      setAccepted(false)
      commands.submit(catalogApi.setPackHierarchyCommand(variantId, input, baseline), catalogApi.mutationSchema, text.save, async () => {
        assertScope(); setAccepted(true); await reload(); assertScope()
        await client.invalidateQueries({ queryKey: ['catalog', ...scope, 'product', productId] }, { throwOnError: true }); assertScope()
        await client.invalidateQueries({ queryKey: ['catalog', ...scope, 'product-history', productId] }, { throwOnError: true })
      })
    })}>
      <p>{text.reviewed} <bdi dir="ltr">{baseline}</bdi></p>
      <fieldset disabled={!ready || busy}>
        {rows.fields.map((row, index) => <div key={row.id}>
          {(['parentUnitId', 'childUnitId'] as const).map(field => <label key={field}>{field === 'parentUnitId' ? text.parent : text.child} {index + 1}
            <select {...form.register(`edges.${index}.${field}`)} aria-invalid={!!form.formState.errors.edges?.[index]?.[field]}>
              <option value="">{text.choose}</option>{query.data?.data.units.map(unit => <option key={unit.unitId} value={unit.unitId} disabled={!unit.active}>{unit.code} · {unit.unitId}</option>)}
            </select>
          </label>)}
          <label>{text.count} {index + 1}<input {...form.register(`edges.${index}.childCount`)} maxLength={14} inputMode="numeric" aria-invalid={!!form.formState.errors.edges?.[index]?.childCount} /></label>
          {form.formState.errors.edges?.[index] && <p role="alert">{text.required}</p>}
          <button type="button" onClick={() => rows.remove(index)}>{text.remove} {index + 1}</button>
        </div>)}
        <button type="button" disabled={rows.fields.length >= 50} onClick={() => rows.append({ parentUnitId: '', childUnitId: '', childCount: '' })}>{text.add}</button>
        <label>{text.reason}<input {...form.register('reason')} maxLength={500} aria-invalid={!!form.formState.errors.reason} /></label>
        {form.formState.errors.reason && <p role="alert">{form.formState.errors.reason.message}</p>}
        <button>{text.save}</button>
      </fieldset>
    </form>}
  </section>
}
