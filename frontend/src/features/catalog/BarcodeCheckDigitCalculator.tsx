import { useQuery } from '@tanstack/react-query'
import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi } from '../../api/catalog'
import { barcodeCalculationText as text } from '../../locales/en/barcodeCalculation'

const schema = z.object({ digits: z.string(), symbology: z.enum(['EAN_13', 'UPC_A']) })
  .refine(input => (input.symbology === 'EAN_13' ? /^[0-9]{12}$/ : /^[0-9]{11}$/).test(input.digits),
    { path: ['digits'], message: text.invalid })
type Input = z.infer<typeof schema>

export function BarcodeCheckDigitCalculator({ context, online }: { context: BrowserContext; online: boolean }) {
  const [submitted, setSubmitted] = useState<Input | null>(null)
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { digits: '', symbology: 'EAN_13' } })
  const result = useQuery({
    queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId,
      context.authorizationEpoch, 'barcode-check-digit', submitted],
    queryFn: ({ signal }) => catalogApi.completeBarcode(submitted!, context, signal),
    enabled: submitted !== null && online, retry: false, gcTime: 0,
    refetchOnWindowFocus: false, refetchOnReconnect: false,
  })
  const data = online && result.isSuccess && result.fetchStatus === 'idle' ? result.data : null
  return <section aria-labelledby="barcode-calculation-title">
    <h3 id="barcode-calculation-title">{text.title}</h3>
    <p>{text.notice}</p><p>{text.boundary}</p>
    <form onSubmit={form.handleSubmit(input => {
      if (!online) return
      if (submitted?.digits === input.digits && submitted.symbology === input.symbology) void result.refetch()
      else setSubmitted(input)
    })} onChange={() => setSubmitted(null)}>
      <label>{text.format}<select {...form.register('symbology')}>
        <option value="EAN_13">EAN-13</option><option value="UPC_A">UPC-A</option>
      </select></label>
      <label>{text.digits}<input {...form.register('digits')} dir="ltr" inputMode="numeric" maxLength={12}
        aria-invalid={!!form.formState.errors.digits}
        aria-describedby={form.formState.errors.digits ? 'barcode-calculation-error' : undefined} /></label>
      {form.formState.errors.digits && <p id="barcode-calculation-error" role="alert">{form.formState.errors.digits.message}</p>}
      <button type="submit" disabled={!online || result.isFetching}>{text.submit}</button>
    </form>
    {online && submitted && result.isFetching && <p role="status">{text.loading}</p>}
    {online && submitted && result.isError && <p role="alert">{text.unavailable}</p>}
    {data && <article aria-label={text.result}>
      <dl><dt>{text.value}</dt><dd><bdi dir="ltr">{data.value}</bdi></dd>
        <dt>{text.digit}</dt><dd><bdi dir="ltr">{data.value.slice(-1)}</bdi></dd>
        <dt>{text.canonical}</dt><dd><bdi dir="ltr">{data.canonicalGtin14}</bdi></dd></dl>
    </article>}
  </section>
}
