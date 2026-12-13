import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery } from '@tanstack/react-query'
import { FormEvent, useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi } from '../../api/catalog'
import { barcodeText as text } from '../../locales/en/barcodes'
import { useCatalogCommands } from './useCatalogCommands'
import { BarcodeUnitPicker } from './BarcodeUnitPicker'

const schema = z.object({ unitId: z.uuid(text.invalidId), rawValue: z.string(), symbology: z.enum(['EAN_13', 'UPC_A']),
  reason: z.string().trim().min(1, text.requiredReason).max(500, text.requiredReason) })
  .refine(value => (value.symbology === 'EAN_13' ? /^[0-9]{13}$/ : /^[0-9]{12}$/).test(value.rawValue),
    { path: ['rawValue'], message: text.invalid })
type Input = z.infer<typeof schema>
type Commands = ReturnType<typeof useCatalogCommands>

export function DraftBarcodeAssignments({ context, canManage, online, commands, onDirtyChange }: {
  context: BrowserContext; canManage: boolean; online: boolean; commands: Commands; onDirtyChange?: (dirty: boolean) => void
}) {
  const [inputId, setInputId] = useState('')
  const [variantId, setVariantId] = useState('')
  const [invalidId, setInvalidId] = useState(false)
  const [dirty, setDirty] = useState(false)
  useEffect(() => { onDirtyChange?.(dirty || inputId !== variantId) }, [dirty, inputId, onDirtyChange, variantId])
  useEffect(() => () => onDirtyChange?.(false), [onDirtyChange])
  return <section aria-labelledby="draft-barcodes-title">
    <h3 id="draft-barcodes-title">{text.assignments}</h3><p>{text.assignmentNotice}</p>
    <form onSubmit={(event: FormEvent) => {
      event.preventDefault()
      const parsed = z.uuid().safeParse(inputId.trim())
      setInvalidId(!parsed.success)
      if (parsed.success && parsed.data !== variantId && (!dirty || window.confirm(text.discard))) {
        setVariantId(parsed.data)
        setDirty(false)
      }
    }}>
      <label>{text.variant}<input dir="ltr" value={inputId} aria-invalid={invalidId}
        aria-describedby={invalidId ? 'assignment-id-error' : undefined}
        onChange={event => setInputId(event.target.value)} /></label>
      {invalidId && <p role="alert" id="assignment-id-error">{text.invalidId}</p>}
      <button disabled={!online || commands.busy || commands.pending != null}>{text.load}</button>
    </form>
    {variantId && <AssignmentEditor key={variantId} onDirtyChange={setDirty} {...{ context, variantId, canManage, online, commands }} />}
  </section>
}

function AssignmentEditor({ context, variantId, canManage, online, commands, onDirtyChange }: {
  context: BrowserContext; variantId: string; canManage: boolean; online: boolean; commands: Commands; onDirtyChange: (dirty: boolean) => void
}) {
  const [etag, setEtag] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)
  const [retired, setRetired] = useState(false)
  const [retireId, setRetireId] = useState('')
  const [unitSelection, setUnitSelection] = useState(0)
  const unitInput = useRef<HTMLInputElement>(null)
  const retireForm = useForm<{ reason: string }>({
    resolver: zodResolver(z.object({ reason: z.string().trim().min(1, text.requiredReason).max(500, text.requiredReason) })),
    defaultValues: { reason: '' },
  })
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { unitId: '', rawValue: '', symbology: 'EAN_13', reason: '' } })
  const unitField = form.register('unitId')
  useEffect(() => { if (unitSelection > 0) unitInput.current?.focus() }, [unitSelection])
  useEffect(() => { onDirtyChange(form.formState.isDirty || retireForm.formState.isDirty || retireId !== '') },
    [form.formState.isDirty, retireForm.formState.isDirty, retireId, onDirtyChange])
  const query = useQuery({
    queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId, context.authorizationEpoch, 'draft-barcodes', variantId],
    queryFn: ({ signal }) => catalogApi.draftBarcodes(variantId, context, signal),
    enabled: online, retry: false, gcTime: 0,
  })
  useEffect(() => { if (etag === null && query.isSuccess) setEtag(query.data.etag) }, [etag, query.data, query.isSuccess])
  const reload = async () => {
    const result = await query.refetch()
    if (result.isError) throw result.error
    if (result.data) setEtag(result.data.etag)
  }
  const ready = online && query.isSuccess && !query.isFetching
  const selected = ready ? query.data.data.items.find(item => item.id === retireId) : undefined
  return <>
    {query.isFetching && <p role="status">{text.loadingAssignments}</p>}
    {query.isError && <p role="alert">{text.readFailed}</p>}
    <button type="button" disabled={!online || query.isFetching || commands.busy || commands.pending != null}
      onClick={() => { void reload().catch(() => undefined) }}>{text.review}</button>
    {ready && <ul>{query.data.data.items.length === 0 ? <li>{text.empty}</li> : query.data.data.items.map(item =>
      <li key={item.id}><bdi dir="ltr">{item.rawValue}</bdi> · {item.symbology} · <bdi dir="ltr">{item.unitId}</bdi> · <bdi dir="ltr">{item.baseFactor}</bdi> · {item.status}
        {canManage && item.status === 'DRAFT' && <button type="button" disabled={commands.busy || commands.pending != null}
          onClick={() => { setRetireId(item.id); setRetired(false) }}>{text.retire}</button>}
      </li>)}</ul>}
    {canManage && retireId && <form onSubmit={retireForm.handleSubmit(input => {
      if (!ready || !etag || selected?.status !== 'DRAFT' || commands.busy || commands.pending) return
      setRetired(false)
      commands.submit(catalogApi.retireDraftBarcode(variantId, retireId, input.reason, etag), catalogApi.mutationSchema, text.retire,
        async () => { setRetired(true); setRetireId(''); retireForm.reset(); await reload() })
    })}>
      <h4>{text.retireTitle}</h4><p>{text.retireNotice}</p>
      {selected && <bdi dir="ltr">{selected.rawValue}</bdi>}
      <label>{text.retireReason}<input {...retireForm.register('reason')} maxLength={500}
        aria-invalid={!!retireForm.formState.errors.reason} aria-describedby={retireForm.formState.errors.reason ? 'retire-reason-error' : undefined} /></label>
      {retireForm.formState.errors.reason && <p role="alert" id="retire-reason-error">{retireForm.formState.errors.reason.message}</p>}
      <button disabled={!ready || !etag || selected?.status !== 'DRAFT' || commands.busy || commands.pending != null}>{text.retireSubmit}</button>
      <button type="button" disabled={commands.busy || commands.pending != null} onClick={() => { setRetireId(''); retireForm.reset() }}>{text.retireCancel}</button>
    </form>}
    {retired && <p role="status">{text.retired}</p>}
    {saved && <p role="status">{text.saved}</p>}
    {canManage && <form onSubmit={form.handleSubmit(input => {
      if (!ready || !etag || commands.busy || commands.pending) return
      setSaved(false)
      commands.submit(catalogApi.assignDraftBarcode(variantId, input, etag), catalogApi.mutationSchema, text.assign,
        async () => { setSaved(true); await reload() })
    })}>
      <label>{text.unit}<input dir="ltr" {...unitField} ref={node => { unitField.ref(node); unitInput.current = node }} aria-invalid={!!form.formState.errors.unitId}
        aria-describedby={form.formState.errors.unitId ? 'assignment-unitId-error' : undefined} /></label>
      <BarcodeUnitPicker context={context} variantId={variantId} productId={query.data?.data.productId ?? ''}
        verified={ready} online={online} disabled={!etag || commands.busy || commands.pending != null} value={form.watch('unitId')}
        onSelect={id => { form.setValue('unitId', id, { shouldDirty: true, shouldValidate: true }); setUnitSelection(value => value + 1) }} />
      <label>{text.format}<select {...form.register('symbology')}><option value="EAN_13">EAN-13</option><option value="UPC_A">UPC-A</option></select></label>
      <label>{text.value}<input dir="ltr" inputMode="numeric" {...form.register('rawValue')} aria-invalid={!!form.formState.errors.rawValue}
        aria-describedby={form.formState.errors.rawValue ? 'assignment-rawValue-error' : undefined} /></label>
      <label>{text.reason}<input maxLength={500} {...form.register('reason')} aria-invalid={!!form.formState.errors.reason}
        aria-describedby={form.formState.errors.reason ? 'assignment-reason-error' : undefined} /></label>
      {Object.entries(form.formState.errors).map(([field, error]) => <p id={`assignment-${field}-error`} role="alert" key={field}>{error.message}</p>)}
      <button disabled={!ready || !etag || commands.busy || commands.pending != null}>{text.assign}</button>
    </form>}
  </>
}
