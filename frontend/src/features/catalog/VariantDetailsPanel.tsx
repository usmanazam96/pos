import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { CatalogApiError, catalogApi } from '../../api/catalog'
import { variantDetailText as text } from '../../locales/en/variantDetails'
import { useCatalogCommands } from './useCatalogCommands'

const schema = z.object({ manufacturerPartNumber: z.string().trim().max(200, text.tooLong),
  countryOfOrigin: z.string().trim().max(200, text.tooLong), storageNotes: z.string().trim().max(2000, text.tooLong),
  reason: z.string().trim().min(1, text.required).max(500, text.required) })
type Input = z.infer<typeof schema>
const empty = { manufacturerPartNumber: '', countryOfOrigin: '', storageNotes: '' }

export function VariantDetailsPanel({ variantId, productId, context, verified, canManage, commands, onDirtyChange }: {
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
  const query = useQuery({ queryKey: ['catalog', ...scope, 'variant-details', variantId],
    queryFn: async ({ signal }) => {
      const result = await catalogApi.variantDetails(variantId, context, signal)
      if (result.data.productId !== productId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return result
    }, enabled: opened && verified && online, retry: false, gcTime: 0 })
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { ...empty, reason: '' } })
  useEffect(() => { onDirtyChange(form.formState.isDirty) }, [form.formState.isDirty, onDirtyChange])
  useEffect(() => () => onDirtyChange(false), [onDirtyChange])
  useEffect(() => {
    if (baseline !== null || !verified || !query.isSuccess || query.isFetching) return
    setBaseline(query.data.etag); form.reset({ ...(query.data.data.details ?? empty), reason: '' })
  }, [baseline, form, query.data, query.isFetching, query.isSuccess, verified])
  const ready = verified && online && query.isSuccess && !query.isFetching
  const busy = commands.busy || commands.pending != null
  const assertScope = () => { if (!mounted.current || currentScope.current !== scopeKey) throw new Error('Catalog editor scope changed') }
  const reload = async () => {
    assertScope(); const fresh = await query.refetch({ throwOnError: true }); assertScope()
    if (fresh.data) { setBaseline(fresh.data.etag); form.reset({ ...(fresh.data.data.details ?? empty), reason: '' }) }
  }
  return <section className="catalog-subpanel" aria-labelledby="variant-descriptive-title">
    <h3 id="variant-descriptive-title">{text.title}</h3><p>{text.notice}</p>
    <button type="button" disabled={!verified || !online || query.isFetching || busy} onClick={() => {
      if (!opened) setOpened(true)
      else if (!form.formState.isDirty || window.confirm(text.reloadConfirm)) void reload().catch(() => undefined)
    }}>{opened ? text.reload : text.open}</button>
    {opened && verified && online && query.isFetching && <p role="status">{text.loading}</p>}
    {opened && verified && online && query.isError && <p role="alert">{text.unavailable}</p>}
    {accepted && <p role="status">{text.accepted}</p>}
    {ready && !canManage && (query.data.data.details === null ? <p>{text.empty}</p> : <dl>
      <dt>{text.part}</dt><dd><bdi>{query.data.data.details.manufacturerPartNumber || text.blank}</bdi></dd>
      <dt>{text.origin}</dt><dd><bdi>{query.data.data.details.countryOfOrigin || text.blank}</bdi></dd>
      <dt>{text.notes}</dt><dd style={{ whiteSpace: 'pre-wrap' }}><bdi>{query.data.data.details.storageNotes || text.blank}</bdi></dd>
    </dl>)}
    {canManage && baseline && opened && verified && online && !query.isError && <form onSubmit={form.handleSubmit(input => {
      if (!ready || busy) return
      setAccepted(false)
      commands.submit(catalogApi.setVariantDetailsCommand(variantId, input, baseline), catalogApi.mutationSchema, text.save, async () => {
        assertScope(); setAccepted(true); await reload(); assertScope()
        await client.invalidateQueries({ queryKey: ['catalog', ...scope, 'product', productId] }, { throwOnError: true }); assertScope()
        await client.invalidateQueries({ queryKey: ['catalog', ...scope, 'product-history', productId] }, { throwOnError: true })
      })
    })}>
      <p>{text.reviewed} <bdi dir="ltr">{baseline}</bdi></p>
      <fieldset disabled={!ready || busy}>
        {([{ key: 'manufacturerPartNumber', label: text.part, max: 200 }, { key: 'countryOfOrigin', label: text.origin, max: 200 },
          { key: 'storageNotes', label: text.notes, max: 2000 }, { key: 'reason', label: text.reason, max: 500 }] as const).map(field => <div key={field.key}>
          <label>{field.label}{field.key === 'storageNotes'
            ? <textarea {...form.register(field.key)} maxLength={field.max} dir="auto" aria-invalid={!!form.formState.errors[field.key]}
                aria-describedby={form.formState.errors[field.key] ? `variant-details-${field.key}-error` : undefined} />
            : <input {...form.register(field.key)} maxLength={field.max} dir="auto" aria-invalid={!!form.formState.errors[field.key]}
                aria-describedby={form.formState.errors[field.key] ? `variant-details-${field.key}-error` : undefined} />}</label>
          {form.formState.errors[field.key] && <p role="alert" id={`variant-details-${field.key}-error`}>{form.formState.errors[field.key]?.message}</p>}
        </div>)}
        <button>{text.save}</button>
      </fieldset>
    </form>}
  </section>
}
