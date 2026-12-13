import { inventoryText } from '../../locales/en/inventory'
import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { catalogMessages as messages } from '../../locales/en/catalog'
import { MasterWorkspace } from './MasterWorkspace'
import { ProductWorkspace } from './ProductWorkspace'
import { VariantWorkspace } from './VariantWorkspace'
import { useCatalogCommands } from './useCatalogCommands'
import { useCatalogInvalidation } from './useCatalogInvalidation'
import { BarcodeChecker } from './BarcodeChecker'
import { BarcodeCheckDigitCalculator } from './BarcodeCheckDigitCalculator'
import { DraftBarcodeAssignments } from './DraftBarcodeAssignments'
import { DraftBarcodeLookup } from './DraftBarcodeLookup'
import { barcodeText } from '../../locales/en/barcodes'

type WorkspaceTab = 'masters' | 'products' | 'variants' | 'barcodes'

interface CatalogWorkspaceProps {
  context: BrowserContext
  access: CurrentAccess
  onSignOut: () => void
  signOutPending: boolean
  signOutFailed: boolean
}

export function CatalogWorkspace({ context, access, onSignOut, signOutPending, signOutFailed }: CatalogWorkspaceProps) {
  const queryClient = useQueryClient()
  const [tab, setTab] = useState<WorkspaceTab>('masters')
  const [variantId, setVariantId] = useState('')
  const [barcodeDraftDirty, setBarcodeDraftDirty] = useState(false)
  const variantTabRef = useRef<HTMLButtonElement>(null)
  const focusVariantTab = useRef(false)
  const [revisionReloadToken, setRevisionReloadToken] = useState(0)
  const canRead = access.permissions.includes('catalog.read')
  const canReadHistory = canRead && access.permissions.includes('catalog.history.read')
  const canManage = access.permissions.includes('catalog.manage')
  const canManageUnits = access.permissions.includes('catalog.units.manage')
  const canAccessPricing = access.permissions.some(permission =>
    ['pricing.read', 'pricing.manage', 'pricing.simulate', 'catalog.read', 'catalog.manage'].includes(permission))
  const scope = useMemo(() => [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch],
    [context.activeBranchId, context.authorizationEpoch, context.businessId, context.userId])
  const invalidation = useCatalogInvalidation(queryClient, scope)
  const onCommitted = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: ['catalog', ...scope, 'product-discovery'], refetchType: 'active' })
    invalidation.publish()
  }, [invalidation.publish, queryClient, scope])
  const commands = useCatalogCommands(context, onCommitted)
  const [refreshing, setRefreshing] = useState(false)
  const [refreshFailed, setRefreshFailed] = useState(false)
  const [online, setOnline] = useState(() => typeof navigator === 'undefined' || navigator.onLine)
  useEffect(() => {
    const becameOnline = () => setOnline(true)
    const becameOffline = () => setOnline(false)
    window.addEventListener('online', becameOnline)
    window.addEventListener('offline', becameOffline)
    return () => {
      window.removeEventListener('online', becameOnline)
      window.removeEventListener('offline', becameOffline)
    }
  }, [])
  const refreshCatalog = useCallback(async (replaceReviewedForms = false) => {
    if (!online || refreshing || commands.busy || commands.pending) return
    const observedGeneration = invalidation.generation
    setRefreshing(true)
    setRefreshFailed(false)
    try {
      await queryClient.refetchQueries({ queryKey: ['catalog', ...scope], type: 'active' }, { throwOnError: true })
      if (replaceReviewedForms) {
        setRevisionReloadToken(value => value + 1)
        commands.clearStale()
      }
      commands.clearFollowUpFailed()
      invalidation.acknowledge(observedGeneration)
    } catch {
      setRefreshFailed(true)
    } finally {
      setRefreshing(false)
    }
  }, [commands, invalidation, online, queryClient, refreshing, scope])
  const openVariant = useCallback((id: string) => {
    focusVariantTab.current = true
    setVariantId(id)
    setTab('variants')
  }, [])
  const openBarcodeVariant = (id: string) => {
    if (!canRead || !access.permissions.includes('barcode.read') || !online || commands.busy || commands.pending) return
    if (barcodeDraftDirty && !window.confirm(barcodeText.discardForVariant)) return
    openVariant(id)
  }
  useEffect(() => {
    if (tab !== 'variants' || !focusVariantTab.current) return
    focusVariantTab.current = false
    variantTabRef.current?.focus()
  }, [tab])
  const tabs: { id: WorkspaceTab; label: string }[] = [
    { id: 'masters', label: messages.tabs.masters },
    { id: 'products', label: messages.tabs.products },
    { id: 'variants', label: messages.tabs.variants },
    ...(canRead ? [{ id: 'barcodes' as const, label: barcodeText.tab }] : []),
  ]
  const hasCatalogAccess = canRead || canManage

  return (
    <section className="catalog-workspace" aria-labelledby="catalog-title">
      <header className="catalog-header">
        <div>
          <p className="eyebrow">POS · ADMINISTRATION</p>
          <h1 id="catalog-title">{messages.title}</h1>
          <p>{messages.scope} · Business <code>{context.businessId}</code></p>
        </div>
        <div className="catalog-header-actions">
          <button type="button" onClick={() => void refreshCatalog()} disabled={!online || refreshing || commands.busy || commands.pending != null}>
            {refreshing ? messages.refresh.refreshing : messages.refresh.button}
          </button>
          {canAccessPricing && <Link to="/app/pricing">Pricing and promotions</Link>}
          {access.permissions.some(permission => permission.startsWith('inventory.')) && <a href="/app/inventory">{inventoryText.navigation}</a>}
          <Link to="/app/sign-in">Access and session</Link>
          <button type="button" onClick={onSignOut} disabled={signOutPending}>
            {signOutPending ? messages.command.signingOut : 'Sign out'}
          </button>
        </div>
      </header>
      <p className="catalog-notice">{messages.advisory}</p>
      <p className="catalog-session-note">{messages.session}</p>
      {!online && <p role="status">{messages.refresh.offline}</p>}
      {refreshFailed && <p role="alert">{messages.refresh.failed}</p>}
      {commands.followUpFailed && <p role="alert">{messages.command.followUpFailed}</p>}
      {signOutFailed && <p role="alert">Sign-out could not be completed. The session remains protected.</p>}
      {!hasCatalogAccess ? <p role="status">{messages.noPermission}</p> : <>
        {invalidation.hasRemoteChanges && <section className="catalog-command-banner" role="status">
          <p>{messages.refresh.remoteChanges}</p>
          <button type="button" onClick={() => void refreshCatalog()} disabled={!online || refreshing || commands.busy || commands.pending != null}>
            {messages.refresh.button}
          </button>
          <button type="button" onClick={() => void refreshCatalog(true)} disabled={!online || refreshing || commands.busy || commands.pending != null}>
            {messages.refresh.reloadReviewed}
          </button>
        </section>}
        <nav className="catalog-tabs" aria-label="Catalog sections">
          {tabs.map(item => <button key={item.id} type="button" ref={item.id === 'variants' ? variantTabRef : undefined}
            aria-current={tab === item.id ? 'page' : undefined}
            className={tab === item.id ? 'active' : ''} onClick={() => setTab(item.id)}>{item.label}</button>)}
        </nav>
        {tab === 'barcodes' && canRead && <BarcodeChecker context={context} online={online}
          key={scope.join(':')} />}
        {tab === 'barcodes' && canRead && <BarcodeCheckDigitCalculator context={context} online={online}
          key={`calculation:${scope.join(':')}`} />}
        {tab === 'barcodes' && canRead && access.permissions.includes('barcode.read') && <DraftBarcodeLookup
          key={`lookup:${scope.join(':')}`} context={context} online={online} onOpenVariant={openBarcodeVariant}
          navigationDisabled={commands.busy || commands.pending != null || !online} />}
        {tab === 'barcodes' && canRead && access.permissions.includes('barcode.read') && <DraftBarcodeAssignments
          key={`assign:${scope.join(':')}`} context={context} online={online} commands={commands}
          canManage={canManage && access.permissions.includes('barcode.manage')} onDirtyChange={setBarcodeDraftDirty} />}
        {commands.pending && <section className="catalog-command-banner" role="alert">
          <h2>Command outcome unknown</h2>
          <p>{messages.command.unknown}</p>
          <p>Pending action: {commands.pending.description}</p>
          <button type="button" disabled={commands.busy} onClick={commands.replay}>
            {commands.busy ? 'Replaying…' : messages.command.replay}
          </button>
        </section>}
        {commands.error && !commands.pending && <p className="catalog-command-error" role="alert">
          {messages.command.failed} Safe response code: <code>{commands.error.code}</code>.
        </p>}
        {commands.stale && <section className="catalog-command-banner" role="alert">
          <p>{messages.command.stale}</p>
          <button type="button" disabled={!online || refreshing || commands.busy || commands.pending != null}
            onClick={() => void refreshCatalog(true)}>{messages.command.reload}</button>
        </section>}
        {tab === 'masters' && <MasterWorkspace context={context} canRead={canRead} canManage={canManage}
          canManageUnits={canManageUnits} canReadHistory={canReadHistory} reloadToken={revisionReloadToken} commands={commands} />}
        {tab === 'products' && <ProductWorkspace context={context} access={access} canRead={canRead} canManage={canManage}
          commands={commands} onOpenVariant={openVariant} reloadToken={revisionReloadToken} />}
        {tab === 'variants' && <VariantWorkspace context={context} canRead={canRead} canManage={canManage}
          canManageUnits={canManageUnits} commands={commands} initialVariantId={variantId} reloadToken={revisionReloadToken} />}
      </>}
    </section>
  )
}
