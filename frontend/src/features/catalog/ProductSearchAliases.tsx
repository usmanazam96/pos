import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useFieldArray, useForm } from 'react-hook-form'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi } from '../../api/catalog'
import { aliasText as text } from '../../locales/en/searchAliases'
import { useCatalogCommands } from './useCatalogCommands'

const schema = z.object({ items: z.array(z.object({ locale: z.enum(['en', 'ur', 'ur-Latn']),
  text: z.string().trim().min(1, text.required).max(200, text.required) })).max(20),
  reason: z.string().trim().min(1, text.reasonRequired).max(500, text.reasonRequired) })
type Input = z.infer<typeof schema>

export function ProductSearchAliases({ productId, context, canManage, verified, commands, reloadToken, onDirtyChange }: {
  productId: string; context: BrowserContext; canManage: boolean; verified: boolean;
  commands: ReturnType<typeof useCatalogCommands>; reloadToken: number; onDirtyChange: (dirty: boolean) => void
}) {
  const client = useQueryClient()
  const [opened, setOpened] = useState(false)
  const [baseline, setBaseline] = useState<string | null>(null)
  const [accepted, setAccepted] = useState(false)
  const [online, setOnline] = useState(() => navigator.onLine)
  const scope = [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch]
  const scopeKey = JSON.stringify([...scope, productId])
  const currentScope = useRef(scopeKey); currentScope.current = scopeKey
  const mounted = useRef(true)
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const query = useQuery({ queryKey: ['catalog', ...scope, 'product-search-aliases', productId],
    queryFn: ({ signal }) => catalogApi.productSearchAliases(productId, context, signal),
    enabled: opened && verified && online, retry: false, gcTime: 0 })
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { items: [], reason: '' } })
  const rows = useFieldArray({ control: form.control, name: 'items' })
  const appliedToken = useRef<number | null>(null)
  useEffect(() => { onDirtyChange(form.formState.isDirty) }, [form.formState.isDirty, onDirtyChange])
  useEffect(() => () => onDirtyChange(false), [onDirtyChange])
  useEffect(() => {
    if (!verified || !query.isSuccess || query.isFetching || (baseline !== null && appliedToken.current === reloadToken)) return
    appliedToken.current = reloadToken
    setBaseline(query.data.etag); form.reset({ items: query.data.data.items, reason: '' })
  }, [baseline, form, query.data, query.isFetching, query.isSuccess, reloadToken, verified])
  const ready = verified && online && query.isSuccess && !query.isFetching
  const busy = commands.busy || commands.pending != null
  const assertCurrentScope = () => {
    if (!mounted.current || currentScope.current !== scopeKey) throw new Error('Catalog scope changed')
  }
  const reload = async () => {
    assertCurrentScope()
    const fresh = await query.refetch({ throwOnError: true })
    assertCurrentScope()
    if (fresh.data) { setBaseline(fresh.data.etag); form.reset({ items: fresh.data.data.items, reason: '' }) }
  }
  return <section className="catalog-subpanel" aria-labelledby="product-aliases-title">
    <h4 id="product-aliases-title">{text.title}</h4><p>{text.notice}</p>
    <button type="button" disabled={!verified || !online || query.isFetching || busy} onClick={() => {
      if (!opened) setOpened(true)
      else if (!form.formState.isDirty || window.confirm(text.reloadConfirm)) void reload().catch(() => undefined)
    }}>{opened ? text.reload : text.open}</button>
    {opened && verified && online && query.isFetching && <p role="status">{text.loading}</p>}
    {opened && verified && online && query.isError && <p role="alert">{text.unavailable}</p>}
    {accepted && <p role="status">{text.accepted}</p>}
    {ready && !canManage && (query.data.data.items.length === 0 ? <p>{text.empty}</p> : <ul>
      {query.data.data.items.map((alias, index) => <li key={index}><bdi lang={alias.locale} dir={alias.locale === 'ur' ? 'rtl' : 'ltr'}>{alias.text}</bdi></li>)}
    </ul>)}
    {canManage && baseline && verified && online && !query.isError && <form onSubmit={form.handleSubmit(input => {
      if (!ready || busy) return
      setAccepted(false)
      commands.submit(catalogApi.setProductSearchAliasesCommand(productId, input, baseline), catalogApi.mutationSchema, text.save,
        async () => {
          assertCurrentScope(); setAccepted(true); await reload(); assertCurrentScope()
          await client.invalidateQueries({ queryKey: ['catalog', ...scope, 'product', productId] }, { throwOnError: true })
          assertCurrentScope()
          await client.invalidateQueries({ queryKey: ['catalog', ...scope, 'product-history', productId] }, { throwOnError: true })
        })
    })}>
      <p>{text.reviewed} <bdi dir="ltr">{baseline}</bdi></p>
      <fieldset disabled={!ready || busy}>
        {rows.fields.map((row, index) => <div key={row.id}>
          <label>{text.language} {index + 1}<select {...form.register(`items.${index}.locale`)}>
            <option value="en">{text.english}</option><option value="ur">{text.urdu}</option><option value="ur-Latn">{text.roman}</option>
          </select></label>
          <label>{text.value} {index + 1}<input {...form.register(`items.${index}.text`)} maxLength={200}
            lang={form.watch(`items.${index}.locale`)} dir={form.watch(`items.${index}.locale`) === 'ur' ? 'rtl' : 'ltr'}
            aria-invalid={!!form.formState.errors.items?.[index]?.text} aria-describedby={form.formState.errors.items?.[index]?.text ? `alias-${index}-error` : undefined} /></label>
          {form.formState.errors.items?.[index]?.text && <p role="alert" id={`alias-${index}-error`}>{form.formState.errors.items[index]?.text?.message}</p>}
          <button type="button" onClick={() => rows.remove(index)}>{text.remove} {index + 1}</button>
        </div>)}
        <button type="button" disabled={rows.fields.length >= 20} onClick={() => rows.append({ locale: 'en', text: '' })}>{text.add}</button>
        <label>{text.reason}<input {...form.register('reason')} maxLength={500}
          aria-invalid={!!form.formState.errors.reason} aria-describedby={form.formState.errors.reason ? 'alias-reason-error' : undefined} /></label>
        {form.formState.errors.reason && <p role="alert" id="alias-reason-error">{form.formState.errors.reason.message}</p>}
        <button>{text.save}</button>
      </fieldset>
    </form>}
  </section>
}
