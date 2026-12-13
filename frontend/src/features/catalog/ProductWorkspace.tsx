import { useQuery, useQueryClient } from '@tanstack/react-query'
import { FormEvent, useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { CatalogApiError, CatalogMutation, ProductInput, VariantInput, catalogApi } from '../../api/catalog'
import { CurrentAccess } from '../../api/currentAccess'
import { catalogMessages as messages } from '../../locales/en/catalog'
import { MasterReferencePicker } from './MasterReferencePicker'
import { useCatalogCommands } from './useCatalogCommands'
import { productNameFormSchema, toProductNames } from './productNames'
import { ProductDiscovery } from './ProductDiscovery'
import { ProductSearchAliases } from './ProductSearchAliases'
import { aliasText } from '../../locales/en/searchAliases'
import { CatalogHistoryList } from './CatalogHistoryList'
import { historyText } from '../../locales/en/catalogHistory'

const uuidSchema = z.uuid()
const productCreateSchema = productNameFormSchema({
  sku: z.string().trim().min(1).max(64),
  description: z.string().max(4000),
  categoryId: uuidSchema,
  manufacturerId: z.union([uuidSchema, z.literal('')]),
  brandId: z.union([uuidSchema, z.literal('')]),
  type: z.enum(['STOCKED_GOOD', 'NON_STOCK_SERVICE']),
})
type ProductCreateValues = z.infer<typeof productCreateSchema>
const productEditSchema = productNameFormSchema({
  description: z.string().max(4000),
  categoryId: uuidSchema,
  manufacturerId: z.union([uuidSchema, z.literal('')]),
  brandId: z.union([uuidSchema, z.literal('')]),
  reason: z.string().trim().min(1).max(500),
})
type ProductEditValues = z.infer<typeof productEditSchema>
const variantCreateSchema = z.object({
  sku: z.string().trim().min(1).max(64),
  baseUnitId: uuidSchema,
  size: z.string().max(100), color: z.string().max(100), material: z.string().max(100), model: z.string().max(100), capacity: z.string().max(100),
})
type VariantCreateValues = z.infer<typeof variantCreateSchema>
type PendingNavigation =
  | { kind: 'product'; id: string; trigger: HTMLElement | null }
  | { kind: 'variant'; id: string; trigger: HTMLElement | null }

interface ProductWorkspaceProps {
  context: BrowserContext
  access: CurrentAccess
  canRead: boolean
  canManage: boolean
  commands: ReturnType<typeof useCatalogCommands>
  onOpenVariant: (id: string) => void
  reloadToken: number
}

export function ProductWorkspace({ context, access, canRead, canManage, commands, onOpenVariant, reloadToken }: ProductWorkspaceProps) {
  const queryClient = useQueryClient()
  const [productIdInput, setProductIdInput] = useState('')
  const [productId, setProductId] = useState('')
  const [aliasesDirty, setAliasesDirty] = useState(false)
  const [productIdError, setProductIdError] = useState('')
  const [variantOpen, setVariantOpen] = useState(false)
  const [showHistory, setShowHistory] = useState(false)
  const [online, setOnline] = useState(() => navigator.onLine)
  const [baselineEtag, setBaselineEtag] = useState<string | null>(null)
  const [ownReloadToken, setOwnReloadToken] = useState(0)
  const [createPickerGeneration, setCreatePickerGeneration] = useState(0)
  const [pendingNavigation, setPendingNavigation] = useState<PendingNavigation | null>(null)
  const keepEditingRef = useRef<HTMLButtonElement>(null)
  const appliedBaseline = useRef<{ productId: string; reloadToken: number; ownReloadToken: number } | null>(null)
  const [historyCursors, setHistoryCursors] = useState<string[]>([])
  const historyCursor = historyCursors.at(-1)
  const scope = [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch]
  const product = useQuery({
    queryKey: ['catalog', ...scope, 'product', productId],
    queryFn: ({ signal }) => catalogApi.getProduct(productId, context, signal),
    enabled: canRead && productId.length > 0, retry: false, gcTime: 0,
  })
  const history = useQuery({
    queryKey: ['catalog', ...scope, 'product-history', productId, historyCursor ?? null],
    queryFn: ({ signal }) => catalogApi.productHistory(productId, context, { limit: 50, cursor: historyCursor }, signal),
    enabled: showHistory && online && canRead && access.permissions.includes('catalog.history.read') && productId.length > 0,
    retry: false, gcTime: 0,
  })
  const createForm = useForm<ProductCreateValues>({ resolver: zodResolver(productCreateSchema), defaultValues: {
    sku: '', name: '', nameUr: '', description: '', categoryId: '', manufacturerId: '', brandId: '', type: 'STOCKED_GOOD',
  } })
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const editForm = useForm<ProductEditValues>({ resolver: zodResolver(productEditSchema), defaultValues: {
    name: '', nameUr: '', description: '', categoryId: '', manufacturerId: '', brandId: '', reason: '',
  } })
  const variantForm = useForm<VariantCreateValues>({ resolver: zodResolver(variantCreateSchema), defaultValues: {
    sku: '', baseUnitId: '', size: '', color: '', material: '', model: '', capacity: '',
  } })
  const productCreateDirty = createForm.formState.isDirty
  const productEditDirty = editForm.formState.isDirty
  const variantCreateDirty = variantForm.formState.isDirty

  useEffect(() => {
    if (!product.data || product.data.data.id !== productId) return
    const applied = appliedBaseline.current
    if (applied?.productId === productId && applied.reloadToken === reloadToken && applied.ownReloadToken === ownReloadToken) return
    const value = product.data.data
    appliedBaseline.current = { productId, reloadToken, ownReloadToken }
    setBaselineEtag(product.data.etag)
    editForm.reset({
      name: value.names.en ?? '',
      nameUr: value.names.ur ?? '',
      description: value.description,
      categoryId: value.categoryId,
      manufacturerId: value.manufacturerId ?? '',
      brandId: value.brandId ?? '',
      reason: '',
    })
    variantForm.reset({ sku: '', baseUnitId: '', size: '', color: '', material: '', model: '', capacity: '' })
  }, [editForm, ownReloadToken, product.data, productId, reloadToken, variantForm])

  useEffect(() => {
    if (pendingNavigation) keepEditingRef.current?.focus()
  }, [pendingNavigation])

  function openProduct(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const parsed = uuidSchema.safeParse(productIdInput.trim())
    if (!parsed.success) {
      setProductIdError('Enter a valid product ID.')
      return
    }
    requestOpenProduct(parsed.data)
  }

  function openProductIdentity(id: string) {
    if (productId === id) return
    setProductIdError('')
    setProductIdInput(id)
    setBaselineEtag(null)
    appliedBaseline.current = null
    setProductId(id)
    setShowHistory(false)
    setHistoryCursors([])
    setVariantOpen(false)
  }

  function requestOpenProduct(id: string, trigger: HTMLElement | null = activeElement(), confirmed = false) {
    if (!confirmed && (commands.busy || commands.pending != null)) return
    setProductIdError('')
    if (productId === id) return
    if (productId && (productEditDirty || aliasesDirty || (variantOpen && variantCreateDirty))) {
      setPendingNavigation({ kind: 'product', id, trigger })
      return
    }
    openProductIdentity(id)
  }

  function requestOpenVariant(id: string, trigger: HTMLElement | null = activeElement(), confirmed = false) {
    if (!confirmed && (commands.busy || commands.pending != null)) return
    const variantDirtyWillBeLost = !confirmed && variantOpen && variantCreateDirty
    if (productCreateDirty || productEditDirty || aliasesDirty || variantDirtyWillBeLost) {
      setPendingNavigation({ kind: 'variant', id, trigger })
      return
    }
    onOpenVariant(id)
  }

  function keepEditing() {
    const trigger = pendingNavigation?.trigger
    setPendingNavigation(null)
    if (trigger?.isConnected) window.requestAnimationFrame(() => trigger.focus())
  }

  function discardAndOpen() {
    if (!pendingNavigation) return
    const navigation = pendingNavigation
    setPendingNavigation(null)
    if (navigation.kind === 'product') {
      openProductIdentity(navigation.id)
      window.requestAnimationFrame(() => document.getElementById('product-id')?.focus())
    } else {
      onOpenVariant(navigation.id)
    }
  }

  function activeElement() {
    return document.activeElement instanceof HTMLElement ? document.activeElement : null
  }
  function createProduct(values: ProductCreateValues) {
    if (aliasesDirty && !window.confirm(aliasText.discard)) return
    const body: ProductInput = {
      sku: values.sku, names: toProductNames(values), description: values.description, categoryId: values.categoryId,
      manufacturerId: values.manufacturerId || null, brandId: values.brandId || null, type: values.type,
    }
    commands.submit(catalogApi.createProductCommand(body), catalogApi.mutationSchema, 'Create draft product', async result => {
      const created = result as CatalogMutation
      createForm.reset()
      setCreatePickerGeneration(value => value + 1)
      requestOpenProduct(created.id, activeElement(), true)
      await queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'product', created.id] })
    })
  }
  function updateProduct(values: ProductEditValues) {
    if (!product.data || !baselineEtag || !canWriteAgainstProduct) return
    const body = {
      names: toProductNames(values), description: values.description,
      categoryId: values.categoryId, manufacturerId: values.manufacturerId || null,
      brandId: values.brandId || null, reason: values.reason,
    }
    commands.submit(catalogApi.updateProductCommand(productId, body, baselineEtag), catalogApi.mutationSchema,
      'Update product descriptive fields', async () => {
        await queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'product', productId] }, { throwOnError: true })
        setOwnReloadToken(value => value + 1)
      })
  }
  function createVariant(values: VariantCreateValues) {
    if (!product.data || !baselineEtag || !canWriteAgainstProduct) return
    const attributes = Object.fromEntries(['size', 'color', 'material', 'model', 'capacity']
      .map(name => [name, values[name as keyof Pick<VariantCreateValues, 'size' | 'color' | 'material' | 'model' | 'capacity'>]])
      .filter(([, value]) => typeof value === 'string' && value.trim().length > 0)) as Record<string, string>
    const body: VariantInput = { sku: values.sku, baseUnitId: values.baseUnitId, attributes }
    commands.submit(catalogApi.createVariantCommand(productId, body, baselineEtag), catalogApi.mutationSchema,
      'Add draft variant', async result => {
        const created = result as CatalogMutation
        const preserveProductEditValues = productEditDirty
        await queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'product', productId] }, { throwOnError: true })
        if (!preserveProductEditValues) setOwnReloadToken(value => value + 1)
        variantForm.reset({ sku: '', baseUnitId: '', size: '', color: '', material: '', model: '', capacity: '' })
        requestOpenVariant(created.id, activeElement(), true)
      })
  }
  const hasHistory = canRead && access.permissions.includes('catalog.history.read')
  const verifiedHistory = hasHistory && showHistory && online && history.isSuccess && !history.isFetching && !history.isError
  const canWriteAgainstProduct = Boolean(product.data && product.data.data.id === productId && baselineEtag
    && !product.isFetching && !product.isError)
  const createPickerResetToken = `${JSON.stringify(scope)}:${createPickerGeneration}`
  const editPickerResetToken = `${JSON.stringify(scope)}:${productId}:${reloadToken}:${ownReloadToken}`
  const createPickerDisabled = commands.busy || commands.pending != null
  const editPickerDisabled = !canWriteAgainstProduct || commands.busy || commands.pending != null
  const submitCreateProduct = createForm.handleSubmit(createProduct, errors => {
    if (errors.name?.message === messages.products.nameRequired) createForm.setFocus('name')
  })
  const submitUpdateProduct = editForm.handleSubmit(updateProduct, errors => {
    if (errors.name?.message === messages.products.nameRequired) editForm.setFocus('name')
  })

  return (
    <section className="catalog-panel" aria-labelledby="products-title">
      <h2 id="products-title">{messages.products.title}</h2>
      <ProductDiscovery context={context} canRead={canRead} canManage={canManage}
        openingDisabled={commands.busy || commands.pending != null}
        onOpenProduct={requestOpenProduct} onOpenVariant={requestOpenVariant} />
      <form className="catalog-inline-form" onSubmit={openProduct}>
        <label htmlFor="product-id">Product ID</label>
        <input id="product-id" value={productIdInput} onChange={event => setProductIdInput(event.target.value)} placeholder="UUID" />
        <button type="submit" disabled={!canRead || commands.busy || commands.pending != null}>Open product</button>
        {productIdError && <p className="field-error" role="alert">{productIdError}</p>}
      </form>
      {!canRead && <p role="alert">{messages.noRead}</p>}
      {product.isFetching && <p role="status">Loading product details…</p>}
      {product.isError && <p role="alert">{messages.products.detailUnavailable}</p>}
      {product.data && (
        <div className="catalog-detail-card">
          <h3>{messages.products.detail}</h3>
          {!canWriteAgainstProduct && <p role="status">{messages.products.readUnverified}</p>}
          {canWriteAgainstProduct && <>
          <dl className="catalog-definition-list">
            <dt>Product ID</dt><dd><bdi dir="ltr"><code>{product.data.data.id}</code></bdi></dd>
            <dt>SKU</dt><dd><bdi dir="ltr">{product.data.data.sku}</bdi></dd>
            {product.data.data.names.en !== undefined && <>
              <dt>{messages.products.englishName}</dt><dd><bdi lang="en" dir="ltr">{product.data.data.names.en}</bdi></dd>
            </>}
            {product.data.data.names.ur !== undefined && <>
              <dt>{messages.products.urduName}</dt><dd><bdi lang="ur" dir="rtl">{product.data.data.names.ur}</bdi></dd>
            </>}
            <dt>Status</dt><dd>{product.data.data.status} (draft editing only)</dd>
            <dt>Type</dt><dd>{product.data.data.type}</dd>
            <dt>Revision</dt><dd>{product.data.data.version} · ETag {product.data.etag}</dd>
            <dt>Variants</dt><dd>{product.data.data.variants.length}</dd>
          </dl>
          {product.data.data.description && <p>{product.data.data.description}</p>}
          <ul className="catalog-list compact-list">
            {product.data.data.variants.map(variant => (
              <li key={variant.id}>
                <button type="button" className="catalog-list-item" disabled={commands.busy || commands.pending != null}
                  onClick={event => requestOpenVariant(variant.id, event.currentTarget)}>
                  <strong><bdi dir="ltr">{variant.sku}</bdi></strong><span>{variant.status} · v{variant.version}</span>
                  <bdi dir="ltr"><code>{variant.id}</code></bdi>
                </button>
              </li>
            ))}
          </ul>
          {hasHistory && <button type="button" onClick={() => {
            setShowHistory(value => !value)
            setHistoryCursors([])
          }}>{showHistory ? 'Hide product history' : 'Show product history'}</button>}
          {hasHistory && showHistory && !online && <p role="status">{historyText.offline}</p>}
          {hasHistory && showHistory && online && history.isFetching && <p role="status">Loading history…</p>}
          {hasHistory && showHistory && online && history.isError && <div role="alert"><p>Product history could not be loaded.</p>
            {history.error instanceof CatalogApiError && history.error.code === 'INVALID_CURSOR'
              && <button type="button" onClick={() => setHistoryCursors([])}>{historyText.restart}</button>}
            <button type="button" disabled={history.isFetching} onClick={() => void history.refetch()}>{historyText.retry}</button></div>}
          {verifiedHistory && history.data && <CatalogHistoryList key={JSON.stringify([...scope, productId, historyCursor ?? null])}
            entries={history.data.items} idPrefix={`product-history-${productId}`} />}
          {verifiedHistory && history.data && <div className="catalog-pagination">
            <button type="button" disabled={historyCursors.length === 0 || history.isFetching}
              onClick={() => setHistoryCursors(value => value.slice(0, -1))}>Previous history page</button>
            <span>History page {historyCursors.length + 1}</span>
            <button type="button" disabled={!history.data.nextCursor || history.isFetching}
              onClick={() => history.data?.nextCursor && setHistoryCursors(value => [...value, history.data!.nextCursor!])}>
              Next history page
            </button>
          </div>}
          </>}
          {canRead && <ProductSearchAliases key={`aliases:${scope.join(':')}:${productId}`} productId={productId}
            context={context} canManage={canManage && product.data.data.status === 'DRAFT'}
            verified={!product.isFetching && !product.isError && product.data.data.id === productId}
            commands={commands} reloadToken={reloadToken} onDirtyChange={setAliasesDirty} />}
          {canManage && product.data.data.status === 'DRAFT' && (
            <form className="catalog-form" onSubmit={submitUpdateProduct}>
              <h3>Edit descriptive fields</h3>
              <p>{messages.products.reviewedEtag} {baselineEtag ?? messages.products.notAvailable}</p>
              <p id="edit-product-names-hint">{messages.products.nameEditGuidance}</p>
              <label htmlFor="edit-product-name">{messages.products.englishName}</label>
              <input id="edit-product-name" lang="en" aria-invalid={Boolean(editForm.formState.errors.name)}
                aria-describedby={editForm.formState.errors.name ? 'edit-product-names-hint edit-product-name-error' : 'edit-product-names-hint'}
                {...editForm.register('name')} />
              <FieldError id="edit-product-name-error" message={editForm.formState.errors.name?.message} />
              <label htmlFor="edit-product-name-ur">{messages.products.urduName}</label>
              <input id="edit-product-name-ur" lang="ur" dir="rtl" aria-invalid={Boolean(editForm.formState.errors.nameUr)}
                aria-describedby={editForm.formState.errors.nameUr ? 'edit-product-names-hint edit-product-name-ur-error' : 'edit-product-names-hint'}
                {...editForm.register('nameUr')} />
              <FieldError id="edit-product-name-ur-error" message={editForm.formState.errors.nameUr?.message} />
              <label htmlFor="edit-product-description">Description</label><textarea id="edit-product-description" maxLength={4000} {...editForm.register('description')} />
              <label htmlFor="edit-product-category">Category ID</label><input id="edit-product-category" {...editForm.register('categoryId')} />
              <MasterReferencePicker context={context} canRead={canRead} kind="categories" value={editForm.watch('categoryId')}
                onSelect={id => editForm.setValue('categoryId', id, { shouldDirty: true, shouldValidate: true })}
                disabled={editPickerDisabled} idPrefix="edit-product-category" label={messages.referencePicker.kindLabels.category}
                resetToken={editPickerResetToken} />
              <FieldError message={editForm.formState.errors.categoryId?.message} />
              <label htmlFor="edit-product-manufacturer">Manufacturer ID (optional)</label><input id="edit-product-manufacturer" {...editForm.register('manufacturerId')} />
              <MasterReferencePicker context={context} canRead={canRead} kind="manufacturers" value={editForm.watch('manufacturerId')}
                onSelect={id => editForm.setValue('manufacturerId', id, { shouldDirty: true, shouldValidate: true })}
                disabled={editPickerDisabled} idPrefix="edit-product-manufacturer" label={messages.referencePicker.kindLabels.manufacturer}
                resetToken={editPickerResetToken} />
              <FieldError message={editForm.formState.errors.manufacturerId?.message} />
              <label htmlFor="edit-product-brand">Brand ID (optional)</label><input id="edit-product-brand" {...editForm.register('brandId')} />
              <MasterReferencePicker context={context} canRead={canRead} kind="brands" value={editForm.watch('brandId')}
                manufacturerId={editForm.watch('manufacturerId')}
                onSelect={id => editForm.setValue('brandId', id, { shouldDirty: true, shouldValidate: true })}
                disabled={editPickerDisabled} idPrefix="edit-product-brand" label={messages.referencePicker.kindLabels.brand}
                resetToken={editPickerResetToken} />
              <FieldError message={editForm.formState.errors.brandId?.message} />
              <label htmlFor="edit-product-reason">Reason for change</label><input id="edit-product-reason" maxLength={500} {...editForm.register('reason')} />
              <FieldError message={editForm.formState.errors.reason?.message} />
              <button type="submit" disabled={!canWriteAgainstProduct || commands.busy || commands.pending != null}>Save descriptive changes</button>
            </form>
          )}
          {canManage && product.data.data.status === 'DRAFT' && (
            <div className="catalog-form">
              <button type="button" aria-expanded={variantOpen} onClick={() => setVariantOpen(value => !value)}>{messages.products.addVariant}</button>
              {variantOpen && <form className="catalog-form" onSubmit={variantForm.handleSubmit(createVariant)}>
                <p>Variant SKU and base unit identity cannot be edited after creation. The product’s current ETag is required.</p>
                <p>{messages.products.reviewedEtag} {baselineEtag ?? messages.products.notAvailable}</p>
                <label htmlFor="variant-sku">Variant SKU</label><input id="variant-sku" maxLength={64} {...variantForm.register('sku')} />
                <FieldError message={variantForm.formState.errors.sku?.message} />
                <label htmlFor="variant-base-unit">Base unit ID</label><input id="variant-base-unit" {...variantForm.register('baseUnitId')} />
                <MasterReferencePicker context={context} canRead={canRead} kind="units" value={variantForm.watch('baseUnitId')}
                  onSelect={id => variantForm.setValue('baseUnitId', id, { shouldDirty: true, shouldValidate: true })}
                  disabled={editPickerDisabled} idPrefix="variant-base-unit" label={messages.referencePicker.kindLabels.unit}
                  resetToken={`${editPickerResetToken}:variant`} />
                <FieldError message={variantForm.formState.errors.baseUnitId?.message} />
                {(['size', 'color', 'material', 'model', 'capacity'] as const).map(attribute => <div key={attribute}>
                  <label htmlFor={`variant-${attribute}`}>{attribute[0].toUpperCase() + attribute.slice(1)} (optional)</label>
                  <input id={`variant-${attribute}`} maxLength={100} {...variantForm.register(attribute)} />
                </div>)}
                <button type="submit" disabled={!canWriteAgainstProduct || commands.busy || commands.pending != null}>Create variant</button>
              </form>}
            </div>
          )}
        </div>
      )}
      {canManage && <form className="catalog-form" onSubmit={submitCreateProduct}>
        <h3>{messages.products.create}</h3>
        <p>Create a DRAFT only; product identifiers and classification are not trading approval.</p>
        <label htmlFor="new-product-sku">Merchant SKU</label><input id="new-product-sku" maxLength={64} {...createForm.register('sku')} />
        <FieldError message={createForm.formState.errors.sku?.message} />
        <label htmlFor="new-product-name">{messages.products.englishName}</label>
        <input id="new-product-name" lang="en" aria-invalid={Boolean(createForm.formState.errors.name)}
          aria-describedby={createForm.formState.errors.name ? 'new-product-name-hint new-product-name-error' : 'new-product-name-hint'}
          {...createForm.register('name')} />
        <p id="new-product-name-hint">{messages.products.nameGuidance}</p>
        <FieldError id="new-product-name-error" message={createForm.formState.errors.name?.message} />
        <label htmlFor="new-product-name-ur">{messages.products.urduName}</label>
        <input id="new-product-name-ur" lang="ur" dir="rtl" aria-invalid={Boolean(createForm.formState.errors.nameUr)}
          aria-describedby={createForm.formState.errors.nameUr ? 'new-product-name-hint new-product-name-ur-error' : 'new-product-name-hint'}
          {...createForm.register('nameUr')} />
        <FieldError id="new-product-name-ur-error" message={createForm.formState.errors.nameUr?.message} />
        <label htmlFor="new-product-description">Description</label><textarea id="new-product-description" maxLength={4000} {...createForm.register('description')} />
        <label htmlFor="new-product-category">Category ID</label><input id="new-product-category" {...createForm.register('categoryId')} />
        <MasterReferencePicker context={context} canRead={canRead} kind="categories" value={createForm.watch('categoryId')}
          onSelect={id => createForm.setValue('categoryId', id, { shouldDirty: true, shouldValidate: true })}
          disabled={createPickerDisabled} idPrefix="new-product-category" label={messages.referencePicker.kindLabels.category}
          resetToken={createPickerResetToken} />
        <FieldError message={createForm.formState.errors.categoryId?.message} />
        <label htmlFor="new-product-manufacturer">Manufacturer ID (optional)</label><input id="new-product-manufacturer" {...createForm.register('manufacturerId')} />
        <MasterReferencePicker context={context} canRead={canRead} kind="manufacturers" value={createForm.watch('manufacturerId')}
          onSelect={id => createForm.setValue('manufacturerId', id, { shouldDirty: true, shouldValidate: true })}
          disabled={createPickerDisabled} idPrefix="new-product-manufacturer" label={messages.referencePicker.kindLabels.manufacturer}
          resetToken={createPickerResetToken} />
        <FieldError message={createForm.formState.errors.manufacturerId?.message} />
        <label htmlFor="new-product-brand">Brand ID (optional)</label><input id="new-product-brand" {...createForm.register('brandId')} />
        <MasterReferencePicker context={context} canRead={canRead} kind="brands" value={createForm.watch('brandId')}
          manufacturerId={createForm.watch('manufacturerId')}
          onSelect={id => createForm.setValue('brandId', id, { shouldDirty: true, shouldValidate: true })}
          disabled={createPickerDisabled} idPrefix="new-product-brand" label={messages.referencePicker.kindLabels.brand}
          resetToken={createPickerResetToken} />
        <FieldError message={createForm.formState.errors.brandId?.message} />
        <label htmlFor="new-product-type">Product type</label><select id="new-product-type" {...createForm.register('type')}>
          <option value="STOCKED_GOOD">Stocked good</option><option value="NON_STOCK_SERVICE">Non-stock service</option>
        </select>
        <button type="submit" disabled={commands.busy || commands.pending != null}>Create draft product</button>
      </form>}
      {pendingNavigation && <div className="catalog-discard-backdrop">
        <section role="alertdialog" aria-modal="true" aria-labelledby="catalog-navigation-title"
          aria-describedby="catalog-navigation-description" className="catalog-discard-dialog"
          onKeyDown={event => {
            if (event.key === 'Escape') {
              event.preventDefault()
              keepEditing()
            }
          }}>
          <h3 id="catalog-navigation-title">{messages.products.navigationTitle}</h3>
          <p id="catalog-navigation-description">{messages.products.navigationDescription}</p>
          <div className="catalog-discovery-controls">
            <button ref={keepEditingRef} type="button" onClick={keepEditing}>{messages.products.keepEditing}</button>
            <button type="button" onClick={discardAndOpen}>{messages.products.discardAndOpen}</button>
          </div>
        </section>
      </div>}
    </section>
  )
}

function FieldError({ id, message }: { id?: string; message?: string }) {
  return message ? <p id={id} className="field-error" role="alert">{message}</p> : null
}
