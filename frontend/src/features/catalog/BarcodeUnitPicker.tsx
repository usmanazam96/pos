import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { catalogApi, CatalogApiError } from '../../api/catalog'
import { barcodeUnitPickerText as text } from '../../locales/en/barcodeUnitPicker'

export function BarcodeUnitPicker({ context, variantId, productId, verified, online, disabled, value, onSelect }: {
  context: BrowserContext; variantId: string; productId: string; verified: boolean; online: boolean;
  disabled: boolean; value: string; onSelect: (unitId: string) => void
}) {
  const [opened, setOpened] = useState(false)
  const options = useQuery({ queryKey: ['catalog', context.userId, context.businessId, context.activeBranchId,
    context.authorizationEpoch, 'barcode-unit-choices', variantId, productId],
    queryFn: async ({ signal }) => {
      const result = await catalogApi.packHierarchy(variantId, context, signal)
      if (result.data.productId !== productId) throw new CatalogApiError(502, 'INVALID_CATALOG_RESPONSE')
      return result.data.units
    }, enabled: opened && verified && online && !disabled, retry: false, gcTime: 0,
    refetchOnWindowFocus: false, refetchOnReconnect: false })
  const ready = opened && verified && online && !disabled && options.isSuccess && options.fetchStatus === 'idle'
  return <div className="catalog-subpanel">
    <button type="button" disabled={!verified || !online || disabled} aria-expanded={opened}
      aria-controls="barcode-unit-choices" onClick={() => setOpened(!opened)}>{opened ? text.close : text.open}</button>
    {opened && <section id="barcode-unit-choices" aria-label={text.title}>
      <p>{text.notice}</p>
      <button type="button" disabled={!verified || !online || disabled || options.isFetching}
        onClick={() => { void options.refetch() }}>{text.refresh}</button>
      {verified && online && !disabled && options.isFetching && <p role="status">{text.loading}</p>}
      {verified && online && !disabled && options.isError && <p role="alert">{text.failed}</p>}
      {ready && (options.data.length === 0 ? <p>{text.empty}</p> : <ul>{options.data.map(unit => <li key={unit.unitId}>
        <strong><bdi dir="ltr">{unit.code}</bdi></strong> · <bdi dir="ltr">{unit.unitId}</bdi>
        <p>{text.factor}: <bdi dir="ltr">{unit.baseFactor}</bdi> · {unit.active ? text.active : text.inactive}</p>
        {unit.unitId === value && <p>{text.selected}</p>}
        <button type="button" disabled={!unit.active} onClick={() => {
          if (!ready || !unit.active) return
          onSelect(unit.unitId); setOpened(false)
        }}>{text.select}</button>
      </li>)}</ul>)}
    </section>}
  </div>
}
