import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi } from '../../api/catalog'
import { setupText as text } from '../../locales/en/catalogSetup'

export type SetupDestination = 'units' | 'tracking'

export function VariantSetupReview({ variantId, context, destinations = {} }: {
  variantId: string
  context: BrowserContext
  destinations?: Partial<Record<SetupDestination, () => void>>
}) {
  const [opened, setOpened] = useState(false)
  const [attentionOnly, setAttentionOnly] = useState(false)
  const [online, setOnline] = useState(() => navigator.onLine)
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update)
    window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const review = useQuery({
    queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId, context.authorizationEpoch, 'variant-setup-review', variantId],
    queryFn: ({ signal }) => catalogApi.reviewVariantSetup(variantId, context, signal),
    enabled: opened && online, retry: false, gcTime: 0, refetchOnWindowFocus: false, refetchOnReconnect: false,
  })
  const data = online && review.isSuccess && review.fetchStatus === 'idle' ? review.data : null
  const checks = data?.checks.filter(check => !attentionOnly || check.status !== 'CONFIGURED') ?? []
  function destination(code: string): SetupDestination | null {
    if (['UNIT_MAPPINGS', 'SALE_UNITS', 'PURCHASE_UNITS'].includes(code)) return 'units'
    if (['TRACKING_POLICY', 'TRACKING_MAPPING_COMPATIBILITY'].includes(code)) return 'tracking'
    return null
  }
  return <section aria-labelledby="variant-setup-review-title" className="catalog-subpanel">
    <h3 id="variant-setup-review-title">{text.title}</h3><p>{text.scope}</p>
    <button type="button" disabled={!online || review.isFetching}
      onClick={() => { if (opened) void review.refetch(); else setOpened(true) }}>{text.open}</button>
    {opened && online && review.isFetching && <p role="status">{text.loading}</p>}
    {opened && online && review.isError && <p role="alert">{text.unavailable}</p>}
    {data && <>
      <p>{text.asOf} <time dateTime={data.asOf}>{data.asOf}</time> · {text.revision} <bdi dir="ltr">{data.version}</bdi></p>
      <p>{text.optional}</p>
      <dl aria-label={text.summary}>
        {Object.entries(text.statuses).map(([status, label]) => <div key={status}>
          <dt>{label}</dt><dd>{data.checks.filter(check => check.status === status).length}</dd>
        </div>)}
      </dl>
      <label><input type="checkbox" checked={attentionOnly} onChange={event => setAttentionOnly(event.target.checked)} />{text.attentionOnly}</label>
      <table aria-label={text.title}>
        <thead><tr><th scope="col">{text.check}</th><th scope="col">{text.result}</th><th scope="col">{text.detail}</th><th scope="col">{text.nextStep}</th></tr></thead>
        <tbody>{checks.map(check => {
          const target = destination(check.code)
          const navigate = target ? destinations[target] : undefined
          return <tr key={check.code}>
            <th scope="row">{text.labels[check.code]}</th><td>{text.statuses[check.status]}</td>
            <td>{text.details[check.code]}{check.issueCode && <p>{text.issues[check.issueCode] ?? text.issueFallback}</p>}</td>
            <td>{check.status === 'CONFIGURED' ? text.saved : <>
              <p>{text.guidance[check.code]}</p>
              {navigate && target && <button type="button" onClick={navigate}>{text.navigate[target]}</button>}
            </>}</td>
          </tr>
        })}</tbody>
      </table>
    </>}
  </section>
}
