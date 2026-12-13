import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, RuleRevision } from '../../api/pricing'
import { ruleHistoryText as text } from '../../locales/en/ruleHistory'

type Field = keyof typeof text.fields
const fields = Object.keys(text.fields) as Field[]
function valueText(value: RuleRevision[Field]) {
  if (value === null) return text.unset
  if (typeof value === 'boolean') return value ? text.yes : text.no
  if (Array.isArray(value)) return value.length ? value.join('\n') : text.emptyList
  return value === '' ? text.emptyText : String(value)
}

export function RuleRevisionHistory({ context, ruleId }: { context: BrowserContext; ruleId: string }) {
  const [online, setOnline] = useState(() => navigator.onLine)
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<number | null>(null)
  const [matchingHidden, setMatchingHidden] = useState(false)
  const [search, setSearch] = useState('')
  const [baseline, setBaseline] = useState('PREVIOUS')
  const [order, setOrder] = useState('OLDEST')
  const reviewHeading = useRef<HTMLParagraphElement>(null)
  useEffect(() => { if (selected !== null) reviewHeading.current?.focus() }, [selected])
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const query = useQuery({ queryKey: ['pricing', 'rule-history', context.userId, context.businessId,
    context.activeBranchId, context.authorizationEpoch, ruleId], queryFn: ({ signal }) => pricingApi.history(ruleId, signal),
    enabled: online, retry: false, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false })
  const revisions = online && query.isSuccess && query.fetchStatus === 'idle' ? [...query.data].sort((a, b) => a.revision - b.revision) : null
  const target = revisions?.find(item => item.revision === selected)
  const prior = target ? revisions?.find(item => item.revision === (baseline === 'PREVIOUS' ? target.revision - 1 : Number(baseline))
    && item.revision < target.revision) : undefined
  const needle = search.trim().toLowerCase()
  const filtered = (revisions?.filter(item => !needle || item.name.toLowerCase().includes(needle) || String(item.revision) === needle) ?? [])
    .sort((a, b) => order === 'NEWEST' ? b.revision - a.revision : a.revision - b.revision)
  const targetIndex = filtered.findIndex(item => item.revision === selected)
  const currentPage = Math.min(page, Math.max(0, Math.ceil(filtered.length / 20) - 1))
  const visible = fields.filter(field => !matchingHidden || !prior || JSON.stringify(prior[field]) !== JSON.stringify(target?.[field]))
  const changePage = (next: number) => { setPage(next); setSelected(null); setMatchingHidden(false); setBaseline('PREVIOUS') }
  const reviewMatch = (index: number) => {
    const revision = filtered[index]
    if (!revision) return
    setSelected(revision.revision); setPage(Math.floor(index / 20)); setMatchingHidden(false); setBaseline('PREVIOUS')
  }
  return <section aria-label={text.title}>
    <h3>{text.heading}</h3><p>{text.notice}</p><p>{text.window}</p>
    <button type="button" disabled={!online || query.isFetching} onClick={() => {
      changePage(0); void query.refetch()
    }}>{text.refresh}</button>
    {online && query.isFetching && <p role="status">{text.loading}</p>}
    {online && query.isError && <p role="alert">{text.failed}</p>}
    <label>{text.search}<input value={search} onChange={event => { setSearch(event.target.value); changePage(0) }} /></label>
    <button type="button" onClick={() => { setSearch(''); changePage(0) }}>{text.resetSearch}</button>
    <label>{text.order}<select value={order} onChange={event => { setOrder(event.target.value); changePage(0) }}>
      <option value="OLDEST">{text.oldest}</option><option value="NEWEST">{text.newest}</option>
    </select></label>
    {revisions && (revisions.length === 0 ? <p>{text.empty}</p> : <>
      <p>{text.matchCount}: {filtered.length} / {revisions.length}</p>
      {filtered.length === 0 && <p>{text.noMatches}</p>}
      <ul>{filtered.slice(currentPage * 20, (currentPage + 1) * 20).map(revision => <li key={revision.revision}>
        <span>{revision.name} · {text.revision} {revision.revision} · <time dateTime={revision.createdAt}>{revision.createdAt}</time></span>
        <button type="button" aria-label={`${text.inspect} ${revision.revision}`} onClick={() => reviewMatch(filtered.findIndex(item => item.revision === revision.revision))}>{text.inspect}</button>
      </li>)}</ul>
      <button type="button" disabled={currentPage === 0} onClick={() => changePage(currentPage - 1)}>{text.previous}</button>
      <button type="button" disabled={(currentPage + 1) * 20 >= filtered.length} onClick={() => changePage(currentPage + 1)}>{text.next}</button>
      <p>{text.page} {currentPage + 1}</p>
    </>)}
    {target && <div>
      <p ref={reviewHeading} tabIndex={-1}>{text.revision} {target.revision} · <time dateTime={target.createdAt}>{target.createdAt}</time></p>
      <button type="button" disabled={targetIndex <= 0} onClick={() => reviewMatch(targetIndex - 1)}>{text.previousMatch}</button>
      <button type="button" disabled={targetIndex < 0 || targetIndex >= filtered.length - 1} onClick={() => reviewMatch(targetIndex + 1)}>{text.nextMatch}</button>
      <p>{text.navigationNotice}</p>
      <p>{prior ? `${text.revision} ${prior.revision} → ${target.revision}` : target.revision === 0 ? text.initial : text.missing}</p>
      <label>{text.baseline}<select value={baseline} onChange={event => { setBaseline(event.target.value); setMatchingHidden(false) }}>
        <option value="PREVIOUS">{text.immediate}</option>
        {revisions?.filter(item => item.revision < target.revision).map(item => <option key={item.revision} value={String(item.revision)}>{text.revision} {item.revision}</option>)}
      </select></label>
      {baseline !== 'PREVIOUS' && <p>{text.baselineNotice}</p>}
      <label><input type="checkbox" checked={matchingHidden} onChange={event => setMatchingHidden(event.target.checked)} />{text.filter}</label>
      <div className="pricing-preview-scroll" tabIndex={0} role="region" aria-label={text.comparison}>
        <table aria-label={text.comparison}><thead><tr><th scope="col">{text.field}</th><th scope="col">{baseline === 'PREVIOUS' ? text.before : text.baselineValue}</th><th scope="col">{text.after}</th></tr></thead>
          <tbody>{visible.map(field => <tr key={field}><th scope="row">{text.fields[field]}</th>
            <td><pre className="pricing-rule-field" dir="auto" tabIndex={field === 'includedVariantIds' || field === 'excludedVariantIds' ? 0 : undefined}>{prior ? valueText(prior[field]) : target.revision === 0 ? text.absent : text.unknown}</pre></td>
            <td><pre className="pricing-rule-field" dir="auto" tabIndex={field === 'includedVariantIds' || field === 'excludedVariantIds' ? 0 : undefined}>{valueText(target[field])}</pre></td></tr>)}</tbody>
        </table>
      </div>
      {visible.length === 0 && <p>{text.same}</p>}
    </div>}
  </section>
}
