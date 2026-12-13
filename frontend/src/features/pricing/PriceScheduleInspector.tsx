import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, PriceSchedule } from '../../api/pricing'
import { priceScheduleText as text } from '../../locales/en/priceSchedule'

export function PriceScheduleInspector({ context, initialId = '', onUseForNew, commandBusy = false, onAddToBasket, basketDisabled = false }: {
  context: BrowserContext; initialId?: string; onUseForNew?: (schedule: PriceSchedule) => void; commandBusy?: boolean;
  onAddToBasket?: (schedule: PriceSchedule) => void; basketDisabled?: boolean
}) {
  const [input, setInput] = useState(initialId); const [id, setId] = useState(initialId); const [invalid, setInvalid] = useState(false)
  const inputRef = useRef<HTMLInputElement>(null)
  useEffect(() => { if (initialId) inputRef.current?.focus() }, [initialId])
  const [online, setOnline] = useState(() => navigator.onLine)
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const schedule = useQuery({ queryKey: ['pricing', 'schedule-detail', context.userId, context.businessId,
    context.activeBranchId, context.authorizationEpoch, id], queryFn: ({ signal }) => pricingApi.schedule(id, signal),
    enabled: id !== '' && online, retry: false, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false })
  const data = online && schedule.isSuccess && schedule.fetchStatus === 'idle' ? schedule.data : null
  return <section aria-labelledby="price-schedule-inspector-title">
    <h3 id="price-schedule-inspector-title">{text.title}</h3><p>{text.notice}</p>
    <form onSubmit={event => {
      event.preventDefault()
      if (!online) return
      const parsed = z.uuid().safeParse(input.trim()); setInvalid(!parsed.success)
      if (!parsed.success) return
      if (parsed.data === id) void schedule.refetch()
      else setId(parsed.data)
    }}>
      <label>{text.id}<input ref={inputRef} value={input} dir="ltr" aria-invalid={invalid} aria-describedby={invalid ? 'price-schedule-id-error' : undefined}
        onChange={event => { setInput(event.target.value); setId(''); setInvalid(false) }} /></label>
      {invalid && <p id="price-schedule-id-error" role="alert">{text.invalid}</p>}
      <button disabled={!online || schedule.isFetching}>{text.open}</button>
    </form>
    {id && online && schedule.isFetching && <p role="status">{text.loading}</p>}
    {id && online && schedule.isError && <p role="alert">{text.unavailable}</p>}
    {data && <article aria-label={text.result}><dl>
      <dt>{text.id}</dt><dd><bdi dir="ltr">{data.id}</bdi></dd>
      <dt>{text.variant}</dt><dd><bdi dir="ltr">{data.variantId}</bdi></dd>
      <dt>{text.unit}</dt><dd><bdi dir="ltr">{data.unitId}</bdi></dd>
      <dt>{text.branch}</dt><dd>{data.branchId ? <>{text.branchScope} <bdi dir="ltr">{data.branchId}</bdi></> : text.defaultScope}</dd>
      <dt>{text.price}</dt><dd><bdi dir="ltr">{data.unitPrice}</bdi></dd>
      <dt>{text.tax}</dt><dd>{data.taxInclusive ? text.yes : text.no}</dd>
      <dt>{text.from}</dt><dd><time dateTime={data.validFrom}>{data.validFrom}</time></dd>
      <dt>{text.until}</dt><dd>{data.validUntil ? <time dateTime={data.validUntil}>{data.validUntil}</time> : text.openEnded}</dd>
      <dt>{text.created}</dt><dd><time dateTime={data.createdAt}>{data.createdAt}</time></dd>
      <dt>{text.revision}</dt><dd>{data.version}</dd>
    </dl>
      {onAddToBasket && <><p>{text.basketNotice}</p><button type="button"
        disabled={commandBusy || basketDisabled || !context.activeBranchId || (data.branchId !== null && data.branchId.toLowerCase() !== context.activeBranchId.toLowerCase())}
        onClick={() => {
          if (!commandBusy && !basketDisabled && navigator.onLine && online && schedule.isSuccess && schedule.fetchStatus === 'idle'
            && context.activeBranchId && (data.branchId === null || data.branchId.toLowerCase() === context.activeBranchId.toLowerCase())) onAddToBasket(data)
        }}>{text.addBasket}</button></>}
      {onUseForNew && <><p>{text.copyNotice}</p><button type="button"
        disabled={commandBusy || (data.branchId !== null && data.branchId.toLowerCase() !== context.activeBranchId?.toLowerCase())}
        onClick={() => {
          if (!commandBusy && navigator.onLine && online && schedule.isSuccess && schedule.fetchStatus === 'idle'
            && (data.branchId === null || data.branchId.toLowerCase() === context.activeBranchId?.toLowerCase())) onUseForNew(data)
        }}>{text.useForNew}</button></>}
    </article>}
  </section>
}
