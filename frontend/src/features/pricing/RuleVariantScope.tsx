import { useState } from 'react'
import { RuleRevision } from '../../api/pricing'
import { ruleBrowserText as text } from '../../locales/en/ruleBrowser'

export function RuleVariantScope({ rule }: { rule: RuleRevision }) {
  const [open, setOpen] = useState(false); const [includedPage, setIncludedPage] = useState(0); const [excludedPage, setExcludedPage] = useState(0)
  const referenceList = (ids: string[], page: number, setPage: (page: number) => void, included: boolean) => <section aria-label={included ? text.included : text.excluded}>
    <h4>{included ? text.included : text.excluded} ({ids.length})</h4>
    {ids.length === 0 ? <p>{included ? text.allVariants : text.noExclusions}</p> : <>
      <ul>{ids.slice(page * 20, (page + 1) * 20).map(id => <li key={id}><bdi dir="ltr">{id}</bdi></li>)}</ul>
      <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>{included ? text.previousIncluded : text.previousExcluded}</button>
      <button type="button" disabled={(page + 1) * 20 >= ids.length} onClick={() => setPage(page + 1)}>{included ? text.nextIncluded : text.nextExcluded}</button>
    </>}
  </section>
  return <div>
    <button type="button" aria-label={`${text.scope} ${rule.id}`} aria-expanded={open} onClick={() => {
      setOpen(!open); setIncludedPage(0); setExcludedPage(0)
    }}>{text.scope}</button>
    {open && <><p>{text.scopeNotice}</p>
      {referenceList(rule.includedVariantIds, includedPage, setIncludedPage, true)}
      {referenceList(rule.excludedVariantIds, excludedPage, setExcludedPage, false)}
    </>}
  </div>
}
