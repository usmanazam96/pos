import { useState } from 'react'
import { SavedEvaluation } from '../../api/pricing'
import { previewBreakdownText as text } from '../../locales/en/previewBreakdown'

export function CapturedRuleRevisions({ preview }: { preview: SavedEvaluation }) {
  const [open, setOpen] = useState(false); const [page, setPage] = useState(0); const [search, setSearch] = useState('')
  const filtered = preview.ruleRevisionIds.filter(rule => rule.id.toLowerCase().includes(search.trim().toLowerCase()))
  const currentPage = Math.min(page, Math.max(0, Math.ceil(filtered.length / 20) - 1))
  return <section aria-label={text.capturedRules}>
    <button type="button" aria-expanded={open} onClick={() => { setOpen(!open); setPage(0); setSearch('') }}>{text.capturedRules}</button>
    {open && <><p>{text.capturedNotice}</p>
      <label>{text.ruleSearch}<input value={search} onChange={event => { setSearch(event.target.value); setPage(0) }} /></label>
      <p>{text.ruleCount}: {filtered.length}</p>
      {preview.ruleRevisionIds.length === 0 ? <p>{text.noCapturedRules}</p> : filtered.length === 0 ? <p>{text.noRuleMatches}</p> : <>
        <table aria-label={text.capturedRules}><thead><tr><th scope="col">{text.rule}</th><th scope="col">{text.ruleRevision}</th></tr></thead>
          <tbody>{filtered.slice(currentPage * 20, (currentPage + 1) * 20).map(rule => <tr key={`${rule.id}:${rule.revision}`}>
            <th scope="row"><bdi dir="ltr">{rule.id}</bdi></th><td>{rule.revision}</td></tr>)}</tbody></table>
        <button type="button" disabled={currentPage === 0} onClick={() => setPage(currentPage - 1)}>{text.previousCaptured}</button>
        <button type="button" disabled={(currentPage + 1) * 20 >= filtered.length} onClick={() => setPage(currentPage + 1)}>{text.nextCaptured}</button>
      </>}
    </>}
  </section>
}
