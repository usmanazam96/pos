import { zodResolver } from '@hookform/resolvers/zod'
import { useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Master, catalogApi } from '../../api/catalog'
import { masterNameText as text } from '../../locales/en/masterNames'
import { useCatalogCommands } from './useCatalogCommands'

type Input = { legalName: string; displayName: string; name: string; reason: string }
function values(master: Master): Input {
  return { legalName: master.names.legal ?? '', displayName: master.names.display ?? '', name: master.names.en ?? '', reason: '' }
}
export function MasterNameForm({ master, etag, disabled, reloadToken, commands, reload, onDirtyChange }: {
  master: Master; etag: string; disabled: boolean; reloadToken: number;
  commands: ReturnType<typeof useCatalogCommands>; reload: () => Promise<{ data: Master; etag: string }>;
  onDirtyChange: (dirty: boolean) => void
}) {
  const manufacturer = master.kind === 'MANUFACTURER'
  const unit = master.kind === 'UNIT'
  const schema = z.object({ legalName: z.string(), displayName: z.string(), name: z.string(),
    reason: z.string().trim().min(1, text.reasonRequired).max(500, text.reasonRequired) }).superRefine((input, ctx) => {
    for (const field of (manufacturer ? ['legalName', 'displayName'] : ['name']) as (keyof Input)[]) {
      if (input[field].trim().length === 0 || input[field].trim().length > 200) ctx.addIssue({ code: 'custom', path: [field], message: text.required })
    }
  })
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: values(master) })
  const [baseline, setBaseline] = useState(etag)
  const [accepted, setAccepted] = useState(false)
  const [reloading, setReloading] = useState(false)
  const [reloadFailed, setReloadFailed] = useState(false)
  const appliedToken = useRef(reloadToken)
  const baselineVerified = useRef(!disabled)
  const mounted = useRef(true)
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  useEffect(() => { onDirtyChange(form.formState.isDirty) }, [form.formState.isDirty, onDirtyChange])
  useEffect(() => () => onDirtyChange(false), [onDirtyChange])
  useEffect(() => {
    if (disabled || (baselineVerified.current && appliedToken.current === reloadToken)) return
    baselineVerified.current = true; appliedToken.current = reloadToken
    setBaseline(etag); form.reset(values(master))
  }, [disabled, etag, form, master, reloadToken])
  const busy = disabled || !baselineVerified.current || reloading || commands.busy || commands.pending != null
  const refresh = async () => {
    if (!mounted.current) throw new Error('Catalog editor closed')
    const fresh = await reload()
    if (!mounted.current) throw new Error('Catalog editor closed')
    setBaseline(fresh.etag); form.reset(values(fresh.data))
  }
  return <section className="catalog-subpanel" aria-labelledby="master-name-title">
    <h4 id="master-name-title">{manufacturer ? text.manufacturerTitle : unit ? text.unitTitle : text.brandTitle}</h4><p>{unit ? text.unitNotice : text.notice}</p>
    <p>{text.reviewed} <bdi dir="ltr">{baseline}</bdi></p>
    {accepted && <p role="status">{text.accepted}</p>}
    {reloadFailed && <p role="alert">{text.reloadFailed}</p>}
    <button type="button" disabled={busy} onClick={async () => {
      if (form.formState.isDirty && !window.confirm(text.reloadConfirm)) return
      setReloading(true); setReloadFailed(false)
      try { await refresh() } catch { if (mounted.current) setReloadFailed(true) }
      finally { if (mounted.current) setReloading(false) }
    }}>{text.reload}</button>
    <form onSubmit={form.handleSubmit(input => {
      if (busy) return
      setAccepted(false)
      const command = manufacturer
        ? catalogApi.updateManufacturerNamesCommand(master.id, { legalName: input.legalName.trim(), displayName: input.displayName.trim(), reason: input.reason }, baseline)
        : unit ? catalogApi.updateUnitNameCommand(master.id, { name: input.name.trim(), reason: input.reason }, baseline)
          : catalogApi.updateBrandNameCommand(master.id, { name: input.name.trim(), reason: input.reason }, baseline)
      commands.submit(command, catalogApi.mutationSchema, text.save, async () => {
        if (!mounted.current) throw new Error('Catalog editor closed')
        setAccepted(true); await refresh()
      })
    })}>
      <fieldset disabled={busy}>
        {(manufacturer ? [{ key: 'legalName' as const, label: text.legal }, { key: 'displayName' as const, label: text.display }]
          : [{ key: 'name' as const, label: unit ? text.unit : text.brand }]).map(field => <div key={field.key}>
          <label>{field.label}<input {...form.register(field.key)} maxLength={200} aria-invalid={!!form.formState.errors[field.key]}
            aria-describedby={form.formState.errors[field.key] ? `master-name-${field.key}-error` : undefined} /></label>
          {form.formState.errors[field.key] && <p role="alert" id={`master-name-${field.key}-error`}>{form.formState.errors[field.key]?.message}</p>}
        </div>)}
        <label>{text.reason}<input {...form.register('reason')} maxLength={500} aria-invalid={!!form.formState.errors.reason}
          aria-describedby={form.formState.errors.reason ? 'master-name-reason-error' : undefined} /></label>
        {form.formState.errors.reason && <p role="alert" id="master-name-reason-error">{form.formState.errors.reason.message}</p>}
        <button>{text.save}</button>
      </fieldset>
    </form>
  </section>
}
