import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, PricingApiError, PriceSchedule } from '../../api/pricing'
import { scheduleBrowserText as text } from '../../locales/en/scheduleBrowser'
import { PriceScheduleInspector } from './PriceScheduleInspector'
import { compareScheduleInstants, scheduleContainsInstant } from './scheduleChronology'

export type ScheduleRefreshRequest = { variantId: string; token: number }
export function PriceScheduleBrowser({ context, refreshRequest, onUseForNew, commandBusy = false, onAddToBasket, basketDisabled = false }: {
  context: BrowserContext; refreshRequest: ScheduleRefreshRequest | null;
  onUseForNew?: (schedule: PriceSchedule) => void; commandBusy?: boolean
  onAddToBasket?: (schedule: PriceSchedule) => void; basketDisabled?: boolean
}) {
  const [input, setInput] = useState(''); const [submitted, setSubmitted] = useState<ScheduleRefreshRequest | null>(null)
  const [invalid, setInvalid] = useState(false)
  const [detail, setDetail] = useState({ id: '', sequence: 0 })
  const [online, setOnline] = useState(() => navigator.onLine)
  const [search, setSearch] = useState(''); const [scopeFilter, setScopeFilter] = useState('ALL')
  const [taxFilter, setTaxFilter] = useState('ALL'); const [page, setPage] = useState(0)
  const [order, setOrder] = useState('RETURNED'); const [at, setAt] = useState('')
  const atParsed = z.iso.datetime({ offset: true }).safeParse(at.trim())
  const invalidAt = at.trim() !== '' && !atParsed.success
  const resetFilters = () => { setSearch(''); setScopeFilter('ALL'); setTaxFilter('ALL'); setPage(0); setOrder('RETURNED'); setAt('') }
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  useEffect(() => {
    if (!refreshRequest || !z.uuid().safeParse(refreshRequest.variantId).success) return
    setInput(refreshRequest.variantId); setSubmitted({ ...refreshRequest, variantId: refreshRequest.variantId.toLowerCase() })
    setInvalid(false); setDetail(previous => ({ id: '', sequence: previous.sequence + 1 }))
    setPage(0)
  }, [refreshRequest])
  const schedules = useQuery({ queryKey: ['pricing', 'schedule-list', context.userId, context.businessId,
    context.activeBranchId, context.authorizationEpoch, submitted],
    queryFn: async ({ signal }) => {
      const rows = await pricingApi.schedules(submitted!.variantId, signal)
      if (rows.some(row => row.branchId !== null && row.branchId.toLowerCase() !== context.activeBranchId?.toLowerCase())) {
        throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      }
      return rows
    },
    enabled: submitted !== null && online, retry: false, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false })
  const rows = online && schedules.isSuccess && schedules.fetchStatus === 'idle' ? schedules.data : null
  const needle = search.trim().toLowerCase()
  const filtered = rows?.filter(row => (!needle || row.id.toLowerCase().includes(needle) || row.unitId.toLowerCase().includes(needle))
    && (scopeFilter === 'ALL' || (scopeFilter === 'DEFAULT' ? row.branchId === null : row.branchId !== null))
    && (taxFilter === 'ALL' || row.taxInclusive === (taxFilter === 'INCLUSIVE'))
    && !invalidAt && (!atParsed.success || scheduleContainsInstant(row.validFrom, row.validUntil, atParsed.data))) ?? []
  if (order !== 'RETURNED') filtered.sort((a, b) => {
    const byTime = compareScheduleInstants(a.validFrom, b.validFrom)
    return (order === 'NEWEST' ? -byTime : byTime) || a.id.localeCompare(b.id)
  })
  const lastPage = Math.max(0, Math.ceil(filtered.length / 20) - 1)
  const currentPage = Math.min(page, lastPage)
  return <section aria-labelledby="catalog-schedules-title">
    <h2 id="catalog-schedules-title">{text.title}</h2><p>{text.window}</p>
    <form onSubmit={event => {
      event.preventDefault(); if (!online) return
      const parsed = z.uuid().safeParse(input.trim()); setInvalid(!parsed.success)
      if (!parsed.success) return
      const variantId = parsed.data.toLowerCase()
      setPage(0)
      setDetail(previous => ({ id: '', sequence: previous.sequence + 1 }))
      if (submitted?.variantId === variantId) void schedules.refetch()
      else setSubmitted({ variantId, token: 0 })
    }}>
      <label>{text.variant}<input value={input} dir="ltr" aria-invalid={invalid} aria-describedby={invalid ? 'schedule-variant-error' : undefined}
        onChange={event => { setInput(event.target.value); setSubmitted(null); setInvalid(false); resetFilters(); setDetail(previous => ({ id: '', sequence: previous.sequence + 1 })) }} /></label>
      {invalid && <p id="schedule-variant-error" role="alert">{text.invalid}</p>}
      <button disabled={!online || schedules.isFetching}>{text.load}</button>
    </form>
    <label>{text.search}<input value={search} onChange={event => { setSearch(event.target.value); setPage(0) }} /></label>
    <label>{text.scopeFilter}<select value={scopeFilter} onChange={event => { setScopeFilter(event.target.value); setPage(0) }}>
      <option value="ALL">{text.all}</option><option value="DEFAULT">{text.defaultScope}</option><option value="BRANCH">{text.branchOnly}</option>
    </select></label>
    <label>{text.taxFilter}<select value={taxFilter} onChange={event => { setTaxFilter(event.target.value); setPage(0) }}>
      <option value="ALL">{text.all}</option><option value="INCLUSIVE">{text.inclusive}</option><option value="EXCLUSIVE">{text.exclusive}</option>
    </select></label>
    <button type="button" onClick={resetFilters}>{text.reset}</button>
    <label>{text.order}<select value={order} onChange={event => { setOrder(event.target.value); setPage(0) }}>
      <option value="RETURNED">{text.returnedOrder}</option><option value="NEWEST">{text.newestStart}</option><option value="OLDEST">{text.oldestStart}</option>
    </select></label>
    <label>{text.at}<input value={at} dir="ltr" aria-invalid={invalidAt} aria-describedby={invalidAt ? 'schedule-at-help schedule-at-error' : 'schedule-at-help'}
      onChange={event => { setAt(event.target.value); setPage(0) }} /></label>
    <p id="schedule-at-help">{text.atNotice}</p>
    {invalidAt && <p id="schedule-at-error" role="alert">{text.atError}</p>}
    {submitted && online && schedules.isFetching && <p role="status">{text.loading}</p>}
    {submitted && online && schedules.isError && <p role="alert">{text.failed}</p>}
    {rows && <>
    <p>{text.count}: {filtered.length}</p>
    {invalidAt ? null : rows.length === 0 ? <p>{text.empty}</p> : filtered.length === 0 ? <p>{text.noMatches}</p> : <ul>{filtered.slice(currentPage * 20, (currentPage + 1) * 20).map(schedule => <li key={schedule.id}>
      <bdi dir="ltr">{schedule.id}</bdi> · <bdi dir="ltr">{schedule.unitPrice}</bdi> · {text.unit} <bdi dir="ltr">{schedule.unitId}</bdi>
      <p>{schedule.branchId ? <>{text.branch} <bdi dir="ltr">{schedule.branchId}</bdi></> : text.defaultScope}</p>
      <p>{schedule.taxInclusive ? text.inclusive : text.exclusive}</p>
      <p><time dateTime={schedule.validFrom}>{schedule.validFrom}</time> {text.until} {schedule.validUntil ? <time dateTime={schedule.validUntil}>{schedule.validUntil}</time> : text.openEnded}</p>
      <button type="button" aria-label={`${text.inspect} ${schedule.id}`} onClick={() => {
        if (online && schedules.isSuccess && schedules.fetchStatus === 'idle') setDetail(previous => ({ id: schedule.id, sequence: previous.sequence + 1 }))
      }}>{text.inspect}</button>
    </li>)}</ul>}
    {filtered.length > 0 && <>
      <button type="button" disabled={currentPage === 0} onClick={() => setPage(currentPage - 1)}>{text.previous}</button>
      <button type="button" disabled={currentPage === lastPage} onClick={() => setPage(currentPage + 1)}>{text.next}</button>
      <p>{text.page} {currentPage + 1}</p>
    </>}
    </>}
    {(detail.id === '' || rows?.some(schedule => schedule.id === detail.id)) && <PriceScheduleInspector key={detail.sequence} context={context}
      initialId={detail.id} onUseForNew={onUseForNew} commandBusy={commandBusy} onAddToBasket={onAddToBasket} basketDisabled={basketDisabled} />}
  </section>
}
