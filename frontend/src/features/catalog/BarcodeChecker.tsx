import { useQuery } from '@tanstack/react-query'
import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { barcodeText as text } from '../../locales/en/barcodes'

const schema = z.object({ rawValue: z.string(), symbology: z.enum(['EAN_13', 'UPC_A']) })
  .refine(input => (input.symbology === 'EAN_13' ? /^[0-9]{13}$/ : /^[0-9]{12}$/).test(input.rawValue),
    { path: ['rawValue'], message: text.invalid })
type Input = z.infer<typeof schema>

export function BarcodeChecker({ context, online }: { context: BrowserContext; online: boolean }) {
  const [submitted, setSubmitted] = useState<Input | null>(null)
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { rawValue: '', symbology: 'EAN_13' } })
  const result = useQuery({
    queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId,
      context.authorizationEpoch, 'barcode-validation', submitted],
    queryFn: ({ signal }) => catalogApi.validateBarcode(submitted!, context, signal),
    enabled: submitted !== null && online,
    retry: false, gcTime: 0,
    refetchOnWindowFocus: false, refetchOnReconnect: false,
  })
  const submit = (input: Input) => {
    if (!online) return
    if (submitted?.rawValue === input.rawValue && submitted.symbology === input.symbology) void result.refetch()
    else setSubmitted(input)
  }
  const data = online && result.isSuccess && result.fetchStatus === 'idle' ? result.data : null

  return <section aria-labelledby="barcode-checker-title">
    <h2 id="barcode-checker-title">{text.title}</h2>
    <p>{text.notice}</p><p>{text.boundary}</p>
    <form onSubmit={form.handleSubmit(submit)} onChange={() => setSubmitted(null)}>
      <label>{text.format}<select {...form.register('symbology')}>
        <option value="EAN_13">EAN-13</option><option value="UPC_A">UPC-A</option>
      </select></label>
      <label>{text.value}<input {...form.register('rawValue')} dir="ltr" inputMode="numeric" maxLength={13}
        aria-invalid={!!form.formState.errors.rawValue}
        aria-describedby={form.formState.errors.rawValue ? 'barcode-input-error' : undefined} /></label>
      {form.formState.errors.rawValue && <p id="barcode-input-error" role="alert">{form.formState.errors.rawValue.message}</p>}
      <button type="submit" disabled={!online || result.isFetching}>{text.submit}</button>
    </form>
    {online && submitted && result.isFetching && <p role="status">{text.loading}</p>}
    {online && submitted && result.isError && <p role="alert">
      {result.error instanceof CatalogApiError && result.error.code === 'INVALID_CHECK_DIGIT' ? text.checksum : text.unavailable}
    </p>}
    {data && <div role="status"><p>{text.valid}</p>
      <p>{text.canonical}: <bdi dir="ltr">{data.canonicalGtin14}</bdi></p>
    </div>}
  </section>
}
