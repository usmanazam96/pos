import { FormEvent, ReactNode, useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { InventoryApiError } from '../../api/inventory'
import { inventoryText as text } from '../../locales/en/inventory'

/** Explicit point reads; edited inputs, failed refreshes and offline state never show an old record. */
export function InventoryRead<T>({ title, fields = [], scope, disabled, online, load, children }: {
  title: string; fields?: { name: string; label: string }[]; scope: string; disabled: boolean; online: boolean;
  load: (values: Record<string, string>, signal: AbortSignal) => Promise<T>;
  children: (value: T, reload: () => void) => ReactNode
}) {
  const [inputs, setInputs] = useState<Record<string, string>>({})
  const [target, setTarget] = useState<Record<string, string> | null>(null)
  const [invalid, setInvalid] = useState(false)
  const client = useQueryClient()
  const query = useQuery({ queryKey: ['inventory', scope, title, target],
    queryFn: ({ signal }) => load(target!, signal), enabled: !!target && !disabled && online,
    retry: false, staleTime: 0, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false })
  useEffect(() => {
    if (query.error instanceof InventoryApiError && (query.error.status === 401 || query.error.status === 403))
      void client.invalidateQueries({ queryKey: ['current-access'] }).catch(() => undefined)
  }, [client, query.error])
  const reload = () => { if (online && !disabled) void query.refetch() }
  const submit = (event: FormEvent) => {
    event.preventDefault(); if (disabled || !online) return
    const values = Object.fromEntries(fields.map(field => [field.name, (inputs[field.name] ?? '').trim()]))
    if (Object.values(values).some(value => !z.uuid().safeParse(value).success)) { setInvalid(true); setTarget(null); return }
    setInvalid(false)
    if (JSON.stringify(values) === JSON.stringify(target)) reload()
    else setTarget(values)
  }
  return <section aria-label={title} className="inventory-read">
    <h3>{title}</h3>
    <form onSubmit={submit}>
      <fieldset disabled={disabled || !online}>
        {fields.map(field => <label className="inventory-field" key={field.name}>{field.label}
          <input value={inputs[field.name] ?? ''} autoComplete="off" dir="ltr" onChange={event => {
            setInputs(value => ({ ...value, [field.name]: event.target.value })); setTarget(null); setInvalid(false)
          }} /></label>)}
        <button type="submit">{text.load}</button>
      </fieldset>
    </form>
    {invalid && <p role="alert">{text.invalidLookup}</p>}
    {target && online && !disabled && (query.isFetching || query.isPending ? <p role="status">{text.loading}</p>
      : query.isError ? <p role="alert">{text.readFailed} {query.error instanceof InventoryApiError ? query.error.code : ''}
        <button type="button" onClick={reload}>{text.retry}</button></p>
        : query.data !== undefined && children(query.data, reload))}
  </section>
}

export function InventoryFacts({ rows }: { rows: [string, string | number][] }) {
  return <dl className="inventory-facts">{rows.map(([label, value], index) => <div key={`${label}-${index}`}><dt>{label}</dt><dd dir="auto">{value}</dd></div>)}</dl>
}
