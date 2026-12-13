import { useQuery } from '@tanstack/react-query'
import { FormEvent, useEffect, useState } from 'react'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { pricingApi, PricingApiError } from '../../api/pricing'
import { PricingPreviewBreakdown } from './PricingPreviewBreakdown'
import { savedPreviewText as text } from '../../locales/en/pricing'
import { simulationEditorText } from '../../locales/en/simulationEditor'

export function SavedSimulationLookup({ context, canInspectPrices = false }: { context: BrowserContext; canInspectPrices?: boolean }) {
  const [input, setInput] = useState('')
  const [snapshotId, setSnapshotId] = useState('')
  const [invalid, setInvalid] = useState(false)
  const [online, setOnline] = useState(() => navigator.onLine)
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const snapshot = useQuery({
    queryKey: ['pricing', 'saved-simulation', context.userId, context.businessId,
      context.activeBranchId, context.authorizationEpoch, snapshotId],
    queryFn: async ({ signal }) => {
      const result = await pricingApi.evaluation(snapshotId, signal)
      if (result.branchId !== context.activeBranchId) throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      return result
    },
    enabled: snapshotId !== '' && online,
    retry: false,
    gcTime: 0,
    refetchOnWindowFocus: false, refetchOnReconnect: false,
  })

  const open = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!online) return
    const parsed = z.uuid().safeParse(input.trim())
    setInvalid(!parsed.success)
    if (!parsed.success) return
    if (snapshotId === parsed.data) void snapshot.refetch()
    else setSnapshotId(parsed.data)
  }

  const preview = online && snapshot.isSuccess && snapshot.fetchStatus === 'idle' ? snapshot.data : null

  return <section aria-labelledby="saved-simulation-title">
    <h2 id="saved-simulation-title">{text.title}</h2>
    <p>{text.description}</p>
    <form onSubmit={open}>
      <label>{text.id}<input required dir="ltr" value={input}
        aria-invalid={invalid} aria-describedby={invalid ? 'snapshot-id-error' : undefined}
        onChange={event => { setInput(event.target.value); setSnapshotId(''); setInvalid(false) }} /></label>
      {invalid && <p id="snapshot-id-error" role="alert">{text.invalid}</p>}
      <button type="submit" disabled={!online || snapshot.isFetching}>{text.open}</button>
    </form>
    {snapshotId && online && snapshot.isFetching && <p role="status">{text.loading}</p>}
    {snapshotId && online && snapshot.isError && <p role="alert">{text.unavailable}</p>}
    {preview && <article aria-label="Recovered pricing preview">
      <p>{simulationEditorText.recordedTime}: <time dateTime={preview.businessTime}>{preview.businessTime}</time></p>
      <p>{text.snapshot} <bdi dir="ltr">{preview.id}</bdi></p>
      <p>{text.digest} <bdi dir="ltr">{preview.digest}</bdi></p>
      <p>{text.created} <time dateTime={preview.createdAt}>{preview.createdAt}</time></p>
      <p>{text.notice}</p>
      <dl>
        <dt>{text.subtotal}</dt><dd><bdi dir="ltr">{preview.evaluation.subtotal}</bdi></dd>
        <dt>{text.discount}</dt><dd><bdi dir="ltr">{preview.evaluation.discountTotal}</bdi></dd>
        <dt>{text.discountedSubtotal}</dt><dd><bdi dir="ltr">{preview.evaluation.discountedSubtotal}</bdi></dd>
      </dl>
      <PricingPreviewBreakdown key={preview.id} preview={preview} scheduleContext={canInspectPrices ? context : undefined} />
      <p>{preview.authority}</p>
    </article>}
  </section>
}
