import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { FormEvent, useEffect, useMemo, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { VariantTrackingInput, VariantUnitInput, catalogApi } from '../../api/catalog'
import { catalogMessages as messages } from '../../locales/en/catalog'
import { MasterReferencePicker } from './MasterReferencePicker'
import { VariantSetupReview } from './VariantSetupReview'
import { UnitConversionCalculator } from './UnitConversionCalculator'
import { VariantDetailsPanel } from './VariantDetailsPanel'
import { variantDetailText } from '../../locales/en/variantDetails'
import { PackHierarchyPanel } from './PackHierarchyPanel'
import { packText } from '../../locales/en/packHierarchy'
import { useCatalogCommands } from './useCatalogCommands'

const uuidSchema = z.uuid()
const decimalSchema = z.string().regex(/^[0-9]{1,14}(\.[0-9]{1,6})?$/).refine(value => Number(value) > 0)
const explicitBoolean = z.enum(['true', 'false', '']).refine((value): value is 'true' | 'false' => value !== '', 'Choose explicitly')
const mappingSchema = z.object({
  unitId: uuidSchema,
  baseFactor: decimalSchema,
  saleAllowed: explicitBoolean.transform(value => value === 'true'),
  purchaseAllowed: explicitBoolean.transform(value => value === 'true'),
  wholePackOnly: explicitBoolean.transform(value => value === 'true'),
  reason: z.string().trim().min(1).max(500),
})
type MappingInput = z.input<typeof mappingSchema>
const trackingSchema = z.object({
  baseKind: z.enum(['PIECE', 'MASS', 'VOLUME', 'LENGTH', 'PACK']),
  trackingMode: z.enum(['NONE', 'LOT', 'SERIAL', 'LOT_AND_SERIAL']),
  expiryRequired: explicitBoolean.transform(value => value === 'true'),
  shelfLifeDays: z.string().regex(/^$|^[1-9][0-9]{0,4}$/).transform(value => value ? Number(value) : null),
  minimumRemainingDays: z.string().regex(/^[0-9]{1,5}$/).transform(Number),
  nearExpiryDays: z.string().regex(/^[0-9]{1,5}$/).transform(Number),
  variableWeight: explicitBoolean.transform(value => value === 'true'),
  reason: z.string().trim().min(1).max(500),
})
type TrackingFormInput = z.input<typeof trackingSchema>
const previewSchema = z.object({ unitId: uuidSchema, quantity: decimalSchema })
type PreviewInput = z.infer<typeof previewSchema>
type PreviewRequest = { variantId: string; input: PreviewInput; signal: AbortSignal }

interface VariantWorkspaceProps {
  context: BrowserContext
  canRead: boolean
  canManage: boolean
  canManageUnits: boolean
  commands: ReturnType<typeof useCatalogCommands>
  initialVariantId: string
  reloadToken: number
}

export function VariantWorkspace({ context, canRead, canManage, canManageUnits, commands, initialVariantId, reloadToken }: VariantWorkspaceProps) {
  const queryClient = useQueryClient()
  const mappingHeading = useRef<HTMLHeadingElement>(null)
  const trackingHeading = useRef<HTMLHeadingElement>(null)
  const [variantIdInput, setVariantIdInput] = useState(initialVariantId)
  const [variantId, setVariantId] = useState(initialVariantId)
  const [variantIdError, setVariantIdError] = useState('')
  const [detailsDirty, setDetailsDirty] = useState(false)
  const [packDirty, setPackDirty] = useState(false)
  const [mappingBaselineEtag, setMappingBaselineEtag] = useState<string | null>(null)
  const [trackingBaselineEtag, setTrackingBaselineEtag] = useState<string | null>(null)
  const [ownReloadToken, setOwnReloadToken] = useState(0)
  const [previewVariantId, setPreviewVariantId] = useState('')
  const previewController = useRef<AbortController | null>(null)
  const appliedMappingBaseline = useRef<{ variantId: string; reloadToken: number; ownReloadToken: number } | null>(null)
  const appliedTrackingBaseline = useRef<{ variantId: string; reloadToken: number; ownReloadToken: number } | null>(null)
  const scope = useMemo(() => [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch],
    [context.activeBranchId, context.authorizationEpoch, context.businessId, context.userId])
  const variant = useQuery({
    queryKey: ['catalog', ...scope, 'variant', variantId],
    queryFn: ({ signal }) => catalogApi.getVariant(variantId, context, signal),
    enabled: canRead && variantId.length > 0, retry: false, gcTime: 0,
  })
  const productId = variant.data?.data.productId ?? ''
  const product = useQuery({
    queryKey: ['catalog', ...scope, 'product', productId],
    queryFn: ({ signal }) => catalogApi.getProduct(productId, context, signal),
    enabled: canRead && productId.length > 0, retry: false, gcTime: 0,
  })
  const units = useQuery({
    queryKey: ['catalog', ...scope, 'variant-units', variantId],
    queryFn: ({ signal }) => catalogApi.getVariantUnits(variantId, context, signal),
    enabled: canRead && variantId.length > 0, retry: false, gcTime: 0,
  })
  const tracking = useQuery({
    queryKey: ['catalog', ...scope, 'variant-tracking', variantId],
    queryFn: ({ signal }) => catalogApi.getVariantTracking(variantId, context, signal),
    enabled: canRead && variantId.length > 0, retry: false, gcTime: 0,
  })
  const preview = useMutation({
    mutationFn: ({ variantId: targetVariantId, input, signal }: PreviewRequest) =>
      catalogApi.previewConversion(targetVariantId, input.unitId, input.quantity, context, signal),
    retry: false,
  })
  const mappingForm = useForm<MappingInput, unknown, VariantUnitInput>({ resolver: zodResolver(mappingSchema), defaultValues: {
    unitId: '', baseFactor: '', saleAllowed: '', purchaseAllowed: '', wholePackOnly: '', reason: '',
  } })
  const trackingForm = useForm<TrackingFormInput, unknown, VariantTrackingInput>({ resolver: zodResolver(trackingSchema), defaultValues: {
    baseKind: undefined, trackingMode: undefined, expiryRequired: '', shelfLifeDays: '',
    minimumRemainingDays: '', nearExpiryDays: '', variableWeight: '', reason: '',
  } })
  const previewForm = useForm<PreviewInput>({ resolver: zodResolver(previewSchema), defaultValues: { unitId: '', quantity: '' } })

  useEffect(() => {
    if (initialVariantId) {
      setVariantIdInput(initialVariantId)
      setVariantId(initialVariantId)
    }
  }, [initialVariantId])
  useEffect(() => {
    mappingForm.reset({ unitId: '', baseFactor: '', saleAllowed: '', purchaseAllowed: '', wholePackOnly: '', reason: '' })
    trackingForm.reset({ baseKind: undefined, trackingMode: undefined, expiryRequired: '', shelfLifeDays: '',
      minimumRemainingDays: '', nearExpiryDays: '', variableWeight: '', reason: '' })
    setMappingBaselineEtag(null)
    setTrackingBaselineEtag(null)
    appliedMappingBaseline.current = null
    appliedTrackingBaseline.current = null
    previewController.current?.abort()
    previewController.current = null
    preview.reset()
    setPreviewVariantId('')
    previewForm.reset({ unitId: '', quantity: '' })
  }, [variantId])
  useEffect(() => () => previewController.current?.abort(), [])
  useEffect(() => {
    if (!units.data || units.data.data.variantId !== variantId) return
    const applied = appliedMappingBaseline.current
    if (applied?.variantId === variantId && applied.reloadToken === reloadToken && applied.ownReloadToken === ownReloadToken) return
    appliedMappingBaseline.current = { variantId, reloadToken, ownReloadToken }
    setMappingBaselineEtag(units.data.etag)
    const currentUnit = mappingForm.getValues('unitId')
    const saved = units.data.data.items.find(item => item.unitId === currentUnit)
    mappingForm.reset(saved ? {
      unitId: saved.unitId, baseFactor: saved.baseFactor,
      saleAllowed: String(saved.saleAllowed) as 'true' | 'false',
      purchaseAllowed: String(saved.purchaseAllowed) as 'true' | 'false',
      wholePackOnly: String(saved.wholePackOnly) as 'true' | 'false', reason: '',
    } : { unitId: '', baseFactor: '', saleAllowed: '', purchaseAllowed: '', wholePackOnly: '', reason: '' })
  }, [ownReloadToken, reloadToken, units.data, variantId])
  useEffect(() => {
    if (!tracking.data || tracking.data.data.variantId !== variantId) return
    const applied = appliedTrackingBaseline.current
    if (applied?.variantId === variantId && applied.reloadToken === reloadToken && applied.ownReloadToken === ownReloadToken) return
    appliedTrackingBaseline.current = { variantId, reloadToken, ownReloadToken }
    setTrackingBaselineEtag(tracking.data.etag)
    const policy = tracking.data?.data.policy
    trackingForm.reset(policy ? {
      baseKind: policy.baseKind, trackingMode: policy.trackingMode,
      expiryRequired: String(policy.expiryRequired) as 'true' | 'false',
      shelfLifeDays: policy.shelfLifeDays == null ? '' : String(policy.shelfLifeDays),
      minimumRemainingDays: String(policy.minimumRemainingDays), nearExpiryDays: String(policy.nearExpiryDays),
      variableWeight: String(policy.variableWeight) as 'true' | 'false', reason: '',
    } : { baseKind: undefined, trackingMode: undefined, expiryRequired: '', shelfLifeDays: '',
      minimumRemainingDays: '', nearExpiryDays: '', variableWeight: '', reason: '' })
  }, [ownReloadToken, reloadToken, tracking.data, variantId])
  function openVariant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const parsed = uuidSchema.safeParse(variantIdInput.trim())
    if (!parsed.success) {
      setVariantIdError('Enter a valid variant ID.')
      return
    }
    setVariantIdError('')
    if (parsed.data !== variantId && detailsDirty && !window.confirm(variantDetailText.discard)) return
    if (parsed.data !== variantId && packDirty && !window.confirm(packText.discard)) return
    if (parsed.data === variantId && (detailsDirty || packDirty)) return
    setMappingBaselineEtag(null)
    setTrackingBaselineEtag(null)
    setVariantId(parsed.data)
  }
  function editMapping(unitId: string) {
    const mapping = units.data?.data.items.find(item => item.unitId === unitId)
    if (!mapping) return
    mappingForm.reset({
      unitId: mapping.unitId, baseFactor: mapping.baseFactor,
      saleAllowed: String(mapping.saleAllowed) as 'true' | 'false',
      purchaseAllowed: String(mapping.purchaseAllowed) as 'true' | 'false',
      wholePackOnly: String(mapping.wholePackOnly) as 'true' | 'false', reason: '',
    })
  }
  function saveMapping(value: VariantUnitInput) {
    if (!mappingBaselineEtag || !canWriteMapping) return
    const body: VariantUnitInput = {
      baseFactor: value.baseFactor,
      saleAllowed: value.saleAllowed,
      purchaseAllowed: value.purchaseAllowed,
      wholePackOnly: value.wholePackOnly,
      reason: value.reason,
    }
    const command = catalogApi.setVariantUnitCommand(variantId, mappingForm.getValues('unitId'), body, mappingBaselineEtag)
    commands.submit(command, catalogApi.mutationSchema, 'Replace draft variant-unit mapping', async () => {
      await refreshOwnerData()
      setOwnReloadToken(value => value + 1)
    })
  }
  function saveTracking(value: VariantTrackingInput) {
    if (!trackingBaselineEtag || !canWriteTracking) return
    commands.submit(catalogApi.setVariantTrackingCommand(variantId, value, trackingBaselineEtag), catalogApi.mutationSchema,
      'Replace draft tracking policy', async () => {
        await refreshOwnerData()
        setOwnReloadToken(value => value + 1)
      })
  }
  async function refreshOwnerData() {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'product', productId] }, { throwOnError: true }),
      queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'variant-units', variantId] }, { throwOnError: true }),
      queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'variant-tracking', variantId] }, { throwOnError: true }),
      queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'variant', variantId] }, { throwOnError: true }),
    ])
  }
  function runPreview(value: PreviewInput) {
    previewController.current?.abort()
    const controller = new AbortController()
    previewController.current = controller
    setPreviewVariantId(variantId)
    preview.mutate({ variantId, input: value, signal: controller.signal })
  }
  const mappingPermission = canManage && canManageUnits
  const canEditDraft = product.data?.data.status === 'DRAFT' && variant.data?.data.status === 'DRAFT'
  const hasTrackingPolicy = tracking.data?.data.policy != null
  const canWriteMapping = Boolean(mappingPermission && canEditDraft && mappingBaselineEtag
    && !variant.isFetching && !variant.isError && !product.isFetching && !product.isError
    && !units.isFetching && !units.isError)
  const mappingPickerResetToken = JSON.stringify([...scope, variantId, reloadToken, ownReloadToken])
  const canWriteTracking = Boolean(canManage && canEditDraft && trackingBaselineEtag
    && !variant.isFetching && !variant.isError && !product.isFetching && !product.isError
    && !tracking.isFetching && !tracking.isError)
  const verifiedVariant = variant.data && !variant.isFetching && !variant.isError
  const verifiedProduct = product.data && !product.isFetching && !product.isError
  const verifiedUnits = units.data && !units.isFetching && !units.isError
  const verifiedTracking = tracking.data && !tracking.isFetching && !tracking.isError

  return (
    <section className="catalog-panel" aria-labelledby="variants-title">
      <h2 id="variants-title">{messages.variants.title}</h2>
      <p className="catalog-notice">{messages.variants.limitation}</p>
      <form className="catalog-inline-form" onSubmit={openVariant}>
        <label htmlFor="variant-id">Variant ID</label>
        <input id="variant-id" value={variantIdInput} onChange={event => setVariantIdInput(event.target.value)} placeholder="UUID" />
        <button type="submit" disabled={!canRead}>Open variant</button>
        {variantIdError && <p className="field-error" role="alert">{variantIdError}</p>}
      </form>
      {!canRead && <p role="alert">{messages.noRead}</p>}
      {variant.isFetching && <p role="status">Loading variant…</p>}
      {variant.isError && <p role="alert">Variant identity could not be loaded.</p>}
      {variant.data && <div className="catalog-detail-card">
        <h3>{verifiedVariant ? variant.data.data.sku : messages.variants.readUnverified}</h3>
        {verifiedVariant && <>
        <dl className="catalog-definition-list">
          <dt>Variant ID</dt><dd><code>{variant.data.data.id}</code></dd>
          <dt>Parent product</dt><dd><code>{variant.data.data.productId}</code></dd>
          <dt>Status</dt><dd>{variant.data.data.status}</dd>
          <dt>Base unit</dt><dd><code>{variant.data.data.baseUnitId}</code></dd>
          <dt>Attributes</dt><dd>{Object.entries(variant.data.data.attributes).map(([key, value]) => `${key}: ${value}`).join(', ') || 'None'}</dd>
          {verifiedProduct && <><dt>Parent revision</dt><dd>{product.data.data.version} · ETag {product.data.etag}</dd></>}
        </dl>
        {!canEditDraft && product.data && <p role="status">This catalog contract supports mapping and tracking edits only while both records are DRAFT.</p>}
        </>}
      </div>}

      {canRead && verifiedVariant && <VariantSetupReview context={context} variantId={variantId} key={[...scope, variantId].join(':')}
        destinations={{
          ...(verifiedUnits ? { units: () => mappingHeading.current?.focus() } : {}),
          ...(verifiedTracking ? { tracking: () => trackingHeading.current?.focus() } : {}),
        }} />}
      {canRead && variant.data && productId && <VariantDetailsPanel key={JSON.stringify([...scope, variantId])}
        variantId={variantId} productId={productId} context={context} verified={Boolean(verifiedVariant && verifiedProduct)}
        canManage={canManage && canEditDraft} commands={commands} onDirtyChange={setDetailsDirty} />}
      {canRead && variant.data && productId && <PackHierarchyPanel key={`pack:${JSON.stringify([...scope, variantId])}`}
        variantId={variantId} productId={productId} context={context} verified={Boolean(verifiedVariant && verifiedProduct)}
        canManage={mappingPermission && canEditDraft} commands={commands} onDirtyChange={setPackDirty} />}

      {canRead && units.data && productId && <UnitConversionCalculator key={`conversion:${JSON.stringify([...scope, variantId])}`}
        context={context} variantId={variantId} productId={productId} mappings={units.data.data.items} revision={units.data.data.version}
        verified={Boolean(verifiedVariant && verifiedProduct && verifiedUnits)} />}

      {variant.data && units.data && <section className="catalog-subpanel" aria-labelledby="mapping-title">
        <h3 id="mapping-title" ref={mappingHeading} tabIndex={-1}>{messages.variants.mappings}</h3>
        <p>Mappings store exact positive decimal factors to the base unit. No mapping is inferred from global unit names.</p>
        {!verifiedUnits && <p role="status">{messages.variants.readUnverified}</p>}
        {verifiedUnits && (units.data.data.items.length === 0 ? <p>No unit mappings are configured.</p> : <ul className="catalog-list compact-list">
          {units.data.data.items.map(mapping => <li key={mapping.id}>
            <div className="catalog-list-item">
              <strong><code>{mapping.unitId}</code></strong>
              <span>1 unit = {mapping.baseFactor} base units · sale {mapping.saleAllowed ? 'yes' : 'no'} · purchase {mapping.purchaseAllowed ? 'yes' : 'no'}</span>
              <span>{mapping.wholePackOnly ? 'Whole pack only' : 'Fractional policy applies'} · mapping v{mapping.version}{mapping.historicalUsed ? ' · historically used' : ''}</span>
              <button type="button" disabled={!canWriteMapping || mapping.historicalUsed}
                onClick={() => editMapping(mapping.unitId)}>Edit mapping</button>
            </div>
          </li>)}
        </ul>)}
        {units.isError && <p role="alert">Unit mappings could not be loaded.</p>}
        {mappingPermission && canEditDraft && <form className="catalog-form" onSubmit={mappingForm.handleSubmit(saveMapping)}>
          <h4>Create or replace a mapping</h4>
          <p>{messages.variants.reviewedEtag} {mappingBaselineEtag ?? messages.products.notAvailable}</p>
          <p>Requires both catalog.manage and catalog.units.manage. Choose a unit from active master results or enter its ID.</p>
          <label htmlFor="mapping-unit">Unit ID</label><input id="mapping-unit" {...mappingForm.register('unitId')} />
          <MasterReferencePicker context={context} canRead={canRead} kind="units" value={mappingForm.watch('unitId')}
            onSelect={id => mappingForm.setValue('unitId', id, { shouldDirty: true, shouldValidate: true })}
            disabled={!canWriteMapping || commands.busy || commands.pending != null} idPrefix="mapping-unit"
            label={messages.referencePicker.kindLabels.unit} resetToken={mappingPickerResetToken} />
          <FieldError message={mappingForm.formState.errors.unitId?.message} />
          <label htmlFor="mapping-factor">Base factor (decimal string)</label><input id="mapping-factor" inputMode="decimal" {...mappingForm.register('baseFactor')} />
          <FieldError message={mappingForm.formState.errors.baseFactor?.message} />
          <label htmlFor="mapping-sale">Sale allowed</label><select id="mapping-sale" defaultValue="" {...mappingForm.register('saleAllowed')}>
            <option value="" disabled>Choose explicitly</option><option value="true">Yes</option><option value="false">No</option>
          </select>
          <FieldError message={mappingForm.formState.errors.saleAllowed?.message} />
          <label htmlFor="mapping-purchase">Purchase allowed</label><select id="mapping-purchase" defaultValue="" {...mappingForm.register('purchaseAllowed')}>
            <option value="" disabled>Choose explicitly</option><option value="true">Yes</option><option value="false">No</option>
          </select>
          <FieldError message={mappingForm.formState.errors.purchaseAllowed?.message} />
          <label htmlFor="mapping-whole">Whole pack only</label><select id="mapping-whole" defaultValue="" {...mappingForm.register('wholePackOnly')}>
            <option value="" disabled>Choose explicitly</option><option value="true">Yes</option><option value="false">No</option>
          </select>
          <FieldError message={mappingForm.formState.errors.wholePackOnly?.message} />
          <label htmlFor="mapping-reason">Reason</label><input id="mapping-reason" maxLength={500} {...mappingForm.register('reason')} />
          <FieldError message={mappingForm.formState.errors.reason?.message} />
          <button type="submit" disabled={!canWriteMapping || commands.busy || commands.pending != null}>Save mapping</button>
        </form>}
        {canRead && <form className="catalog-form" onSubmit={previewForm.handleSubmit(runPreview)}>
          <h4>{messages.variants.preview}</h4>
          <p>Preview is exact and advisory only; it does not reserve stock or authorize trade.</p>
          <label htmlFor="preview-unit">Mapped unit ID</label><input id="preview-unit" {...previewForm.register('unitId')} />
          <FieldError message={previewForm.formState.errors.unitId?.message} />
          <label htmlFor="preview-quantity">Quantity (decimal text)</label><input id="preview-quantity" inputMode="decimal" {...previewForm.register('quantity')} />
          <FieldError message={previewForm.formState.errors.quantity?.message} />
          <button type="submit" disabled={!verifiedVariant || !verifiedUnits}>Preview conversion</button>
          {previewVariantId === variantId && preview.isPending && <p role="status">Calculating server preview…</p>}
          {previewVariantId === variantId && preview.isError && <p role="alert">The conversion preview was rejected.</p>}
          {previewVariantId === variantId && preview.data && <p role="status">{preview.data.quantity} × {preview.data.baseFactor} = {preview.data.baseQuantity} base units (exact server preview).</p>}
        </form>}
      </section>}

      {variant.data && tracking.data && <section className="catalog-subpanel" aria-labelledby="tracking-title">
        <h3 id="tracking-title" ref={trackingHeading} tabIndex={-1}>{messages.variants.tracking}</h3>
        {!verifiedTracking && <p role="status">{messages.variants.readUnverified}</p>}
        {verifiedTracking && !hasTrackingPolicy && <p role="status">No tracking policy is saved. Choose every field explicitly; no policy is inferred.</p>}
        {verifiedTracking && hasTrackingPolicy && <p>Saved policy v{tracking.data.data.policy!.version}{tracking.data.data.policy!.historicalUsed ? ' · historical use detected' : ''}.</p>}
        {tracking.isError && <p role="alert">Tracking policy could not be loaded.</p>}
        {canManage && canEditDraft && <form className="catalog-form" onSubmit={trackingForm.handleSubmit(saveTracking)}>
          <p>{messages.variants.reviewedEtag} {trackingBaselineEtag ?? messages.products.notAvailable}</p>
          <label htmlFor="tracking-base-kind">Base kind</label>
          <select id="tracking-base-kind" defaultValue="" {...trackingForm.register('baseKind')}>
            <option value="" disabled>Choose explicitly</option><option value="PIECE">Piece</option><option value="PACK">Pack</option>
            <option value="MASS">Mass</option><option value="VOLUME">Volume</option><option value="LENGTH">Length</option>
          </select><FieldError message={trackingForm.formState.errors.baseKind?.message} />
          <label htmlFor="tracking-mode">Tracking mode</label>
          <select id="tracking-mode" defaultValue="" {...trackingForm.register('trackingMode')}>
            <option value="" disabled>Choose explicitly</option><option value="NONE">None</option><option value="LOT">Lot</option>
            <option value="SERIAL">Serial</option><option value="LOT_AND_SERIAL">Lot and serial</option>
          </select><FieldError message={trackingForm.formState.errors.trackingMode?.message} />
          <label htmlFor="tracking-expiry">Expiry required</label><select id="tracking-expiry" defaultValue="" {...trackingForm.register('expiryRequired')}>
            <option value="" disabled>Choose explicitly</option><option value="true">Yes</option><option value="false">No</option>
          </select>
          <FieldError message={trackingForm.formState.errors.expiryRequired?.message} />
          <label htmlFor="tracking-shelf">Advisory shelf-life days (optional)</label><input id="tracking-shelf" inputMode="numeric" {...trackingForm.register('shelfLifeDays')} />
          <FieldError message={trackingForm.formState.errors.shelfLifeDays?.message} />
          <label htmlFor="tracking-minimum">Minimum remaining days on receipt</label><input id="tracking-minimum" inputMode="numeric" {...trackingForm.register('minimumRemainingDays')} />
          <FieldError message={trackingForm.formState.errors.minimumRemainingDays?.message} />
          <label htmlFor="tracking-near">Near-expiry warning days</label><input id="tracking-near" inputMode="numeric" {...trackingForm.register('nearExpiryDays')} />
          <FieldError message={trackingForm.formState.errors.nearExpiryDays?.message} />
          <label htmlFor="tracking-variable">Variable weight</label><select id="tracking-variable" defaultValue="" {...trackingForm.register('variableWeight')}>
            <option value="" disabled>Choose explicitly</option><option value="true">Yes</option><option value="false">No</option>
          </select>
          <FieldError message={trackingForm.formState.errors.variableWeight?.message} />
          <label htmlFor="tracking-reason">Reason</label><input id="tracking-reason" maxLength={500} {...trackingForm.register('reason')} />
          <FieldError message={trackingForm.formState.errors.reason?.message} />
          <p>Shelf life is advisory. Actual expiry dates, lots, serials, weights, and stock movements are not managed here.</p>
          <button type="submit" disabled={!canWriteTracking || commands.busy || commands.pending != null}>Save tracking policy</button>
        </form>}
      </section>}
      {variant.data && !units.data && units.isPending && <p role="status">Loading unit mappings…</p>}
      {variant.data && !tracking.data && tracking.isPending && <p role="status">Loading tracking policy…</p>}
      {product.isError && <p role="alert">Parent product revision could not be verified; versioned writes are unavailable.</p>}
      {product.data && product.data.data.status === 'DRAFT' && variant.data?.data.status === 'DRAFT' && !mappingPermission && canManage && (
        <p role="status">Unit mapping controls are hidden unless both catalog.manage and catalog.units.manage are present in current access.</p>
      )}
    </section>
  )
}

function FieldError({ message }: { message?: string }) {
  return message ? <p className="field-error" role="alert">{message}</p> : null
}
