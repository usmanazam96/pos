import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { unitConversionText as text } from '../../locales/en/unitConversion'

type Mapping = { unitId: string; baseFactor: string }
export function UnitConversionCalculator({ variantId, productId, context, mappings, verified, revision }: {
  variantId: string; productId: string; context: BrowserContext; mappings: Mapping[]; verified: boolean; revision: number
}) {
  const [from, setFrom] = useState(''); const [to, setTo] = useState(''); const [quantity, setQuantity] = useState('')
  const [invalid, setInvalid] = useState(false)
  const [submitted, setSubmitted] = useState<{ from: string; to: string; quantity: string } | null>(null)
  const [online, setOnline] = useState(() => navigator.onLine)
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  // The owning workspace disposes this calculator on variant or authorization scope changes.
  const key = JSON.stringify([revision, mappings])
  const [submittedKey, setSubmittedKey] = useState('')
  const ready = verified && online && submittedKey === key
  const result = useQuery({ queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId,
    context.authorizationEpoch, 'unit-conversion', variantId, key, submitted],
    queryFn: async ({ signal }) => {
      const value = await catalogApi.previewUnitConversion(variantId, submitted!.from, submitted!.to, submitted!.quantity, context, signal)
      if (value.productId !== productId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return value
    }, enabled: ready && submitted !== null, retry: false, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false })
  const data = ready && result.isSuccess && result.fetchStatus === 'idle' ? result.data : null
  const visibleMappings = verified && online ? mappings : []
  return <section className="catalog-subpanel" aria-labelledby="unit-conversion-title">
    <h3 id="unit-conversion-title">{text.title}</h3><p>{text.notice}</p>
    {verified && online && mappings.length === 0 && <p>{text.empty}</p>}
    <form onChange={() => { setSubmitted(null); setInvalid(false) }} onSubmit={event => {
      event.preventDefault()
      if (!verified || !navigator.onLine) { setOnline(navigator.onLine); return }
      if (!mappings.some(value => value.unitId === from) || !mappings.some(value => value.unitId === to)
        || !/^[0-9]{1,14}(\.[0-9]{1,6})?$/.test(quantity) || !/[1-9]/.test(quantity)) { setInvalid(true); return }
      setOnline(true); setSubmittedKey(key)
      if (submitted?.from === from && submitted.to === to && submitted.quantity === quantity && submittedKey === key) void result.refetch()
      else setSubmitted({ from, to, quantity })
    }}>
      <fieldset disabled={!verified || !online || mappings.length === 0} aria-describedby={invalid ? 'unit-conversion-error' : undefined}>
        <label>{text.from}<select value={from} onChange={event => setFrom(event.target.value)}><option value="">{text.choose}</option>
          {visibleMappings.map(value => <option key={value.unitId} value={value.unitId}>{value.unitId} × {value.baseFactor}</option>)}</select></label>
        <label>{text.to}<select value={to} onChange={event => setTo(event.target.value)}><option value="">{text.choose}</option>
          {visibleMappings.map(value => <option key={value.unitId} value={value.unitId}>{value.unitId} × {value.baseFactor}</option>)}</select></label>
        <label>{text.quantity}<input value={quantity} onChange={event => setQuantity(event.target.value)} inputMode="decimal" dir="ltr" /></label>
        {invalid && <p id="unit-conversion-error" role="alert">{text.invalid}</p>}
        <button disabled={result.isFetching}>{text.submit}</button>
      </fieldset>
    </form>
    {ready && submitted && result.isFetching && <p role="status">{text.loading}</p>}
    {ready && submitted && result.isError && <p role="alert">{result.error instanceof CatalogApiError && result.error.code === 'EXCESS_QUANTITY_PRECISION' ? text.precision : text.failed}</p>}
    {data && <div role="status" aria-label={text.result}><p><bdi dir="ltr">{data.quantity} → {data.convertedQuantity}</bdi></p>
      <p>{text.base}: <bdi dir="ltr">{data.baseQuantity}</bdi></p><p>{text.revision}: {data.version}</p></div>}
  </section>
}
