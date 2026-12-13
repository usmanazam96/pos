import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery } from '@tanstack/react-query'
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

export function DraftBarcodeLookup({ context, online, onOpenVariant, navigationDisabled = false }: {
  context: BrowserContext; online: boolean; onOpenVariant?: (id: string) => void; navigationDisabled?: boolean
}) {
  const [submitted, setSubmitted] = useState<Input | null>(null)
  const form = useForm<Input>({ resolver: zodResolver(schema), defaultValues: { rawValue: '', symbology: 'EAN_13' } })
  const result = useQuery({
    queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId,
      context.authorizationEpoch, 'draft-barcode-lookup', submitted],
    queryFn: ({ signal }) => catalogApi.lookupDraftBarcode(submitted!, context, signal),
    enabled: submitted !== null && online, retry: false, gcTime: 0,
    refetchOnWindowFocus: false, refetchOnReconnect: false,
  })
  const data = online && result.isSuccess && result.fetchStatus === 'idle' ? result.data : null
  const error = result.error instanceof CatalogApiError ? result.error : null
  return <section aria-labelledby="barcode-lookup-title">
    <h3 id="barcode-lookup-title">{text.lookupTitle}</h3><p>{text.lookupNotice}</p>
    <form onSubmit={form.handleSubmit(input => {
      if (!online) return
      if (submitted?.rawValue === input.rawValue && submitted.symbology === input.symbology) void result.refetch()
      else setSubmitted(input)
    })} onChange={() => setSubmitted(null)}>
      <label>{text.lookupFormat}<select {...form.register('symbology')}>
        <option value="EAN_13">EAN-13</option><option value="UPC_A">UPC-A</option>
      </select></label>
      <label>{text.lookupValue}<input {...form.register('rawValue')} dir="ltr" inputMode="numeric" maxLength={13}
        aria-invalid={!!form.formState.errors.rawValue}
        aria-describedby={form.formState.errors.rawValue ? 'barcode-lookup-error' : undefined} /></label>
      {form.formState.errors.rawValue && <p id="barcode-lookup-error" role="alert">{form.formState.errors.rawValue.message}</p>}
      <button disabled={!online || result.isFetching}>{text.lookupSubmit}</button>
    </form>
    {submitted && online && result.isFetching && <p role="status">{text.lookupLoading}</p>}
    {submitted && online && result.isError && <p role="alert">
      {error?.status === 404 ? text.lookupMissing : error?.code === 'INVALID_CHECK_DIGIT' ? text.checksum : text.lookupFailed}
    </p>}
    {data && <article aria-label={text.lookupResult}>
      {data.productNames.en && <p lang="en" dir="ltr">{data.productNames.en}</p>}
      {data.productNames.ur && <p lang="ur" dir="rtl">{data.productNames.ur}</p>}
      {data.assignment.status === 'RETIRED' && <p role="status">{text.lookupRetired}</p>}
      <dl>
        <dt>{text.productSku}</dt><dd><bdi dir="ltr">{data.productSku}</bdi></dd>
        <dt>{text.productId}</dt><dd><bdi dir="ltr">{data.productId}</bdi></dd>
        <dt>{text.variantSku}</dt><dd><bdi dir="ltr">{data.variantSku}</bdi></dd>
        <dt>{text.variantId}</dt><dd><bdi dir="ltr">{data.assignment.variantId}</bdi></dd>
        <dt>{text.assignedUnit}</dt><dd><bdi dir="ltr">{data.assignment.unitId}</bdi></dd>
        <dt>{text.capturedFactor}</dt><dd><bdi dir="ltr">{data.assignment.baseFactor}</bdi></dd>
        <dt>{text.assignmentStatus}</dt><dd>{data.assignment.status}</dd>
      </dl>
      {onOpenVariant && <>
        <p>{text.openVariantNotice}</p>
        <button type="button" disabled={navigationDisabled || !online} onClick={() => {
          if (!navigationDisabled && online) onOpenVariant(data.assignment.variantId)
        }}>{text.openVariant}</button>
      </>}
    </article>}
  </section>
}
