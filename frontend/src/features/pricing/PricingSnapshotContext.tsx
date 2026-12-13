import { useEffect, useState } from 'react'
import { SavedEvaluation } from '../../api/pricing'
import { previewBreakdownText as text } from '../../locales/en/previewBreakdown'

export function PricingSnapshotContext({ preview }: { preview: SavedEvaluation }) {
  const [now, setNow] = useState(Date.now)
  const [expanded, setExpanded] = useState(false)
  useEffect(() => {
    const update = () => setNow(Date.now())
    const timer = window.setInterval(update, 1000)
    window.addEventListener('focus', update)
    return () => { window.clearInterval(timer); window.removeEventListener('focus', update) }
  }, [])
  const expires = Date.parse(preview.expiresAt)
  const created = Date.parse(preview.createdAt)
  const unknown = !Number.isFinite(expires) || !Number.isFinite(created) || expires <= created || now < created
  return <section aria-label={text.snapshotContext}>
    <p role="status">{unknown ? text.expiryUnknown : now >= expires ? text.expired : text.notExpired}</p>
    <p>{text.clockNotice}</p>
    <p>{text.expiryAt}: <time dateTime={preview.expiresAt}>{preview.expiresAt}</time></p>
    <button type="button" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>{text.sourceContext}</button>
    {expanded && <><p>{text.sourceNotice}</p><dl>
      <dt>{text.sourceType}</dt><dd>{preview.sourceType}</dd>
      <dt>{text.sourceId}</dt><dd><bdi dir="ltr">{preview.sourceId}</bdi></dd>
      <dt>{text.sourceVersion}</dt><dd>{preview.sourceVersion}</dd>
      <dt>{text.basis}</dt><dd>{preview.basis}</dd>
      <dt>{text.branchId}</dt><dd><bdi dir="ltr">{preview.branchId}</bdi></dd>
    </dl></>}
  </section>
}
