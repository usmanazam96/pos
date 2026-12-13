import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, RuleRevision } from '../../api/pricing'
import { ruleBrowserText as text } from '../../locales/en/ruleBrowser'
import { RuleVariantScope } from './RuleVariantScope'

export function PricingRuleBrowser({ context, canManage, commandBusy, refreshVersion, onRevise, onHistory, onCopy }: {
  context: BrowserContext; canManage: boolean; commandBusy: boolean; refreshVersion: number;
  onRevise: (rule: RuleRevision) => void; onHistory: (id: string) => void; onCopy?: (rule: RuleRevision) => void
}) {
  const [search, setSearch] = useState(''); const [status, setStatus] = useState('ALL'); const [type, setType] = useState('ALL')
  const [page, setPage] = useState(0)
  const [order, setOrder] = useState('RETURNED')
  const [groupMode, setGroupMode] = useState('ALL'); const [groupSearch, setGroupSearch] = useState('')
  const [variant, setVariant] = useState('')
  const variantParsed = z.uuid().safeParse(variant.trim())
  const invalidVariant = variant.trim() !== '' && !variantParsed.success
  const variantId = variantParsed.success ? variantParsed.data.toLowerCase() : null
  const [online, setOnline] = useState(() => navigator.onLine)
  const [requiresRefresh, setRequiresRefresh] = useState(false)
  useEffect(() => {
    const update = () => { setOnline(navigator.onLine); if (!navigator.onLine) setRequiresRefresh(true) }
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  useEffect(() => { setPage(0) }, [refreshVersion])
  const rules = useQuery({ queryKey: ['pricing', 'draft-rule-list', context.userId, context.businessId,
    context.activeBranchId, context.authorizationEpoch, refreshVersion], queryFn: ({ signal }) => pricingApi.rules(signal),
    enabled: online, retry: false, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false })
  const data = online && !requiresRefresh && rules.isSuccess && rules.fetchStatus === 'idle' ? rules.data : null
  const query = search.trim().toLowerCase()
  const filtered = data?.filter(rule => (!query || rule.name.toLowerCase().includes(query) || rule.id.toLowerCase().includes(query))
    && (status === 'ALL' || rule.enabled === (status === 'ENABLED')) && (type === 'ALL' || rule.type === type)
    && (groupMode === 'ALL' || (groupMode === 'UNGROUPED' ? rule.stackingGroup === null : rule.stackingGroup !== null))
    && (!groupSearch.trim() || rule.stackingGroup?.toLowerCase().includes(groupSearch.trim().toLowerCase()))
    && !invalidVariant && (variantId === null || (!rule.excludedVariantIds.some(id => id.toLowerCase() === variantId)
      && (rule.includedVariantIds.length === 0 || rule.includedVariantIds.some(id => id.toLowerCase() === variantId))))) ?? []
  if (order !== 'RETURNED') filtered.sort((a, b) => (order === 'HIGH' ? b.priority - a.priority : a.priority - b.priority)
    || a.id.localeCompare(b.id))
  const lastPage = Math.max(0, Math.ceil(filtered.length / 20) - 1)
  const currentPage = Math.min(page, lastPage)
  return <section aria-labelledby="pricing-rules-title">
    <h2 id="pricing-rules-title">{text.title}</h2><p>{text.window}</p>
    <label>{text.search}<input value={search} onChange={event => { setSearch(event.target.value); setPage(0) }} /></label>
    <label>{text.status}<select value={status} onChange={event => { setStatus(event.target.value); setPage(0) }}>
      <option value="ALL">{text.all}</option><option value="ENABLED">{text.enabled}</option><option value="DISABLED">{text.disabled}</option>
    </select></label>
    <label>{text.type}<select value={type} onChange={event => { setType(event.target.value); setPage(0) }}>
      <option value="ALL">{text.all}</option><option value="PERCENTAGE">{text.percentage}</option><option value="FIXED_PER_UNIT">{text.fixed}</option>
    </select></label>
    <label>{text.order}<select value={order} onChange={event => { setOrder(event.target.value); setPage(0) }}>
      <option value="RETURNED">{text.returned}</option><option value="HIGH">{text.highFirst}</option><option value="LOW">{text.lowFirst}</option>
    </select></label>
    <label>{text.groupMode}<select value={groupMode} onChange={event => { setGroupMode(event.target.value); setPage(0) }}>
      <option value="ALL">{text.all}</option><option value="GROUPED">{text.grouped}</option><option value="UNGROUPED">{text.ungrouped}</option>
    </select></label>
    <label>{text.groupSearch}<input value={groupSearch} onChange={event => { setGroupSearch(event.target.value); setPage(0) }} /></label>
    <p>{text.orderNotice}</p>
    <label>{text.variantFilter}<input value={variant} dir="ltr" aria-invalid={invalidVariant}
      aria-describedby={invalidVariant ? 'rule-variant-filter-help rule-variant-filter-error' : 'rule-variant-filter-help'}
      onChange={event => { setVariant(event.target.value); setPage(0) }} /></label>
    <p id="rule-variant-filter-help">{text.variantNotice}</p>
    {invalidVariant && <p id="rule-variant-filter-error" role="alert">{text.variantError}</p>}
    <button type="button" onClick={() => { setSearch(''); setStatus('ALL'); setType('ALL'); setOrder('RETURNED'); setGroupMode('ALL'); setGroupSearch(''); setVariant(''); setPage(0) }}>{text.reset}</button>
    <button type="button" disabled={!online || rules.isFetching} onClick={() => { setPage(0); setRequiresRefresh(false); void rules.refetch() }}>{text.refresh}</button>
    {requiresRefresh && <p role="status">{text.reconnect}</p>}
    {online && rules.isFetching && <p role="status">{text.loading}</p>}
    {online && rules.isError && <p role="alert">{text.failed}</p>}
    {data && <>
      <p>{text.count}: {filtered.length}</p>
      {invalidVariant ? null : data.length === 0 ? <p>{text.empty}</p> : filtered.length === 0 ? <p>{text.noMatches}</p> : <ul>
        {filtered.slice(currentPage * 20, (currentPage + 1) * 20).map(rule => <li key={rule.id}>
          <strong>{rule.name}</strong> · {text.revision} {rule.revision} · {rule.enabled ? text.enabled : text.disabled} · <bdi dir="ltr">{rule.value}{rule.type === 'PERCENTAGE' ? '%' : ` ${text.perUnit}`}</bdi>
          <p><bdi dir="ltr">{rule.id}</bdi> · {text.priority} {rule.priority} · {text.minimum} <bdi dir="ltr">{rule.minimumQuantity}</bdi></p>
          {rule.stackingGroup !== null && <p>{text.group}: {rule.stackingGroup}</p>}
          <RuleVariantScope key={`${rule.id}:${rule.revision}`} rule={rule} />
          {canManage && <button type="button" disabled={commandBusy} onClick={() => {
            if (!commandBusy && online && rules.isSuccess && rules.fetchStatus === 'idle') onRevise(rule)
          }}>{text.revise}</button>}
          {canManage && onCopy && <button type="button" disabled={commandBusy} onClick={() => {
            if (!commandBusy && navigator.onLine && online && rules.isSuccess && rules.fetchStatus === 'idle') onCopy(rule)
          }}>{text.copy}</button>}
          <button type="button" onClick={() => { if (online && rules.isSuccess && rules.fetchStatus === 'idle') onHistory(rule.id) }}>{text.history}</button>
        </li>)}
      </ul>}
      {filtered.length > 0 && <>
        <button type="button" disabled={currentPage === 0} onClick={() => setPage(currentPage - 1)}>{text.previous}</button>
        <button type="button" disabled={currentPage === lastPage} onClick={() => setPage(currentPage + 1)}>{text.next}</button>
        <p>{text.page} {currentPage + 1}</p>
      </>}
    </>}
  </section>
}
