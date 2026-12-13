import { zodResolver } from '@hookform/resolvers/zod'
import { useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Master, MasterKind, catalogApi } from '../../api/catalog'
import { masterStatusText as text } from '../../locales/en/masterStatus'
import { useCatalogCommands } from './useCatalogCommands'

type Snapshot = { data: Master; etag: string }
type Input = { active: 'true' | 'false'; reason: string }
export function MasterStatusForm({ master, etag, kind, disabled, reloadToken, commands, reload, onDirtyChange }: {
  master: Master; etag: string; kind: MasterKind; disabled: boolean; reloadToken: number;
  commands: ReturnType<typeof useCatalogCommands>; reload: () => Promise<Snapshot>; onDirtyChange: (dirty: boolean) => void
}) {
  const [baseline, setBaseline] = useState({ active: master.active, etag })
  const [accepted, setAccepted] = useState(false)
  const [reloading, setReloading] = useState(false)
  const [reloadFailed, setReloadFailed] = useState(false)
  const adoptedReloadToken = useRef(reloadToken)
  const baselineVerified = useRef(!disabled)
  const schema = z.object({ active: z.enum(['true', 'false']), reason: z.string().trim().min(1, text.required).max(500, text.required) })
    .refine(value => (value.active === 'true') !== baseline.active, { path: ['active'], message: text.unchanged })
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { active: master.active ? 'false' : 'true', reason: '' } })
  useEffect(() => { onDirtyChange(form.formState.isDirty) }, [form.formState.isDirty, onDirtyChange])
  useEffect(() => () => onDirtyChange(false), [onDirtyChange])
  useEffect(() => {
    if (disabled || (baselineVerified.current && adoptedReloadToken.current === reloadToken)) return
    baselineVerified.current = true
    adoptedReloadToken.current = reloadToken
    setBaseline({ active: master.active, etag })
    form.reset({ active: master.active ? 'false' : 'true', reason: '' })
  }, [disabled, etag, form, master.active, reloadToken])
  const busy = disabled || !baselineVerified.current || reloading || commands.busy || commands.pending != null
  return <section aria-labelledby="master-status-title" className="catalog-subpanel">
    <h4 id="master-status-title">{text.title}</h4><p>{text.notice}</p>
    <p>{text.reviewed}: {baseline.active ? text.active : text.inactive} · <bdi dir="ltr">{baseline.etag}</bdi></p>
    {accepted && <p role="status">{text.accepted}</p>}
    {reloadFailed && <p role="alert">{text.reloadFailed}</p>}
    <button type="button" disabled={busy} onClick={async () => {
      setReloading(true); setReloadFailed(false)
      try { const fresh = await reload(); setBaseline({ active: fresh.data.active, etag: fresh.etag }) }
      catch { setReloadFailed(true) }
      finally { setReloading(false) }
    }}>{text.reload}</button>
    <form onSubmit={form.handleSubmit(input => {
      if (busy) return
      setAccepted(false)
      commands.submit(catalogApi.setMasterStatusCommand(kind, master.id, { active: input.active === 'true', reason: input.reason }, baseline.etag),
        catalogApi.mutationSchema, text.command, async () => {
          setAccepted(true)
          const fresh = await reload()
          setBaseline({ active: fresh.data.active, etag: fresh.etag })
          form.reset({ active: fresh.data.active ? 'false' : 'true', reason: '' })
        })
    })}>
      <label>{text.target}<select {...form.register('active')} disabled={busy} aria-invalid={!!form.formState.errors.active}
        aria-describedby={form.formState.errors.active ? 'master-status-target-error' : undefined}>
        <option value="true">{text.active}</option><option value="false">{text.inactive}</option>
      </select></label>
      {form.formState.errors.active && <p role="alert" id="master-status-target-error">{form.formState.errors.active.message}</p>}
      <label>{text.reason}<input {...form.register('reason')} maxLength={500} disabled={busy}
        aria-invalid={!!form.formState.errors.reason} aria-describedby={form.formState.errors.reason ? 'master-status-reason-error' : undefined} /></label>
      {form.formState.errors.reason && <p role="alert" id="master-status-reason-error">{form.formState.errors.reason.message}</p>}
      <button disabled={busy}>{text.save}</button>
    </form>
  </section>
}
