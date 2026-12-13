import { Fragment, useState } from 'react'
import { SavedEvaluation } from '../../api/pricing'
import { previewBreakdownText as text } from '../../locales/en/previewBreakdown'
import { CapturedRuleRevisions } from './CapturedRuleRevisions'
import { PricingSnapshotContext } from './PricingSnapshotContext'
import { BrowserContext } from '../../api/browserSession'
import { PriceScheduleInspector } from './PriceScheduleInspector'

export function PricingPreviewBreakdown({ preview, scheduleContext }: { preview: SavedEvaluation; scheduleContext?: BrowserContext }) {
  const [inspectedPrice, setInspectedPrice] = useState<{ id: string; sequence: number } | null>(null)
  const [expanded, setExpanded] = useState(''); const [page, setPage] = useState(0)
  const [search, setSearch] = useState(''); const [linePage, setLinePage] = useState(0)
  const filtered = preview.evaluation.lines.filter(line => !search.trim() || line.variantId.toLowerCase().includes(search.trim().toLowerCase())
    || line.lineId.toLowerCase().includes(search.trim().toLowerCase()))
  const currentLinePage = Math.min(linePage, Math.max(0, Math.ceil(filtered.length / 20) - 1))
  const captures = new Map(preview.prices.map(capture => [capture.lineId, capture]))
  return <section>
    <h3>{text.title}</h3><p>{text.notice}</p>
    <PricingSnapshotContext key={`context:${preview.id}`} preview={preview} />
    <CapturedRuleRevisions key={preview.id} preview={preview} />
    <label>{text.lineSearch}<input value={search} onChange={event => { setSearch(event.target.value); setLinePage(0); setExpanded(''); setPage(0) }} /></label>
    <p>{text.lineCount}: {filtered.length} / {preview.evaluation.lines.length}. {text.filteredNotice}</p>
    {preview.evaluation.lines.length === 0 ? <p>{text.empty}</p> : filtered.length === 0 ? <p>{text.noLineMatches}</p> : <div className="pricing-preview-scroll" role="region" aria-label={text.title} tabIndex={0}>
      <table aria-label={text.title}><thead><tr><th scope="col">{text.variant}</th><th scope="col">{text.quantity}</th><th scope="col">{text.price}</th>
        <th scope="col">{text.gross}</th><th scope="col">{text.discount}</th><th scope="col">{text.subtotal}</th><th scope="col">{text.details}</th></tr></thead>
        <tbody>{filtered.slice(currentLinePage * 20, (currentLinePage + 1) * 20).map(line => {
          const capture = captures.get(line.lineId)
          const allocations = Object.entries(line.ruleDiscounts).sort(([left], [right]) => left.localeCompare(right))
          const opened = expanded === line.lineId
          return <Fragment key={line.lineId}><tr>
            <th scope="row"><bdi dir="ltr">{line.variantId}</bdi></th>
            {[line.quantity, line.unitPrice, line.grossAmount, line.discountAmount, line.discountedSubtotal].map((value, index) => <td key={index}><bdi dir="ltr">{value}</bdi></td>)}
            <td><button type="button" aria-label={`${opened ? text.close : text.review} ${line.lineId}`} aria-expanded={opened} onClick={() => { setExpanded(opened ? '' : line.lineId); setPage(0) }}>{opened ? text.close : text.review}</button></td>
          </tr>{opened && <tr><td colSpan={7}>
            <dl><dt>{text.line}</dt><dd><bdi dir="ltr">{line.lineId}</bdi></dd>
              {capture && <><dt>{text.priceRef}</dt><dd><bdi dir="ltr">{capture.priceId}</bdi></dd>
                {scheduleContext && <><dt>{text.inspectPrice}</dt><dd><button type="button" aria-label={`${text.inspectPrice} ${capture.priceId}`}
                  onClick={() => { if (navigator.onLine) setInspectedPrice(previous => ({ id: capture.priceId, sequence: (previous?.sequence ?? 0) + 1 })) }}>{text.inspectPrice}</button></dd></>}
                <dt>{text.priceVersion}</dt><dd>{capture.priceVersion}</dd>
                <dt>{text.mappingRef}</dt><dd><bdi dir="ltr">{capture.mappingId}</bdi></dd>
                <dt>{text.mappingVersion}</dt><dd>{capture.mappingVersion}</dd>
                <dt>{text.inclusive}</dt><dd>{capture.taxInclusive ? text.yes : text.no}</dd>
                <dt>{text.until}</dt><dd>{capture.priceValidUntil ? <time dateTime={capture.priceValidUntil}>{capture.priceValidUntil}</time> : text.openEnded}</dd></>}
            </dl>{!capture && <p>{text.missing}</p>}
            <h4>{text.allocations}</h4>
            {allocations.length === 0 ? <p>{text.noAllocations}</p> : <>
              <table aria-label={text.allocations}><thead><tr><th scope="col">{text.rule}</th><th scope="col">{text.amount}</th></tr></thead>
                <tbody>{allocations.slice(page * 20, (page + 1) * 20).map(([rule, amount]) => <tr key={rule}><th scope="row"><bdi dir="ltr">{rule}</bdi></th><td><bdi dir="ltr">{amount}</bdi></td></tr>)}</tbody></table>
              <button type="button" disabled={page === 0} onClick={() => setPage(value => value - 1)}>{text.previous}</button>
              <button type="button" disabled={(page + 1) * 20 >= allocations.length} onClick={() => setPage(value => value + 1)}>{text.next}</button>
              <p>{text.page} {page + 1}</p>
            </>}
          </td></tr>}</Fragment>
        })}</tbody>
      </table>
    </div>}
    {filtered.length > 0 && <>
      <button type="button" disabled={currentLinePage === 0} onClick={() => { setLinePage(currentLinePage - 1); setExpanded(''); setPage(0) }}>{text.previousLines}</button>
      <button type="button" disabled={(currentLinePage + 1) * 20 >= filtered.length} onClick={() => { setLinePage(currentLinePage + 1); setExpanded(''); setPage(0) }}>{text.nextLines}</button>
      <p>{text.linePage} {currentLinePage + 1}</p>
    </>}
    {scheduleContext && inspectedPrice && <><p>{text.inspectNotice}</p><PriceScheduleInspector
      key={`${scheduleContext.userId}:${scheduleContext.businessId}:${scheduleContext.activeBranchId}:${scheduleContext.authorizationEpoch}:${inspectedPrice.sequence}`}
      context={scheduleContext} initialId={inspectedPrice.id} /></>}
  </section>
}
